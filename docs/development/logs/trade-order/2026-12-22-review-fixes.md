# trade-order · 交易单管理审查修复（P1/P2）

> 分支：`feature/trade-order`　|　审查基线：`cbfaadd`　|　目标分支：`develop`　|　日期：2026-12-22
>
> 依据：`D:\learn\实训\command\A-交易单管理.md`。本轮只修改 A 负责的交易单公共能力、迁移、交易单页面与文档；未直接推送 `develop`/`main`，未合并其他成员分支。

## 一、初始核对与远程状态

- `git fetch origin --prune` 后工作区干净，本地 `feature/trade-order` 与 `origin/feature/trade-order` 均为 `cbfaadd`；`origin/develop` 仍为基线 `352cd1f`（尚未包含 A 的 Phase 2 提交）。
- 已阅读 [AGENTS.md](../../../../AGENTS.md)、[协作规范](../../COLLABORATION.md)、[交易单模块文档](../../../modules/TRADE_ORDER.md) 及本目录历史日志，保留全部历史正文和旧署名。
- 检查了远程成员分支但未合并/改写：
  - 成员 B `origin/feature/portfolio-rebalance` @ `685bc97`：`ManualPlans` 仍通过 `Orders.create(account, plan, kind, trades, actor)` 制单；匹配规则是以**旧标准组合正权重基金集合**等于正持仓集合的账户进入范围，预览/确认时计算转换，最后 `replaceWeights` 发布目标；计划匹配与差额账户范围在确认时确定，草稿预览本身不写库。A 未改动 `Plans`/`Allocation`/`ManualPlans` 算法。
  - 成员 C `origin/feature/account-rebalance` @ `868cfc5`：`AccountRebalances.create` 校验账户后委托 `Plans.create("ACCOUNT", ...)`，因此自动继承统一基金校验与计划范围登记；其分支仍有旧的 `fund/Funds`（仅 SELECT code,name,category 的 JdbcTemplate 服务，测试断言 6 只基金），尚未接入 A 的 `FundQueryService`。按指令由 C 负责账户侧接入，A 未修改 C 分支；协调约定见第六节。

## 二、P1 统一基金交易限制

### 实现

- 新增公共组件 `order/service/FundTradeValidator`，集中唯一口径 `requireTradable(List<Leg> legs)`：
  - 现金申购（`source` 为空）：目标基金必须存在、`ACTIVE`、`subscriptionStatus=OPEN`。
  - 基金转换（有 `source`）：目标仍须有效且可申购；来源基金必须存在、`ACTIVE`、`redemptionStatus=OPEN`。
  - 先批量通过 `FundQueryService.listByCodes` 读取并检查缺失（404），再逐腿检查状态（409）。任一明细不合法立即抛异常，返回的基金快照仅用于同一事务取参考净值/日期。
- 接入四类入口：
  1. 公共 `TradeOrderCommandServiceImpl.createOrder`：移除私有重复校验，改为调用 `FundTradeValidator`；规范化/幂等/来源/待处理检查顺序保持。
  2. 旧制单适配层 `Orders.createInternal`：现金申购、建仓、组合/账户调仓及 D 差错重发共用的实际写入口，写任何主表/明细前先校验全部 `trades`。`Plans.create`（B 组合、C 账户、B `ManualPlans`）和 `Corrections.resend` 均经此自动生效，不复制业务算法。
  3. `Decisions.decide` 执行前复核：在锁单/锁账户之后、调用 `TradingGateway.submitOrder` 之前，读取该单全部明细再次 `requireTradable`。任一明细停用/暂停申赎则 409 且事务回滚：交易单、明细仍 `PENDING`，无交割、无操作终态日志、无现金/持仓变化，状态恢复后允许再次决策。
  4. 驳回分支不触发基金校验，仍只需非空原因，避免暂停基金导致无法驳回。
- 事务：公共创建 `READ_COMMITTED`、旧入口沿用外层计划/差错事务；校验异常都是运行时异常，主表、明细、`operation_log`、`rebalance_plan_account`、差错关联全部随事务回滚。执行复核在既有 `Decisions` 单事务内，失败不产生半成功持仓。
- 历史兼容：F07 有效、可申购但暂停赎回；F08 有效、暂停申购但可赎回；F09 已停用。正常 Phase 1 组合/账户/差错与部分成功流程使用的基金均为有效可交易状态，全部旧测试通过。

