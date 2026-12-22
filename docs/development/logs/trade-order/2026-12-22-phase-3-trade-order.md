# trade-order · Phase 3 调仓交易单创建与联调

> 分支：`feature/trade-order`　|　A 侧基线：`be3d99e`（PR #2 仍开放）　|　目标：`develop`　|　日期：2026-12-22
>
> 依据：`D:\learn\实训\command\A-Phase3-调仓交易单创建与联调.md`。本阶段只做订单侧统一制单、查询核对与隔离联调；不做 Phase 4 状态机/下单驳回增强、异步、独立赎回、费用或真实交易。**未经明确授权，本轮未 commit、未 push、未创建或合并 PR；改动保留在本机 `feature/trade-order` 工作区。**

## 一、基线核对

- 开工前 `git fetch origin --prune`：工作区干净，本地/远程 `feature/trade-order` 均为 `be3d99e`；`origin/develop` 仍 `352cd1f`，`origin/main` `c070e57`。
- GitHub API 核对 PR #2：`state=open`、`merged=false`、`mergeable_state=clean`、base=`develop`、head=`feature/trade-order`、sha=`be3d99e`。按指令 Phase 3 只在本地工作区验证，不把改动推入该修复 PR。
- 远程成员快照：B 组合 `origin/feature/portfolio-rebalance`=`685bc97`（Phase 3 指令表格中的值仍是最新）；C 账户 `origin/feature/account-rebalance`=`f8df1a3`（较指令快照前进：在 `AccountRebalances.create` 先 `accounts.lock("ACCOUNT", account)` 再 `accounts.find`，新增 `AccountRebalanceConcurrencyTest` 4 项，移除基金总数 6 的硬编码，旧 `fund/Funds` 待接入公共查询）；D `origin/feature/settlement-correction`=`352cd1f`。
- 已读 [AGENTS.md](../../../../AGENTS.md)、[协作规范](../../COLLABORATION.md)、[交易单模块](../../../modules/TRADE_ORDER.md)、[接口契约](../../../api/API_CONTRACT.md)、[数据库](../../../architecture/DATABASE.md)、Phase 2 与审查修复日志，保留历史及旧签名。

## 二、P3-A01/A02 统一制单与调用链梳理

### 2.1 改造前路径与问题

|路径|原事务起点/锁|原范围、幂等、持久化|
|---|---|---|
|`POST /api/plans` → `Plans.create` → `Orders.create`|`Plans.create` 默认 `@Transactional`，`Accounts.lock` 按账户 ID 升序 `FOR UPDATE`；`Orders.create` 加入外层|Plans 先写 `rebalance_plan`，每个有差额账户调用旧 Orders；旧 Orders 自己查待处理并写单，之后才登记 `rebalance_plan_account`；一般公共命令要求先有范围，存在首次制单循环依赖|
|B `ManualPlans.confirm` → `Orders.create`|B 的 `confirm` 外层默认 RR 事务，先锁组合账户再预览/判重/写 `manual_portfolio_plan`|仍直接调旧 `Orders.create`，每个候选账户分别制单；A 只能保持签名与兼容，不能改 B 匹配/算法|
|C `AccountRebalances.create` → `Plans.create` → `Orders.create`|C 外层默认 `@Transactional`（实际最外层 RR），`f8df1a3` 先账户行锁再普通读，再委托 Plans|基础账户/持仓查询和重算由 C；制单经共享 Plans；C 旧 `fund/Funds` 待其接入 A 的 FundQueryService|
|`POST /api/orders` → `TradeOrderCommandServiceImpl.createOrder`|本类最外层 `READ_COMMITTED`，先账户行锁，幂等/待处理读；若被外部事务包裹内层隔离不生效|只能按已有 plan UUID 给已登记且已有账户范围/订单的账户建单，不能承担计划首次原子创建|
|`Corrections.resend` → `Orders.createCorrection`|D 外层事务，校验失败交割/同类/账户锁后写 `correction_record`|专用重发保留；`Orders` 规则与公共命令有重复装配代码的风险|

### 2.2 订单侧公共核心（无两套规则）

