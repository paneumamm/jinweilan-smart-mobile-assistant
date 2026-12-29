# 交易单管理

成员 A · `feature/trade-order` · [开发日志](../development/logs/trade-order/)

## 需求与流程

统一创建建仓、调仓及差错单，交易员按账户和类型查看、下单或填写驳回原因。

计划或差错服务调用 Orders.create → PENDING → 交易员决策 → 成功、失败、部分成功或驳回。模拟超时保持待处理。

## 代码与接口

前端 `/trade-order` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

order/Orders、order/Leg、audit/Audit；与 D 共同核对 settlement/Decisions 的锁和终态更新。

POST /api/orders/{id}/decision，传 scenario 或 rejection。依赖 trade_order、trade_item、operation_log。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-04 已验证重复提交仅交割一次。待评审驳回粒度（I03）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00

## Phase 2：基础数据、创建/查询服务与交易单页面

2026-12-21 在既有交易单模块完成 Phase 2 基础建设。历史流程与验证记录保留；本阶段不提前扩展状态机、模拟网关或交割逻辑，只把 B/C/D 依赖的公共契约落地并保持 Phase 1 兼容。

### 领域模型与口径

- 主表 `trade_order`（实体 `TradeOrder`）：除保留既有 `kind/plan_id/status/rejection/created_at`，新增 `orderNo`、`sourceType`、`sourceId`、`accountId`、`portfolioId`、`totalAmount`、`createdBy`、`remark`、`createdAt/updatedAt`、`idempotencyKey/Hash`。`status`：`PENDING/SUCCESS/PARTIAL/FAIL/REJECTED`；来源：`OPEN/PORTFOLIO_REBALANCE/ACCOUNT_REBALANCE/CORRECTION`。`orderNo` 唯一，`sourceId` 非全局唯一（同一计划/来源可跨账户）。
- 明细实际表 `trade_item`（实体 `TradeOrderItem`）：目标基金 `targetCode/fundCode`、可选来源基金 `sourceCode`、方向 `SUBSCRIBE`（现金申购，无来源）/`CONVERT`（基金转换，来源必有且不同）、申请金额 `amount/tradeAmount`、创建时参考净值 `referenceNetValue`、参考份额估算 `tradeQuantity`、`itemStatus`。`CONVERT` 是 Phase 1 的等额转换腿，一份明细只计一次金额；不支持独立赎回或按份额发起。参考份额 = 申请金额 ÷ 目标基金参考净值，HALF_UP 保留 4 位，仅教学参考。
- 金额 `BigDecimal`/`DECIMAL(20,2)`，净值 `DECIMAL(12,4)`，参考份额 `DECIMAL(20,4)`，权重 `DECIMAL(12,10)`；禁止 float/double 精确计算。主表 `totalAmount = Σ items.tradeAmount`。详细列/约束见 [DATABASE.md](../architecture/DATABASE.md)。

### 服务、数据访问与依赖