### 隔离库验收证据（`FundTradeRestrictionIntegrationTest`，无测试级事务、真实提交/回滚）

|要求|实际结果|
|---|---|
|账户 103 申购 F07 共 10000 元并执行|公共创建成功为 `PENDING`；交易员 `SUCCESS` 后订单/明细 `SUCCESS`，现金 10000.00→0.00，持有 F07 10000.00，新增 1 条成功交割；正常申购允许（F07 仅暂停赎回）|
|直接转换 F07→F01 被拒|公共创建 `CONVERT F07→F01` 100 元返回 409，原因含“不可赎回: F07”；交易单仍 1、明细仍 1、日志仍 2、无待处理新单；现金仍 0.00、F07 仍 10000.00|
|账户调仓转出 F07 被拒|`Plans.create("ACCOUNT",103,...)` 409 同原因；整笔回滚后 `rebalance_plan=0`、`rebalance_plan_account=0`，交易单/明细/日志计数与失败前一致，持仓现金不变、无新待处理单（无孤立计划）|
|F08 暂停申购、F09 停用|新公共服务与旧 `Orders.create` 均拒绝：目标 F08 409“不可申购: F08”；目标 F09 409“基金已停用: F09”；来源 F09 转换 409“来源基金已停用: F09”；`trade_order/trade_item/operation_log/settlement/correction_record/rebalance_plan/rebalance_plan_account` 均 0|
|多明细任一非法整笔回滚|新公共服务 `[F01 正常, F08 暂停申购]` 409，无主表/明细/日志；旧入口：暂停 F05 后账户 102 计划 409 无计划/订单；组合 1 计划中 101 已写订单后被同批 104 的 F05 明细拒绝，整批回滚无孤立计划/范围/订单，102/104 持仓未变；恢复 F05 后同一正常入口可制单 2 张（101、104），范围登记 2 行，同请求重试返回原两单|
|差错重发失败不误标已处理|组合计划 101/104 后对 104 执行 `PARTIAL`，失败交割目标 F05；暂停同类替代 F06 后 `Corrections.resend` 409“不可申购: F06”；订单仍 2、明细仍 3、日志计数不变、`correction_record=0`、`kind='CORRECTION'` 新单 0，失败交割仍 `FAIL`，104 持仓 F01=4500、F02=4500、F05=1000、现金不变；恢复 F06 后原失败交割可正常重发，生成 CORRECTION `PENDING` 并关联，交易员成功后 F06=1000、F02=3500，原失败记录保留|
|制单后状态变化：目标暂停申购|创建账户 103 申购 F01 1000 元成功后把 F01 置 `SUSPENDED`；执行返回 409“不可申购: F01”；交易单/明细仍 `PENDING`、无交割、仅 CREATE 日志、现金仍 10000、无 F01 持仓；恢复 OPEN 后再次执行成功，现金 9000、F01=1000、1 条交割|
|制单后状态变化：转换来源暂停赎回|正常 `Plans.create("ACCOUNT",101,...)` 制单 F02→F01；把 F02 `redemptionStatus` 置 `SUSPENDED`；执行 409“不可赎回: F02”，订单/明细仍 PENDING，无交割、无终态日志，101 持仓 F01=2000/F02=6000/F05=2000 不变；恢复 OPEN 后重试成功，F01=4500/F02=3500/F05=2000、1 条交割|

## 三、P1 限制组合计划关联范围

- 新增 `V5__plan_account_scope.sql`：表 `rebalance_plan_account(plan_id,account_id,created_at)` 联合主键、外键到 `rebalance_plan`/`wealth_account`。数据归属为**计划账户范围快照（A 协调的公共订单/计划边界表）**，由 `Orders.createInternal` 在计划制单写主表/明细/日志的同一事务中登记；这是所有计划制单（`Plans.create`、B `ManualPlans`、C 经 `Plans` 的账户入口）实际经过的统一写入口，不要求 B/C 直接访问新 Mapper。V5 以 `INSERT ... SELECT DISTINCT plan_id,account_id FROM trade_order WHERE plan_id IS NOT NULL` 回填既有计划。
- `TradeOrderCommandServiceImpl.resolveSource` 对 `PORTFOLIO_REBALANCE`、`ACCOUNT_REBALANCE`：保留原 scope/subject 校验，新增 `requirePlanAccount(planId, accountId)`：优先查 `rebalance_plan_account`，兼顾既有已制单账户（`trade_order.plan_id/account_id` 兜底）。缺少登记时 409/40900“财富账户不在来源调仓计划确定的范围内”。不再允许仅因 `wealth_account.portfolio_id == plan.subject_id` 就用原计划为 102 追加。
- `Plans.create` 既有逻辑：先账户锁、按 requestId/scope/subject/advisor 查原单返回；新计划插入 `rebalance_plan` 后逐户 `Orders.create`，后者登记范围；任一失败整个事务回滚；重试原请求编号返回原订单数组。[Plans.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/portfolio_rebalance/Plans.java) 签名/算法未改。