- 新增 `TradeOrderAssembler`：唯一负责请求/旧 `Leg` 规范化、金额必填/正数/最多两位/上限、基金限制、参考净值/日期/四位估算份额、总额及既有 SHA-256 幂等指纹、构造 `TradeOrder`/`TradeOrderItem`。旧 `Leg` 仅转为同一 `NormalizedItem` 模型；仍只支持 `SUBSCRIBE`、`CONVERT`，金额驱动。
- `TradeOrderCommandServiceImpl.createOrder`（通用）和 `Orders.createInternal`（旧适配）都改为 `TradeOrderAssembler + TradeOrderWriter`；没有独立金额/基金/快照实现。`Orders.create`、`Orders.createCorrection` 签名与订单 ID 返回值保持不变；旧适配仍为计划制单登记实际范围。
- 新增受限 Java 方法 `TradeOrderCommandService.createPlanOrders(CreatePlanOrdersRequest)`；DTO `PlanScope`、`PlanAccountOrderRequest`、`CreatePlanOrdersRequest`、`PlanOrderBatchResult`。**仅 Java 服务调用，不新增可绕过计划流程的 HTTP 登记接口**；普通 `POST /api/orders` 仍不能登记/扩展范围，也继续拒绝 `CORRECTION`。
- 新计划批次原子流程（`@Transactional(isolation=READ_COMMITTED)`）：
  1. 校验范围/主体/操作人/请求 UUID/草案形状，拒绝重复账户、CORRECTION、空草案首次建计划；按 `accountId` 升序 `SELECT … FOR UPDATE` 锁账户并取实际组合。
  2. 锁定读 `rebalance_plan`。若计划已存在：必须同 scope/subject/advisor，否则 409；同计划重放直接按原订单 ID 返回 `duplicate=true`，不按最新持仓重选账户、不重算范围、不追加、不重复写日志/范围。即使原单已完成/驳回也返回原单。
  3. 首次新计划：PORTFOLIO 必须账户实际 `portfolio_id == subjectId` 且 `kind=REBALANCE` → `PORTFOLIO_REBALANCE`；ACCOUNT 必须 `accountId == subjectId`，`kind=OPEN` 保留建仓分类（`kind=OPEN`、`source_type=OPEN`、`plan_id` 关联计划）、`kind=REBALANCE` 则为 `ACCOUNT_REBALANCE`。不重算调仓方案/不依赖订单模块访问调仓算法。
  4. 所有提案先经 `TradeOrderAssembler.prepare` 校验金额/基金/快照（共享 `FundTradeValidator`）；任一非法全批失败。全部账户用锁定读检查是否已有 PENDING，任一有则 409。
  5. 最后才在同一事务 INSERT `rebalance_plan`、登记 `rebalance_plan_account`、逐户 `TradeOrderWriter.persist` 主表/全部明细/CREATE 日志。任一持久化异常整批回滚，无计划/范围/订单/明细/日志残留；修复后同请求可重试。计划键同时作为各户 `idempotency_key`（`(accountId,key)` 作用域），并写入规范化指纹；不同账户可共用计划键。
- `Plans.create` 改为计划选择适配：保留原签名/返回 ID 数组、原账户锁顺序、PORTFOLIO 匹配规则和 `Allocation` 计算、ACCOUNT 单户规则、现金建仓 OPEN 种类；只把已确定的账户/明细交给 `createPlanOrders` 原子落库，不再自行插计划或逐户调用旧 Orders。外层 `READ_COMMITTED`，被 C 的 RR 外层包裹时按实际 RR 运行，但 C/Plans 均先账户升序加锁，新服务内部幂等/待处理/计划判断均用锁定读，不假设内层隔离覆盖外层。
- `Orders.createInternal` 先锁账户再普通读，统一走装配器/写入器；修复计划归属校验（advisor 必须与计划 advisor 一致）、已有计划订单不可重复追加、待处理/幂等检查与公共命令共有；写单后仍在同一事务登记范围供未迁移旧调用使用。
- 通用创建：同一 `(accountId,idempotencyKey)` 同内容原单 `duplicate=true`，异内容 409；计划来源还需检查调用人归属；若原计划已为该账户制单（无论 PENDING/成功/驳回），换新键也 409“来源计划已为该账户制单，不能重复追加”。对历史 `idempotency_hash=NULL` 的计划单，按主表已存来源/账户/组合/操作人/备注和持久化明细重建同一指纹，同内容仍可重放、异内容仍 409，不重复写单。
- 创建阶段全程不调用 `TradingGateway`、不改现金/持仓、不写 settlement/correction_record；业务只到 PENDING。D 的 `createCorrection`/`correction_record` 兼容保留，`Decisions` 仍执行前复核基金状态。