- 基金基础数据归 A 的公共只读服务 `fund.service.FundQueryService`（MyBatis-Plus `FundMapper`）：`getByCode/listByCodes/listByType/listActive/listByNetValueDate/query/isActive/canSubscribe/canRedeem`。A 创建校验用批量查询，B/C 可查类型/净值/申赎状态，D 可复用同类基金查询；不跨模块访问 Mapper，不接实时行情，不做因子。数据初始化只在 dev 教学环境可重复 upsert。
- 创建公共服务 `order.service.TradeOrderCommandService.createOrder(CreateTradeOrderRequest)`，实现 `TradeOrderCommandServiceImpl` + `TradeOrderWriter` + `TradeOrderMapper`/`TradeOrderItemMapper`。请求含来源、来源 ID、账户、可选组合、备注、幂等键、操作人、1–200 条明细；`createdBy` HTTP 以 Principal 覆盖。输出 `TradeOrderCreatedResult`。
- 创建事务先锁账户行，再检查幂等、来源、基金（存在/有效/可申赎/来源与目标不同）、同账户 PENDING 冲突，写主表、明细、CREATE 操作记录；全流程单事务，任一明细写失败整体回滚。`READ_COMMITTED` + `(account_id, idempotency_key)` 唯一索引解决同键跨账户并发死锁；同账户哈希比对相同返回原结果 `duplicate=true`，不同内容 409。同一计划多账户可用同键各建一单；同账户有待处理单时拒绝重叠制单。创建只到 `PENDING`，不执行、不写交割、不改持仓、不标成功。
- 查询公共服务 `order.service.TradeOrderQueryService`（`TradeOrderQueryMapper` + XML）：ID、编号、来源类型/来源 ID、账户、组合、状态、创建时间闭区间分页；默认 20 最大 100，`created_at DESC,id DESC`；详情含按 id 升序的逐笔基金/方向/金额/参考净值/估算份额/状态。VO 与 DTO 位于 `order/dto`、`order/vo`，不直接暴露实体。
- 来源校验：计划来源 `sourceId` 必须为存在的 `rebalance_plan.id` 且 scope/subject 与账户匹配并写 `planId`；差错来源须为失败 settlement 且未关联重发；OPEN 为外部引用。通用 `POST /api/orders` 只允许 advisor 且禁止直接创建 CORRECTION，差错由 D 的 `Corrections` 调用 `Orders.createCorrection` 写 `correction_record`。
- 既有 `order.Orders` 保留 `create(...)` 签名作为 Phase 1 适配层，内部复用新实体/Mapper；`Corrections` 改调 `createCorrection`，`Decisions`/`Orders.finish` 同步 `itemStatus`。不改 B/C 的 `Plans`/`Allocation`，不改 D 网关、交割或记账算法。`audit.Audit` 继续写操作记录；新代码仍只访问本模块 Mapper 或公共 Service。

### 页面与 API

- `/trade-order`：`frontend/src/views/trade-order/TradeOrderList.vue` + `api/tradeOrder.ts`，真实 `GET /api/orders`。列：交易单编号、来源、财富账户（含名称）、组合、申请总金额、状态、创建时间、操作。筛选：编号片段、来源、账户（来自真实 workspace 账户列表）、状态、创建时间起止（浏览器 datetime-local → ISO Instant），查询/重置；加载、错误 alert、空状态、中文真分页。投顾只读；交易员既有“一键下单/驳回”及模拟结果选择保留并标注沿用 Phase 1，不当作 Phase 2 新状态机成果。
- `/trade-order/:id(\\d+)`：`TradeOrderDetail.vue`，真实 `GET /api/orders/{id}`。展示编号/状态/总金额、来源/来源标识、交易类型、账户/组合、操作人/时间/备注、逐笔方向/转出转入基金与类型/申请金额/参考净值及日期/参考份额估算/明细状态；既有 `workspace.logs` 只读展示并标注 Phase 4 继续统一完善。
- 路由仅在 `/trade-order` 分流到新组件，其余四路由继续 `Trading.vue`；`App.vue` 详情归并到交易单标签。
- HTTP：`POST /api/orders`（advisor）返回创建结果；`GET /api/orders`（两角色）分页；`GET /api/orders/{id}`（两角色）详情。完整参数、响应字段、错误码、Java 签名与示例见 [API_CONTRACT.md](../api/API_CONTRACT.md)。策略：Controller 只校验协议与转发，Service 负责事务/状态/幂等，业务异常统一 `ApiResponse`。

### 当前进展与验收

- Phase 2 实现与验证已完成：后端 `mvnw.cmd verify` 35 项通过（旧 9 + 新 26），前端 `npm.cmd run build` 通过；真实隔离 MySQL 全新空库迁移 V1–V4 成功，开发库备份后增量升级至 V4 且交易表保持 0；无头 Chrome 走通投顾登录→空列表→真实 HTTP 创建 4 张不同来源单→分页/全部筛选/时间范围/空/错误/重置→多明细详情→返回→交易员视图保留操作入口。
- 证据、实际命令、问题修复（并发索引死锁）、截图（本机忽略目录）与未验证边界详见 [Phase 2 开发日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md) 和 [测试报告](../testing/TEST_REPORT.md)。
- 遗留：I01–I05 规则仍待确认；独立赎回/份额发起/净值成交/费用等不在本阶段；纯新增 HTTP 创建无 CORRECTION；旧单回填无真实旧样本；I06 Flyway 警告、I09 workspace 全量/内存令牌、I10 份额估值仍延续。Phase 3 建议 B/C 优先调用公共 Command Service，D 评审差错创建统一到服务内部校验；状态机/下单驳回扩展留 Phase 4。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复：统一基金限制、计划范围与历史详情（2026-12-22）