### 隔离库验收证据（`TradePlanScopeApiTest`，真实 HTTP + 无测试级事务）

- 全新 demo 数据由投顾 `POST /api/plans` 创建组合 1 计划：返回 2 张订单，数据库 `trade_order.plan_id` 与 `rebalance_plan_account` 账户均严格为 `[101,104]`，计划 scope=`PORTFOLIO`。
- 用原计划 UUID `POST /api/orders`：`sourceType=PORTFOLIO_REBALANCE`、`accountId=102`、`F03→F01` 100 元 → **409 / code 40900 / message“财富账户不在来源调仓计划确定的范围内”**。失败前后 `trade_order`、`trade_item`、`operation_log`、`rebalance_plan_account` 计数不变，102 无订单、无范围、无 PENDING，F03 仍 5000.00、F02 仍 5000.00，无资金/持仓变动。
- 同一请求体携带原 `requestId` 重试 `POST /api/plans` → 200 返回原两张订单编号（顺序也一致），计划仍 1、订单仍 2、明细/日志/范围计数不变，无新订单。原订单仍可通过 `GET /api/orders/{id}` 读取为 `PORTFOLIO_REBALANCE/PENDING`。
- 合法多账户制单（101/104）与同请求重复返回由上述流程覆盖；正常账户调仓 101/102/103/104 的旧 Workflow/新限制测试通过。

## 四、P2 历史详情：净值日期快照与驳回原文

### 参考净值对应日期

- 新增 `V6__item_reference_net_value_date.sql`：`trade_item` 增加可空列 `reference_net_value_date DATE NULL`，**不回填**历史行。原因：V6 之前仅保存参考净值，无法证明当时对应的净值日期；保留 NULL 由接口返回 null、页面显示“未知”，不得拿 `fund.net_value_date` 当前值冒充历史。
- `TradeOrderItem` 实体/Mapper/`TradeOrderItemVO` 新增 `referenceNetValueDate`（`LocalDate`，旧字段名 `netValueDate` 改为语义明确的 `referenceNetValueDate`）。公共创建与旧 `Orders.createInternal` 都在创建明细时同时写入目标基金快照的 `reference_net_value`、`reference_net_value_date`、`trade_quantity`。
- `TradeOrderQueryMapper.xml` 明细查询改为 `i.reference_net_value_date`，不再选择关联基金表当前的 `f.net_value_date`；`fund` 联表仍只取名称/类型。

### 驳回原因

- `TradeOrderListVO` 新增独立 `rejection` 字段（详情继承），`TradeOrderQueryMapper.xml` 列表/详情列与 resultMap 映射 `o.rejection`；与 `remark` 分开，不覆盖、不拼接。
- `frontend/src/api/tradeOrder.ts` 类型补充 `rejection: string|null`、`referenceNetValueDate: string|null`。
- [TradeOrderList.vue](../../../../frontend/src/views/trade-order/TradeOrderList.vue) 新增“备注 / 驳回原因”列：原备注普通显示，已驳回单另以红色“驳回原因：原文”显示。投顾/交易员均可见；交易员既有驳回入口保留。实际交易员在页面 Element Plus 提示框填写原因提交后列表刷新显示“已驳回 + 原备注 + 驳回原因原文”。
- [TradeOrderDetail.vue](../../../../frontend/src/views/trade-order/TradeOrderDetail.vue)：基础信息分别展示独立“驳回原因”和“备注”两行（原文、可换行）；明细“净值日期”取 `item.referenceNetValueDate`，空值显示“未知”，参考净值/参考份额仍展示；提示说明快照口径。

### 隔离库验收证据（`TradeOrderHistoryIntegrationTest` + `TradeOrderApiTest` + Chrome）