### 2.3 B/C 可运行 Java 调用示例

以下为 B/C 可直接采用的受限计划入口，返回 `PlanOrderBatchResult`（`planId/scope/subjectId/createdBy/duplicate/orders`，`orderIds()` 取 ID；`ResponseStatusException` 的 400/404/409 带 reason，供上层统一异常处理）：

```java
// B：组合匹配/手动预览已确定 candidates（仅含实际需制单账户及 Allocation Leg）
List<PlanAccountOrderRequest> proposals = candidates.stream().map(row ->
    new PlanAccountOrderRequest(row.account(), OrderKind.REBALANCE,
        row.trades().stream().map(leg -> new CreateTradeOrderItemRequest(
            leg.target(), leg.source(),
            leg.source() == null ? TradeDirection.SUBSCRIBE : TradeDirection.CONVERT,
            leg.amount())).toList())).toList();
UUID requestId = UUID.randomUUID(); // 重试必须复用原 requestId，不重新选户
PlanOrderBatchResult first = commands.createPlanOrders(new CreatePlanOrdersRequest(
    PlanScope.PORTFOLIO, draft.portfolio(), actor, requestId, proposals));
// first.duplicate()==false；first.orderIds() 按账户升序返回新订单 ID
PlanOrderBatchResult retry = commands.createPlanOrders(new CreatePlanOrdersRequest(
    PlanScope.PORTFOLIO, draft.portfolio(), actor, requestId, proposals));
// retry.duplicate()==true；retry.orderIds().equals(first.orderIds())，不新增计划/范围/订单
```

```java
// C：指定账户已计算好金额明细；现金建仓 kind=OPEN，其余调仓 kind=REBALANCE
PlanOrderBatchResult result = commands.createPlanOrders(new CreatePlanOrdersRequest(
    PlanScope.ACCOUNT, accountId, actor, requestId,
    List.of(new PlanAccountOrderRequest(accountId, kind, items))));
// 现有 C AccountRebalances 继续调用 Plans.create 时也自动走该原子服务；直接调用本方法需由计划流程先完成锁/选户
```

B 仍可使用旧 `Orders.create` 过渡（本次模拟集成未改 B 代码，其真实路径已通过回归）；新代码/后续合并建议按上例改用 `createPlanOrders`，由计划服务统一拥有计划、范围、主明细和 CREATE 日志，B/C 不再自行插 `rebalance_plan`/`rebalance_plan_account`。HTTP 投顾仍调用原 `POST /api/plans`，响应仍为订单 ID 数组。

## 三、P3-A03 查询与页面核对

- 复用 `TradeOrderQueryService`、`TradeOrderList.vue`、`TradeOrderDetail.vue`，未重做登录、导航或整页样式；Phase 3 无前端源码改动。
- 现有列表/详情已能按订单 ID 核对 `sourceType`（组合调仓/账户调仓/建仓）、`sourceId`（计划 UUID/来源单）、账户与名称、组合、总额、状态、基金方向、金额、参考净值、参考净值日期、参考份额与状态；历史参考日期 NULL 显示未知、驳回原因/原备注保留。前端沿用 Phase 2 类型，`npm ci` 后生产构建通过。
- 浏览器实测投顾从组合调仓页点击“生成组合计划并制单（2 户）”→ 确认框列 101、104 → 提示“已生成交易单 #1、#2”；交易单列表显示两张来源“组合调仓”、账户 101/104、金额 2,500.00/4,500.00、待处理；104 详情显示计划 UUID、两笔转换（F02→F01 3,500.00、F02→F05 1,000.00）与快照。更新验收库 F01 当前净值为 3.0000/2026-12-21 后，投顾回列表刷新并重开详情、交易员登录查看列表与详情，原单仍显示 1.2356/2026-12-18、1.1520/2026-12-18；交易员保留既有“一键下单/驳回”，投顾只读。数据库关键行与页面一致。

## 四、实际验证与 T01–T09

### 4.1 后端 A 分支（官方脚本）

测试库为可清理的隔离 MySQL `jinweilan_test`（重置空库后 Flyway 重新应用 V1–V6），使用本机 DPAPI `test.xml`，未指向开发库。仓库根 `.\scripts\test-backend.ps1` 直接运行退出码 0：