依据审查修复指令在 Phase 2 基础上补齐以下契约；不改变 B/C 的调仓算法、D 的交割/差错职责及既有接口签名。

### 基金交易限制（唯一口径）

- `order/service/FundTradeValidator.requireTradable(List<Leg>)` 是公共命令、旧 `Orders.createInternal`（含 `Plans.create` 的组合/账户计划、B `ManualPlans`、D `Corrections.resend`）及执行前复核共用的校验组件。现金申购目标须存在、有效 `ACTIVE`、申购 `OPEN`；基金转换还必须来源存在、有效、赎回 `OPEN`，任一明细不合法抛 404（不存在）或 409（停用/不可申赎/不可赎回）并使整笔创建或执行事务回滚。
- `Orders.createInternal` 与 `TradeOrderCommandServiceImpl` 不再各自实现状态判断；`Decisions.decide` 在锁单、锁账户之后和调用 `TradingGateway` 之前读取该单全部明细再次 `requireTradable`。已暂停/停用基金的执行失败后订单与明细仍为 `PENDING`、无交割/入账/终态日志，恢复可交易后可重新决策；驳回分支不受限制。开发库/测试库未对暂停基金发生持仓变动。

### 计划的账户范围快照

- `V5__plan_account_scope.sql` 新增 `rebalance_plan_account(plan_id,account_id,created_at)`，为 A 协调的订单/计划边界表；`Orders.createInternal` 在实际计划制单的同一事务登记账户，旧计划按既有 `trade_order.plan_id/account_id` 回填。`Plans.create` 的账户锁定、匹配、逐户制单、整批回滚与按 requestId 幂等返回逻辑保持，B 手动作业和 C `AccountRebalances` 经 `Orders.create` 自动获得登记。
- `TradeOrderCommandServiceImpl.resolveSource` 对 `PORTFOLIO_REBALANCE`/`ACCOUNT_REBALANCE` 除 scope/subject 外必须确认账户在 `rebalance_plan_account`（或该计划确有该账户订单兜底）；否则 409/40900“财富账户不在来源调仓计划确定的范围内”。仅所属组合同为 1 不再足以用原计划给 102 追加订单。同键同内容重放仍返回原结果，同请求编号重试计划仍返回原订单编号，不新增计划/范围/订单。

### 历史参考净值日期与驳回原因

- `V6__item_reference_net_value_date.sql` 给 `trade_item` 增加 `reference_net_value_date DATE NULL`；V6 前历史行保持 NULL 不回填。公共命令与旧 `Orders.createInternal` 创建明细时同时写 `reference_net_value`、`reference_net_value_date`（及估算份额）。详情 VO 明细字段为 `referenceNetValueDate`（替代原 `netValueDate` 名称）；`TradeOrderQueryMapper.xml` 只从 `trade_item` 快照列读取，不再取 fund 当前 `net_value_date`，基金后续改净值/日期不影响原订单，NULL 时接口返 null、页面显示“未知”。
- 列表/详情 VO 增加独立 `rejection`，XML 映射 `trade_order.rejection`；`remark` 保持原值。列表“备注 / 驳回原因”列同时显示原备注与驳回原文；详情基础信息独立展示“驳回原因”“备注”两行。交易员既有驳回提交后，投顾刷新列表/详情均看到原文与已驳回状态。

### 数据口径与验收