- 测试库将 F01 设置为参考净值 2.3456、2026-12-18，公共创建 103 申购 F01 1000 元：详情返回 `referenceNetValue=2.3456`（scale 4）、`referenceNetValueDate=2026-12-18`，数据库列及 `CAST(... AS CHAR)` 一致；再把 F01 改为 3.0000/2026-12-21，`FundQueryService` 返回新值，原订单按 ID 与编号查询仍为 2.3456/2026-12-18，数据库原明细未变。
- 旧计划入口 `Plans.create("PORTFOLIO",1,...)` 在 F01=2.3456/2026-12-18 时生成 101、104 两单，含 F01 的明细均保存原净值和日期；随后更新 F01 为 3.0000/2026-12-21，两单详情仍显示原值与 2026-12-18。
- 将新明细 `reference_net_value_date` 置 NULL 模拟 V6 前历史行，详情 `referenceNetValueDate` 返回 null（参考净值仍为 1.2356），当前 F01 有日期 2026-12-18 也不冒用；Chrome 实测明细日期单元格显示“未知”。
- `TradeOrderApiTest.rejectedOrderReturnsRejectionSeparatelyAndKeepsOriginalRemark`：投顾经 `POST /api/orders` 创建备注“原始备注：请保留”，交易员经既有 decision 传 `rejection="重新评估配置：风险等级不匹配"` → 200 REJECTED；投顾 GET 详情返回 status REJECTED、rejection 原文、remark 原文、明细 status REJECTED；GET 列表 `status=REJECTED` 的 `rejection`、`remark` 字段分别为原文，数据库两列独立保存。

## 五、实际测试、构建与页面验收

### 后端全量（隔离 MySQL `jinweilan_test`，项目 `.local/jdk21.0.13_1` + Maven Wrapper）

`backend> .\mvnw.cmd verify`，使用本机 DPAPI 保护的 `test.xml` 设置 `TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC`、`TEST_DB_USER`、`TEST_DB_PASSWORD`（日志不写秘密）。结果 **BUILD SUCCESS，45 通过，0 失败/错误/跳过**：

|测试类|数量|本次覆盖重点|
|---|---:|---|
|AllocationTest|2|既有尾差/平衡|
|FundQueryServiceTest|5|基金字段/状态/空结果/精度（C 接入依据）|
|HealthTest|5|既有健康/权限|
|WorkflowTest|2|既有组合/单户、部分成功、差错重发完整链路回归|
|TradeOrderServiceTest|5|公共创建、精度、幂等/并发、参考日期保存；夹具显式登记合法计划范围|
|TradeOrderValidationTest|5|参数/金额/来源/基金状态校验（消息保持）|
|TradeOrderQueryServiceTest|4|分页/筛选/历史详情（夹具登记计划范围）|
|TradeOrderApiTest|4|原 3 项 + 驳回原因/原备注 HTTP 字段|
|TradeOrderRollbackTest|1|明细持久化异常全回滚/重试|
|TradeOrderConcurrencyTest|3|同键/同账户/跨账户并发|
|**FundTradeRestrictionIntegrationTest**|**5**|P1 限制、计划回滚、制单后状态变化、差错不误标、正常交易|
|**TradePlanScopeApiTest**|**1**|原计划账户范围拒绝、不产生追加/孤立计划、同请求重试原两单|
|**TradeOrderHistoryIntegrationTest**|**3**|公共与旧入口日期快照、更新基金后历史不变、未知日期 null|

最终 test 库业务表 0、用户 0、基金 0（`cleanup-test.sql` 在非事务验收前后清理业务表及测试用户），Flyway 历史到 V6。

### 前端与真实页面