`Tests run: 51, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。

|测试类|数量|说明|
|---|---:|---|
|AllocationTest|2|既有|
|FundQueryServiceTest|5|公共基金字段/状态/空结果/精度|
|FundTradeRestrictionIntegrationTest|5|T06/T09 基金限制、制单后状态变化、差错失败不误标/恢复、正常申购|
|HealthTest|5|既有|
|**Phase3PlanAtomicityTest**|**1**|T05 第二户持久化失败整批回滚、重试/重放|
|**Phase3PlanOrderIntegrationTest**|**4**|T01、T03、T07、历史无指纹兼容|
|TradeOrderApiTest|4|401/403/校验/驳回原因及备注/decision兼容|
|TradeOrderConcurrencyTest|4|T04 同键同内容、同键异内容、不同键同账户、同键跨账户真实线程并发|
|TradeOrderHistoryIntegrationTest|3|历史净值日期快照|
|TradeOrderQueryServiceTest|4|查询/分页/排序|
|TradeOrderRollbackTest|1|单笔明细失败回滚重试|
|TradeOrderServiceTest|5|公共创建/幂等/精度|
|TradeOrderValidationTest|5|参数/来源/基金校验|
|TradePlanScopeApiTest|1|401/403/advisor计划范围/原计划102追加拒绝/同requestId重试|
|WorkflowTest|2|既有 Phase 1 组合/单户/差错回归|

### 4.2 T01–T09 验收记录

|编号|实际请求与返回|数据库关键断言/对应测试|
|---|---|---|
|T01|`plans.create("PORTFOLIO",1,UUID,"advisor")` 返回 `[id101,id104]`；相同 UUID 重试返回完全相同两 ID|`Phase3PlanOrderIntegrationTest.t01_...`：真实隔离库；`trade_order` 2（101/104 各一）、`trade_item`3（1+2）、plan1、范围[101,104]2、CREATE日志2、settlement0；总额101=2500.00、104=4500.00，明细 F02→F01 2500.00 快照1.2356/2026-12-18/参考份额2023.3085；重试后所有计数不变；原计划给102追加F03→F01 100、给103追加F01申购100均409“不在来源调仓计划确定的范围内”，订单/明细/日志不变，无102/103订单；现金/持仓前后全等|
|T02|隔离副本合并 B `685bc97` 后运行 B 真实 `WorkflowTest.manualPortfolioChange`：预览排除102/103、rows仅101/104，确认返回2 ID，重放同 body 返回同 IDs；`staleManualPreview` 草稿过期409无计划/订单|模拟集成测试通过（59项中 B WorkflowTest 4 项全过）；B 原 `ManualPlans` 仍调用旧 `Orders.create`，经统一装配器/写入器，计划/手动记录/订单金额由 B 分配算法和 A 落单一致。A 单分支不含 B `ManualPlans`，该真实 B 路径仅在隔离副本验证，不等同 develop 已联调|
|T03|`plans.create("ACCOUNT",102,UUID)` 返回1 ID，kind REBALANCE/source ACCOUNT_REBALANCE/plan=request/key=plan/total6500.00/3明细；同键重试同 ID。`plans.create("ACCOUNT",103,UUID)` 返回1 ID，kind OPEN/source OPEN/plan关联/3条SUBSCRIBE/总10000.00；重试同 ID|`Phase3PlanOrderIntegrationTest.t03_...`：范围分别仅[102]/[103]，plan2/范围2/订单2/明细6/日志2；初始现金持仓前后全等；用102计划给101建单400不匹配；PORTFOLIO subject2挂账户101的批次400且无新计划/订单；模拟合并后 C `AccountRebalanceTest` 2项与 `AccountRebalanceConcurrencyTest` 4项通过|
|T04|同账户103并发：①同键同内容→两线程均返回同一原单，一 `duplicate=false` 一 `duplicate=true`；②同键不同内容100.00/200.00→一线程新单成功、另一409“幂等标识已用于不同的创建请求”；③不同键→仅一单成功另一409“账户103有待处理交易单”|`TradeOrderConcurrencyTest`4项真实线程/独立Hikari连接事务：①order/item/log各1；②order/item/log各1且DB金额/id匹配成功者；③各1，失败无残留；跨账户同键两单均成功；另 `TradeOrderServiceTest`顺序重放/篡改校验。模拟合并后 C 自有用真实连接屏障的并发回归4项通过（含同requestId/不同requestId/其他账户不阻塞/缺失与待处理）|
|T05|构造 PORTFOLIO 提案101正常、104两笔；writer spy 第二户 `persist` 抛异常；同请求重试；再重放|`Phase3PlanAtomicityTest`无测试级事务真实MySQL：第一户真实写入后第二户失败，`rebalance_plan`0、`rebalance_plan_account`0、`trade_order`0、`trade_item`0、`operation_log`0、settlement/correction0；清桩重试 `duplicate=false`、2 ID、plan1、范围2、订单2、明细3、日志2，两单同计划键；再次重放 `duplicate=true` 同IDs，计数不变。两组跨账户共享键正常由T01/T03/合并测试覆盖|
|T06|F07 正常方向：账户103公共申购10000成功并执行；F07→F01直接转换/账户调仓转出409；F08目标申购409；F09目标/来源409；制单后F01暂停申购、F02暂停赎回执行409|`FundTradeRestrictionIntegrationTest`5项（审查修复测试保留并全通过）；`t01/t03`制单前后现金、持仓快照全等，所有创建仅PENDING/无settlement|
|T07|原计划 keyOld 制单101/104后交易员分别驳回（REJECTED原文入库）；`plans.create`同keyOld仍返回原两ID；用新key向原计划101建单409；新UUID keyNew重新`plans.create`返回两张全新ID|`Phase3PlanOrderIntegrationTest.t07_...`：驳回后重放仍plan1/范围2/订单2/明细3，0 PENDING且状态仍REJECTED；新键追加409“来源计划已为该账户制单，不能重复追加”，计数不变；新计划后plan2/范围4/订单4/明细6，新计划2 PENDING、旧计划2 REJECTED，新键重放IDs不变|
|T08|未登录POST /api/plans→401/40100；trader POST→403/40300；advisor POST→200生成2 ID；重复同requestId→同两IDs且无新增。Chrome 投顾UI提交成功、交易员/投顾列表详情刷新|`TradePlanScopeApiTest`（已补未登录/交易员断言）、`TradeOrderApiTest`角色校验；Chrome 159 1440×1000真实最终jar+全新验收库V1–V6+Vite：界面投顾提交与双角色页面数据见第三节/4.4；更新F01为3.0000/2026-12-21后原单历史仍旧快照|
|T09|既有差错 `Corrections.resend`/`correction_record`、交易员 decision、基金制单后执行前复核回归|`WorkflowTest`2、`FundTradeRestrictionIntegrationTest`（F06暂停时重发失败不留标记，恢复后重发/成功，原失败保留）、`TradeOrderApiTest.createdOrderIsCompatible...`、`TradeOrderHistory...`等全量51通过；D代码未改，创建仍不调用网关/不改持仓|

### 4.3 跨分支隔离副本模拟（不是 develop 联调）

- 从 A 当前工作树生成临时 detached `git worktree`（共享对象库，不建/改任何远程分支），起点 `be3d99e` + 本轮 A 未提交 Phase3 diff/新文件。仅在该临时目录合并，不直接改写 B/C/main/develop/feature 分支。
- 合并 B `685bc97`：真实冲突 `SecurityConfig.java`（A 的订单 GET/POST 与 B 的 `/api/portfolio-plans/**` 授权，两套均保留）及 3 份共享文档（模拟中取 A 版仅用于代码测试）；B 的 `V3__manual_portfolio_plan.sql` 与 A 已执行 V3 冲突，在副本中重命名为 `V7__manual_portfolio_plan.sql`（未改 A 的 V1–V6）。副本提交 `caeafa5`（临时模拟 A+B）。
- 再合并 C `f8df1a3`：仅 `cleanup-test.sql` add/add 与文档冲突；副本保留 A 清理脚本（含测试用户、`rebalance_plan_account`），并仅为 B `manual_portfolio_plan` 外键增加 `DELETE FROM manual_portfolio_plan`；C 的业务/并发测试原样保留。副本模拟合并提交 `2bdcf84337eaa27a0fcf94a1a0fa3ae78056f4e4`（临时 detached，无远程引用）。
- 在合并副本执行后端 `mvnw.cmd verify`（同一隔离 MySQL，新空库随上下文从 V1→V7，日志 `Migrating schema ... to version "7 - manual portfolio plan"`）：**59 通过，0 失败/错误/跳过，BUILD SUCCESS**。组成 = A 51 + B `WorkflowTest` 新增2（共4）=+2 + C `AccountRebalanceTest`2 与 `AccountRebalanceConcurrencyTest`4=+6。C 6 项在真实合并代码上全部通过，含并发屏障/行锁/清理顺序；B 手动预览确认重放通过；A 全部通过。
- 合并副本前端 `npm.cmd ci` 与 `npm.cmd run build`：均退出0，1687 modules transformed，含 B 新增页面与 A 订单页面，BUILD 成功。副本未做浏览器验收（浏览器证据来自 A 单分支真实应用）；副本已用 `git worktree remove --force` 清理，主仓库仅剩原 worktree；模拟提交/改名/清理兼容补丁不写入组员分支或当前 A 分支。
- 模拟完成后重置共享隔离 `jinweilan_test` 为干净 A 分支 V1–V6，并重新执行官方 `scripts\test-backend.ps1` 51项通过，确保最终 A 测试库无 V7 残留。开发库未用于写业务验收，保持 V6、业务表0。

### 4.4 前端与浏览器实际证据

- `frontend> npm.cmd ci`（加 `--no-audit --no-fund`）退出0；`npm.cmd run build` 退出0，`vue-tsc` 通过，1681 modules transformed，生成 `TradeOrderList`/`TradeOrderDetail` 等资源。
- 验收库 `jinweilan_phase3_accept` 为全新隔离库，最终后端 jar 启动时一次应用 6 迁移到 V6；Chrome 159 无头 1440×1000，独立临时用户目录，Vite dev 5173→8080。
- 投顾 `tg` 从组合调仓真实页面提交计划（非直接 SQL/仅Mock）：确认框“将为账户 101、104 生成交易单”；成功提示“已生成交易单 #1、#2”。列表两行：`TO-20261222-A92FAB140C7F #1 101 模拟账户 A 组合调仓 2,500.00 待处理`、`TO-20261222-F070CCA4745A #2 104 模拟账户 D 组合调仓 4,500.00 待处理`。
- 数据库核对：`rebalance_plan` 1行 `id=0a5066a4-8970-475d-a9b4-88abe01f5a85 scope=PORTFOLIO subject_id=1 advisor=advisor`；订单1/2 均 `kind=REBALANCE, source_type=PORTFOLIO_REBALANCE, source_id=plan, status=PENDING, created_by=advisor, idempotency_key=plan, hash长度64`；`rebalance_plan_account` 仅101、104；`trade_item` 3行：101 F02→F01 2500.00/1.2356/2026-12-18/2023.3085；104 F02→F01 3500.00/1.2356/2026-12-18/2832.6319；104 F02→F05 1000.00/1.1520/2026-12-18/868.0556，均CONVERT/PENDING；`operation_log` 2行 advisor CREATE；settlement0。
- 在验收库把 F01 当前值改为 3.0000/2026-12-21 后，投顾返回列表点刷新、重开104详情和101详情：来源/计划UUID/账户/总额/状态一致，104 两笔及101一笔仍分别显示原净值/原日期（1.2356/2026-12-18、1.1520/2026-12-18），页面不出现3.0000/2026-12-21；交易员 `jy` 重新登录后列表显示两张待处理、来源组合调仓、金额与账户一致、既有操作入口存在，104详情仍原快照、明细待处理。无应用API非2xx/未处理JS异常。
- 截图在 Git 忽略 `.local/phase3-plan-{advisor-list,advisor-detail-before,advisor-list-after-fund-update,advisor-detail-after-update,advisor-detail-101,trader-list,trader-detail}.png`，仅本机验证资料不提交。验收后验收库已 DROP，Chrome/Vite/验收后端停止；开发库仍0交易单/0明细/0日志/0交割、基金9。

## 五、迁移兼容性与 Git 交付状态

- Phase 3 未新增/修改任何 Flyway 脚本；沿用 A 已提交并执行的 V1–V6（V5 `rebalance_plan_account`、V6 `reference_net_value_date`）。A 开发库/测试库历史 V1–V6 success，最终无 V7。
- B 远程 `685bc97` 的 `V3__manual_portfolio_plan.sql` 与 A 已执行的 V3 重号尚未在 B 分支处理；模拟副本因其 Flyway 历史原本无 V3 manual，改名为 V7 后从空测试库 V1→V7 成功。若未来某独立库已经以 V3 版本执行过 B 手动作业脚本，直接换名会出现历史/校验和冲突，需负责人确认基线、备份与兼容迁移方案；本阶段没有这种共享库，也未改已执行脚本/历史。建议先合入 A（V3–V6）再让 B rebase 重编号为 V7 或当时下一空闲版本。
- **未提交**：`feature/trade-order` 本地 HEAD 仍 `be3d99e`，工作区包含本轮 7 个已跟踪修改 + 7 个新文件（见第六节）未 staged/commit；未 push，PR #2 仍只到 `be3d99e`，没有把 Phase 3 推入修复 PR，也未创建新 PR/合并。待负责人授权后建议另开 Phase 3 分支/PR 于最新 develop 基线，先处理 PR #2/B/C 合并顺序再提交。

## 六、变更文件

- 后端修改：`order/Orders.java`（旧适配薄化、委托装配器、归属/追加防护、先锁账户）、`order/mapper/TradeOrderMapper.java`（锁定读待处理/计划、advisor/插入计划/按计划查原单）、`order/service/TradeOrderCommandService.java`（新增受限计划方法）、`order/service/impl/TradeOrderCommandServiceImpl.java`（公共核心、原子批次、历史指纹重建）、`portfolio_rebalance/Plans.java`（保留选择算法、委托统一计划服务）。
- 后端新增：`order/service/TradeOrderAssembler.java`、`order/enums/PlanScope.java`、`order/dto/PlanAccountOrderRequest.java`、`order/dto/CreatePlanOrdersRequest.java`、`order/vo/PlanOrderBatchResult.java`。
- 测试修改：`TradeOrderConcurrencyTest.java`（并发同键异内容）、`TradePlanScopeApiTest.java`（计划入口401/403）；新增 `Phase3PlanOrderIntegrationTest.java`、`Phase3PlanAtomicityTest.java`。未删并发断言、未硬编码基金数量、未跳过测试。
- 文档：本日志、`docs/modules/TRADE_ORDER.md`、`docs/api/API_CONTRACT.md`、`docs/development/{PROGRESS,TASKS,ISSUES,DECISIONS}.md`、`docs/testing/TEST_REPORT.md`、`docs/architecture/{ARCHITECTURE,MODULES,DATABASE}.md`、`README.md`（追加 Pan/实际时间，历史保留）。
- 未改前端源码、未改迁移、未改 B/C/D 分支或其文件；模拟副本内专有改动（SecurityConfig 合并、B V3→V7、cleanup 兼容）已随临时 worktree 清理，不属于 A 交付 diff。

## 七、未解决项/边界

1. PR #2 仍 open，develop 尚未包含 A 的 V3–V6/FundQueryService；B/C 合并后的真实 develop 联调未发生，本日志的 B/C 结果全是隔离副本模拟，不宣称阶段验收/集成完成。
2. B 迁移编号冲突需负责人/B 协调处理（I16）；C 的 P3-C-01 接入公共 FundQueryService/移除旧 Funds 仍由 C 负责（I17）；本次模拟确认 C 并发/查询/制单在合并代码上通过，不代替 C 分支变更。
3. C `AccountRebalances` 外侧 `@Transactional` 默认 RR，内层 `Plans.create` 的 RC 不覆盖实际隔离级别；依托 C 先账户锁再普通读与 A 锁定读/重入账户锁保证并发，已通过 C 4项和 A 并发测试；未做多实例/高并发容量压测。
4. 新 `Orders.create` 兼容层仍是 B 旧手动路径的过渡，B 未实际改造为 createPlanOrders；新接口调用示例已提供。B 手动路径创建的计划也通过旧适配器登记范围/哈希/快照，但不在本分支真实跑（仅模拟）。
5. 仅支持现有 SUBSCRIBE/CONVERT、金额驱动/PENDING；独立赎回、按份额、净值成交、费用、状态机/下单驳回增强/异步/真实交易均未开发。
6. Flyway 对 MySQL8.4 的 I06 兼容警告仍出现，未影响 V1–V6/V7模拟成功；I09/I10 等既有遗留继续开放。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## Phase 3 同步 develop（87b7d67）

PR #3 合入后的账户调仓代码已合并到 A 功能分支。仅三份公共进度、任务、测试文档存在文本冲突，已保留双方记录。合并后专用隔离 MySQL 8.4 库执行 Maven verify，57 项测试全部通过（0 失败、0 错误、0 跳过），前端 npm run build 通过。本次未重新执行浏览器人工回归，B/D 分支的联合验收仍待进行。阶段状态为待 PR 审查。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:06:16 +08:00