- 金额/份额/净值/权重精度沿用 [DATABASE.md](../architecture/DATABASE.md)；新接口字段/错误/幂等与 C 接入约定见 [API_CONTRACT.md](../api/API_CONTRACT.md)。未变更订单基础状态枚举，未新增执行/入账业务。
- 实际测试：后端隔离 MySQL **45/45 通过**（新增 `FundTradeRestrictionIntegrationTest` 5、`TradePlanScopeApiTest` 1、`TradeOrderHistoryIntegrationTest` 3，`TradeOrderApiTest` 增至 4 并覆盖 rejection/remark），前端构建通过，Chrome 双角色实测历史日期、未知日期、交易员页面驳回与投顾刷新显示原文。完整命令、证据、未验证项与 B/C 集成注意事项见 [审查修复日志](../development/logs/trade-order/2026-12-22-review-fixes.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3：调仓交易单创建与联调（2026-12-22，待审查）

状态：代码、自测、A/C/B 隔离副本模拟与文档已完成，**待负责人审查**；按指令未提交/推送/创建 PR，不宣称阶段验收或 develop 集成完成。

### 统一入口与职责

- `TradeOrderCommandService` 保留 `createOrder(CreateTradeOrderRequest)`，新增受限的 `createPlanOrders(CreatePlanOrdersRequest)`。后者由计划模块完成账户锁定、匹配/选户/金额明细计算后调用；订单模块不重算调仓方案，只统一校验来源/归属/基金/金额、保存快照/幂等、原子写入计划、实际账户范围、主表/明细/CREATE 日志。普通 HTTP `/api/orders` 不能登记或扩展计划范围，`CORRECTION` 仍只走 D 的专用重发。
- `TradeOrderAssembler` 是唯一装配规则：新请求与旧 `Leg` 都规范化为 `NormalizedItem`，共享金额两位小数正数/上限、金额总计、基金交易限制、参考净值/日期/四位估算份额、幂等指纹、实体构造；`TradeOrderWriter` 统一主表/明细/日志持久化。`TradeOrderCommandServiceImpl.createOrder`、`Plans→createPlanOrders` 和旧 `Orders.createInternal` 均复用，不再两套独立规则。
- `Plans.create` 保留原签名、返回订单 ID 数组、组合匹配/Allocation 选户和单户规则；仅把已定提案交给 `createPlanOrders` 原子落库，不再自行插计划/逐户旧调用。PORTFOLIO→`PORTFOLIO_REBALANCE/REBALANCE`；ACCOUNT 调仓→`ACCOUNT_REBALANCE/REBALANCE`；ACCOUNT 现金建仓保留 `kind=OPEN/source_type=OPEN/plan_id` 关联、仍按 requestId 重放。
- B `ManualPlans` 仍可调用旧 `Orders.create`（签名/ID 返回保持）经同一装配器/写入器过渡；B 匹配与手动算法原样、模拟合并真实路径通过。C `AccountRebalances→Plans.create` 自动走统一计划服务；C 旧 `fund/Funds` 清理仍由 C 负责。D `Corrections.resend→Orders.createCorrection`、`correction_record`、`Decisions` 执行前复核保持兼容。

### 事务、锁、幂等与首次制单

- 新计划批次最外层 `READ_COMMITTED`：先校验草案、按账户 ID 升序 `FOR UPDATE` 锁账户；锁定读 plan；重放直接返回原单（即使原单已完成/驳回），不按最新持仓重选/不追加。首次先完成全批金额/基金/快照校验及所有账户锁定读 PENDING 检查，再同一事务写 `rebalance_plan`→`rebalance_plan_account`→逐户主表/明细/日志；任一异常整批回滚无孤立计划/范围/订单/日志，修正后可重试。普通单户/组合最终都由计划模块先锁定/选户；新服务内部全部用锁定读，兼容外层实际 RR（如 C `AccountRebalances` 的事务）。
- 计划键/UUID 按 `(accountId,idempotencyKey)` 作用域供各户共用并可重放；已完成/驳回原计划换新键追加同账户仍 409，新 requestId 按独立计划重新匹配；历史无 `idempotency_hash` 的订单按已持久化来源/明细重建指纹，同内容重放、异内容 409，不重复写单。通用命令并发同键同内容原单、同键异内容 409、同账户不同键仅一单 PENDING、不同账户可共用同键。
- 创建仅到 PENDING，不调用网关、不改现金/持仓、不写 settlement/correction_record；响应/来源/字段完整说明与 B/C Java 调用示例见 [API_CONTRACT.md](../api/API_CONTRACT.md) 与 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)。

### 查询/页面与验收