- `frontend> npm.cmd run build`：`vue-tsc --noEmit && vite build` 通过，1681 modules transformed，生成更新后的 `TradeOrderList`/`TradeOrderDetail` 资源。
- 最终后端 jar 对**全新隔离库** `jinweilan_fix_accept` 启动（dev 仅本机教学凭据，Flyway 一次应用 6 个迁移到 v6），临时 Vite dev 5173 代理，Chrome 159 无头 1440×1000；开发库全程未用于写入式验收。
- 用真实 HTTP 创建 3 张隔离单：A=103 申购 F07 10000.00、备注“F07历史净值快照（原备注）”；B=102 申购 F01 500.00、备注“原始备注：请保留用于驳回”；C=104 申购 F05 100.00、备注“旧明细日期未知（原备注）”。创建后数据库 A 明细为 2.3456/2026-12-18；随后将验收库 F07 当前值改为 **3.0000/2026-12-21**，将 C 明细 `reference_net_value_date` 置 NULL 模拟旧历史行。
- 投顾 `tg`：列表 3 行，表头含“备注 / 驳回原因”，三行原备注均可见、投顾无交易员按钮；A 详情明细单元格净值 `2.3456`、日期 `2026-12-18`，页面不出现更新后的 3.0000/2026-12-21；C 详情日期单元格为 `未知`。
- 交易员 `jy`：列表显示 3 行待处理及既有入口；实际点击 B 的“驳回”，在 Element Plus 提示框填写原文 `重新评估配置：风险等级不匹配（保留原文）` 并确认；提示“交易单 #2 已处理 · 已驳回”，B 行显示已驳回、原备注与“驳回原因：原文”，该行不再有决策按钮但保留详情入口。
- 投顾重新登录刷新：B 行显示已驳回、原备注与驳回原因原文；B 详情“驳回原因”和“备注”为独立字段、原文一致，明细状态“已驳回”；操作记录显示 trader 已驳回与 advisor 制单。
- 浏览器网络/运行时异常仅 Vite 默认 `favicon.ico` 404（既有静态资源噪音），无应用 API 非 2xx、无未处理 JS 异常。截图位于被 Git 忽略的 `.local/phase3-fix-{list-advisor,history-detail,unknown-date-detail,trader-reject-dialog,trader-after-reject,advisor-after-reject,rejected-detail}.png`。
- 验收后 `jinweilan_fix_accept` 已 DROP、无头 Chrome/临时 Vite/验收后端已停止；开发库 `jinweilan` 先备份到被忽略的 `.local/pre-fix-v5-v6.sql`（21141 字节，15 表、9 INSERT，Dump completed），再迁移 V1–V6 成功；最终开发库 `trade_order/trade_item/operation_log/settlement/correction_record/rebalance_plan_account` 均 0，基金仍 9。

## 六、跨成员接口约定与协调记录

### 对成员 C（由 C 负责账户侧接入，A 未改其分支）

公共 `FundQueryService` 已核对/保持如下约定，供 C 在 `feature/account-rebalance` rebase/合并后替换旧 `Funds`：

- 字段：`FundVO(code,name,category,riskLevel,netValue,netValueDate,subscriptionStatus,redemptionStatus,status,createdAt,updatedAt)`；`code` 为自然主键/基金 ID，`category` 即基金类型；风险 `R1–R5`；有效 `ACTIVE/INACTIVE`；申赎各自 `OPEN/SUSPENDED/CLOSED`。
- 查询：`getByCode` 缺失→404（不返回 null）；`listByCodes(Collection)` 对 null/空返回空列表、去重按 code 升序、不存在代码省略由调用方处理；`listByType(category)` 精确匹配，未知类型返回空列表不抛错；`listActive()` 仅 ACTIVE；`listByNetValueDate(date)` null 日期参数 400、无匹配空列表；`query(FundQueryRequest)` 条件全空返回全部按代码升序；`isActive/canSubscribe/canRedeem` 对未知/空白代码返回 false。
- 教学目录现为 **9 只**（F01–F09），不是 C 分支旧测试中的 6 只；C 接入时应改用 `FundQueryService`（如 `listByType`/`listActive`/`query`）并更新自己的断言，不应保留重复 `fund/Funds` 业务查询；基金表扩展列由 A 的 V3/V6 管理，C 不改基金表结构。C 的 `AccountQueries`/`AccountRebalances` 可继续用自己负责的账户/持仓服务，或通过 `FundQueryService` 取展示字段；C 侧改动由 C 完成并测试。

### 对成员 B

- 已读 B 的 `ManualPlans`/`Allocation`/`Portfolios` 与文档，匹配规则按 B 当前实现理解；A 不修改匹配算法或 B 的文件。B 仍调用 `Orders.create`，其制单自动获得统一基金限制、V6 净值日期快照与 V5 账户范围登记（`Orders.createInternal` 是统一入口），保留 B 计划/预览/确认/标准配置发布职责。
- **集成风险待协调**：B 远程分支新增的 `V3__manual_portfolio_plan.sql` 与 A 已提交的 `V3__phase2_trade_order_foundation.sql` 版本号冲突。`develop` 当前只有 V1/V2；建议先审查/合入 A（占 V3–V6），B rebase 后将手动作业迁移改为下一个可用版本（如 V7，以 develop 最新历史为准）再联调，不得改 A 已执行迁移或覆盖文件。B 的合并/验证未由 A 在本分支执行，记入 ISSUES I16。