- 列表/详情/API 复用 Phase 2 字段与页面，已可核对来源类型/计划 UUID、账户/组合、总额、方向/金额/参考净值日期/估算份额/状态、历史未知日期和驳回原因；Phase 3 无前端源码改动。Chrome 投顾真实页面从组合调仓提交计划生成 #1/#2，双角色刷新列表/详情；基金改净值/日期后历史快照仍显示原值。
- A 单分支官方 `scripts/test-backend.ps1`：**51/51 通过**（含新增 Phase3PlanOrderIntegrationTest 4、Phase3PlanAtomicityTest 1，并发测试增至4）；`npm ci`/`npm run build` 通过（1681 modules）。隔离副本模拟合并 B `685bc97`、C `f8df1a3`（草案提交 `2bdcf84`）：后端 **59/59 通过**、前端构建通过（1687 modules）；副本中 B V3 迁移重编号 V7，仅模拟不写入组员分支。T01–T09 逐项结果/数据库断言/未验证见 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)、[测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## PR #4 制单/执行并发死锁修复（2026-12-22，待复审）

- **统一锁序**：所有对 PENDING 交易单的决策必须先按账户 ID 取得 `wealth_account` 行锁，再锁定读 `trade_order`；禁止先 `orders.lock(order)` 后 `accounts.lock`。制单（通用/计划批次/旧 Orders/差错）保持先账户、再计划/幂等/PENDING 锁定读。
- [Decisions.decide](../../backend/src/main/java/com/jinweilan/trade/modules/settlement/Decisions.java) 最外层事务显式 `READ_COMMITTED`（HTTP Controller 非事务，直接调用本方法即真实最外层）。先 `orders.findAccountId(id)` 无锁定位，再 `accounts.lock`，再 `orders.lock(id)` 锁定读复核仍为 PENDING 且账户归属一致；之后才参数/驳回/当前基金复核/调用网关。定位查询不持有订单锁，不形成订单→账户反向等待；RC 使等待账户锁后的状态、基金和持仓读为最新已提交版本，不靠内层隔离覆盖外层 RR。C `AccountRebalances` 外层 RR 路径仍先账户锁后才普通快照读，P-first/T-first 两方向验证通过。
- [Orders](../../backend/src/main/java/com/jinweilan/trade/modules/order/Orders.java) 新增只读 `findAccountId(long)` 作为订单→账户定位，供决策先锁账户；原 `lock/finish/create/createCorrection` 签名、SQL、返回/错误语义和网关/持仓/交割逻辑保持。D 未来接入回执/差错时须保持账户→订单顺序；共享只增方法向后兼容，`stash` 中 Phase 4 WIP 与当前分支 D 文件未修改。
- 回归：[TradeOrderDeadlockRegressionTest](../../backend/src/test/java/com/jinweilan/trade/TradeOrderDeadlockRegressionTest.java) 两方向各5次真实库（旧版 P-first 5次可复现死锁、修复后10/10通过）；[TradeOrderDecisionConcurrencyTest](../../backend/src/test/java/com/jinweilan/trade/TradeOrderDecisionConcurrencyTest.java) 覆盖双执行/驳回竞争/不同账户独立与网关计数。真实 HTTP 修复前 P=409/T=500，修复后 P-first与T-first各5轮均T=200 SUCCESS、P=409业务原因正确、DB仅1计划/1成功终态/1笔交割。全量 Maven verify **70通过0失败0错误0跳过**。详见 [修复日志](../development/logs/trade-order/2026-12-22-pr4-deadlock-fix.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

## Phase 4 下单、驳回与状态管理（2026-12-22，自测完成待审查）

- **统一状态**：[OrderStatePolicy](../../backend/src/main/java/com/jinweilan/trade/modules/order/service/OrderStatePolicy.java) 是唯一转换/汇总规则；`Orders.finish` 校验仅 PENDING→终态并条件更新主单、REJECTED 同步全明细、审计终态。`Decisions` 最外层 RC，沿用定位只读→账户行锁→订单 PENDING 锁定读复核→当前基金复核→网关；A 直接按数据库原始明细逐笔写 `settlement`/`item_status`、成功腿才 `Positions.transfer`，全在同一事务。D 最新 `SettlementReceipts` 共享衔接需要 `Orders.lockForResult(recordItemResult)`，本次保持增量兼容；真实合入/委托口径见 [Phase 4 日志](../development/logs/trade-order/2026-12-22-phase-4-trade-order.md)。
- **决策契约**：`POST /api/orders/{id}/decision` 仍仅 trader/Principal，成功返回状态字符串。只接受 `scenario`∈SUCCESS/FAIL/PARTIAL/TIMEOUT 或 `rejection` 二选一；双提供/均无/未知场景/非法原因400，rejection trim后1–200保存trim原文（原备注保留）；单明细 PARTIAL 在网关前409；不存在/终态/TIMEOUT/暂停基金业务冲突409，未知状态不吞异常。回执完整性按明细ID：缺项、重复明细、重复执行号、跨单、金额/失败原因非法整笔回滚；乱序完整合法正确归属。PENDING 失败/超时/技术异常保持 PENDING/明细PENDING且资产/终态日志全回滚，可同单重试；终态重复/交叉409不重复网关/交割/日志。
- **历史接口**：新增 `GET /api/orders/{id}/logs?page=1&size=20`，投顾/交易员只读，匿名401，不存在404，非法分页400；返回 `PageResult<TradeOrderLogVO>`（id/orderId/orderNo/actor/action/occurredAt），时间升序、id升序稳定，空历史空页；缺失字段保留 null/空，页面显示未知；原 `/api/workspace` 保留。无需迁移。
- **查询/页面**：列表 VO 增 `itemCount`；明细 VO 增可靠交割失败原因 `failureReason`。共用 [TradeOrderDecision.vue](../../frontend/src/components/TradeOrderDecision.vue) 在列表/详情仅给交易员 PENDING 操作；确认框展示单号/来源/账户/总额/笔数/场景，单明细禁 PARTIAL；驳回表单trim字数/空值校验、取消不发请求、提交中禁重复；409/超时/网络未知分别提示并重查，成功刷新主单/明细/历史，列表保留筛选分页；详情独立历史分页/失败重试，快速切换序号防串单，失败腿显示可靠原因，份额始终标估算。
- **证据**：A 集成分支官方 verify **88通过/0失败/0错误/0跳过**；npm ci/build通过1690模块；两独立Chrome会话T12真实完成列表成功、详情驳回、单明细禁选、取消、另一终端竞争409重查、投顾刷新一致只读，无JS异常/5xx。临时模拟合并D `5ff13e2`：122项121通过，D直接回执8+6等通过，唯一失败为D旧合同对不存在账户错误文案与最新C契约不一致；前端1698模块构建通过。D尚未真实合入develop，不宣称正式联调。T01–T12逐项/数据库证据见 [Phase 4 日志](../development/logs/trade-order/2026-12-22-phase-4-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00

## Phase 5 与交割/差错模块收口（2026-12-23，待审查）

- 本地集成分支已并入 D `settlement-correction@5ff13e2`。HTTP `Decisions.decide` 现在只负责参数/锁序/状态前置/当前基金复核/网关，回执交给 D `SettlementReceipts.ingest` 唯一完成幂等/冲突/缺项校验、交割、逐笔明细终态、成功腿持仓与订单汇总；A 不再直接写 settlement/item_status/positions。`Orders.finish` 仍唯一写主单终态+审计并执行 OrderStatePolicy，`recordItemResult` 继续共享给 D。
- PR #4 锁序保留且扩展到 D 直接入口：`Decisions` 及 `SettlementReceipts.ingest` 均无锁定位账户→账户行锁→订单锁定读；A 最外层 RC 保持。制单/执行两方向、双执行/驳回竞争回归通过。
- 合并 D 失败筛选/替代基金/重发单/重发历史服务与页面、权限GET只读；真实HTTP F05→F06重发成功、重复409、原FAIL三笔保留；最终后端122项全通过、前端1698模块构建、投顾Chrome三张页面证据。无需新迁移，未提交/推送，详见 [Phase 5 日志](../development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00

### 调仓结果

交易单详情展示原单状态、已执行金额及原目标缺口。投顾可从失败交割进入差错处理，交易员可查看进度。重发单可返回原单。结果只回放本次调仓及关联重发的成功交割，后续独立调仓不会影响历史对比。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-26 00:23:27 +08:00

### 交易单追踪与差错处理

列表、详情和模拟确认按创建时间比较最近 10 分钟内同账户、相同来源与目标及金额的前单明细，仅前单待处理或该笔成功时预警。命中或检查不可用时需交易员手动确认已核对。详情按主单、审计日志和交割时间展示生命周期，使用重发单日志独立展示重发结果。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-29 21:09:02 +08:00