## 七、修改文件

- 后端修改：`order/Orders.java`（统一校验、日期快照、登记范围）、`order/service/impl/TradeOrderCommandServiceImpl.java`（共用校验、范围判断）、`settlement/Decisions.java`（执行前复核）、`order/entity/TradeOrderItem.java`、`order/mapper/TradeOrderMapper.java`、`TradeOrderItemMapper.java`、`order/vo/TradeOrderItemVO.java`、`TradeOrderListVO.java`、`resources/mapper/order/TradeOrderQueryMapper.xml`。
- 后端新增：`order/service/FundTradeValidator.java`、`resources/db/migration/V5__plan_account_scope.sql`、`V6__item_reference_net_value_date.sql`。
- 前端：`src/api/tradeOrder.ts`、`views/trade-order/TradeOrderList.vue`、`TradeOrderDetail.vue`。
- 测试：新增 `FundTradeRestrictionIntegrationTest`、`TradePlanScopeApiTest`、`TradeOrderHistoryIntegrationTest`；更新 `TradeOrderApiTest`、夹具 `TradeOrderServiceTest`、`TradeOrderQueryServiceTest`、`cleanup-test.sql`（清理测试用户及新范围表）。
- 文档：本日志、`docs/modules/TRADE_ORDER.md`、`docs/api/API_CONTRACT.md`、`docs/architecture/{DATABASE,ARCHITECTURE,MODULES}.md`、`docs/development/{DECISIONS,ISSUES,PROGRESS,TASKS}.md`、`docs/testing/TEST_REPORT.md`、`README.md`（均追加 Pan/实际时间）。

## 八、未验证项与后续

- 未与 B/C 直接通信确认；仅核对远程提交并记录契约/集成建议。B/C 分支未合并进本分支，三方合并后的编译/测试、C 的 `Funds` 替换与 B 的 V3 迁移重编号需由对应成员/负责人联调确认，不宣称已联调通过。
- 未对开发库执行写业务数据验收；开发库只做备份后的 DDL 迁移。性能/高并发压测、真实资金/外部行情、完整状态机与冲正仍不在本轮范围。
- 交付方式：本轮改动已提交并推送到 `feature/trade-order`，提交 `5f6ce0d`（`fix(trade-order): enforce fund limits and plan account scope`）；已创建开放 PR **#2**：https://github.com/paneumamm/jinweilan-smart-mobile-assistant/pull/2 ，base `develop`、head `feature/trade-order`。未直接推 `develop`/`main`，未合并 PR；建议先审查 A 再集成 C，通过审查/联调后由有权限的负责人按流程合并。

## 九、指令验收对照

|指令条目|状态|证据|
|---|---|---|
|统一基金限制覆盖直接/账户/组合/差错；整笔回滚|PASS|FundTradeValidator + Orders/Command/Decisions；限制集成测试 5 项|
|103 申购 F07 10000 执行；直接转换与账户调仓转出拒绝；持仓不变/无新待处理/无孤立计划|PASS|FundTradeRestrictionIntegrationTest 第 1 项真实库断言|
|F08/F09、制单后状态变化、正常交易、差错失败不误标|PASS|同测试第 2–5 项；F06 失败后恢复重发成功|
|计划范围只允许原账户；102 追加拒绝且无新增；同请求重试返回原两单；合法多账户/重复请求|PASS|V5 + resolveSource；TradePlanScopeApiTest 真实 HTTP/MySQL|
|明细同时存参考净值与日期，XML 读明细，历史未知显示未知；改基金后原值不变|PASS|V6 不回填；HistoryIntegrationTest 3 项；Chrome A/C 详情|
|查询接口独立 rejection；两页面展示原文并保留原备注|PASS|VO/XML/前后端；TradeOrderApiTest 新用例；Chrome 交易员实际驳回→投顾刷新|
|与 C 确认接口、C 负责接入|已核对并记录，待 C 联调|第六节契约；未改 C 分支|
|隔离库全量后端、前端构建、双角色页面、清理|PASS|45 项后端、npm build、Chrome 双角色；验收库已 DROP，开发库业务表 0|
|文档日志签名 Pan+时间|PASS|本日志及同步文档；旧历史保留|

> 修改者签名：Pan　|　修改时间：2026-12-22 18:53:54 +08:00
