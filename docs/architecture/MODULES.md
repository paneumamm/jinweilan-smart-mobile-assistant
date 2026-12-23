# 模块所有权

后端相对 backend/src/main/java/com/jinweilan/trade/modules/。五条业务路由共用 views/Trading.vue。下表描述职责边界，实际类映射见下文。

|目录|职责与服务|调用方需要的依赖（本模块向外调用）|拥有的数据|
|---|---|---|---|
|system|健康、教学初始化、业务读写入口|数据源|User、Role|
|fund|查标的及分类|无|Fund|
|account|按财富账号查询|无|Account|
|portfolio|获取标准配置快照|fund|Portfolio、PortfolioComponent|
|position|查实际持仓快照|account、fund|Position|
|portfolio_rebalance|匹配账户、生成组合计划并请求制单|portfolio、position、account、order|RebalancePlan 组合范围|
|account_rebalance|比较单户偏差并请求制单|portfolio、position、account、order|RebalancePlan 单户范围|
|order|统一创建、分类、下单与驳回|TradingGateway、audit|TradeOrder、TradeOrderItem|
|settlement|获取结果、匹配明细、提供失败查询|TradingGateway、order、audit|Settlement|
|correction|引用失败结果、校验同类替换并委托重发|settlement、fund、order、audit|CorrectionRecord|
|audit|追加操作记录|无|OperationLog|

两个调仓范围统一由 portfolio_rebalance/Plans 与 Allocation 处理。account_rebalance 保留单户职责说明。account/Accounts 锁定范围，portfolio/Portfolios 加载金额及权重，position/Positions 执行划转。fund 通过查询取得分类数据。order/Orders 创建订单并更新终态，settlement/Decisions 编排交易员决策及结果入账，correction/Corrections 校验同类替换并委托制单。audit/Audit 保存日志。当前模拟网关和聚合查询直接读取必要的关联表，不调用其他模块 Mapper。身份校验位于 security。

```mermaid
sequenceDiagram
 participant A as 投顾
 participant P as 组合或账户调仓
 participant O as 交易单
 participant G as 模拟网关
 participant S as 交割单
 participant C as 差错处理
 A->>P: 选定范围及目标
 P->>O: 请求制单
 alt 交易员驳回
 O-->>A: 记录驳回
 else 交易员下单
 O->>G: 提交指令
 G-->>O: 受理引用（由决策服务协调）
 S->>G: 按引用查询
 G-->>S: 逐笔结果
 S->>O: 执行摘要
 C->>S: 查失败明细
 A->>C: 选择同类替代标的
 C->>O: 新指令待交易员处理
 end
```

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 模块设计与维护人

[交易单管理（A）](../modules/TRADE_ORDER.md) · [组合调仓（B）](../modules/PORTFOLIO_REBALANCE.md) · [账户调仓（C）](../modules/ACCOUNT_REBALANCE.md) · [交割单管理（D）](../modules/SETTLEMENT.md) · [差错处理（D）](../modules/CORRECTION.md)

A 兼管系统集成。分支与日志见[协作规范](../development/COLLABORATION.md)。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

## Phase 2 公共基础与订单模块落地

2026-12-21 实际实现与职责更新（历史分工表保留）：

|目录/归属|实现与实际调用|
|---|---|
|`fund`（成员 A，公共基础数据）|Phase 1 未把基金查询落实到其他成员。新增 `fund/entity/Fund`、`mapper/FundMapper`、`service/FundQueryService`、`dto.FundQueryRequest`、`vo.FundVO` 与风险/有效/申赎状态枚举；提供按代码/ID、类型、批量、有效、净值日期和组合条件查询。沿用 `fund.code` 自然主键并扩展风险、净值、净值日期、申购/赎回/有效状态。供 A 创建校验及 B/C/D 查询，不接实时行情、不做因子计算。|
|`order`（成员 A）|新增 `entity.{TradeOrder,TradeOrderItem}`、`mapper.{TradeOrderMapper,TradeOrderItemMapper,TradeOrderQueryMapper}`、`dto/vo/enums`、`service.{TradeOrderCommandService,TradeOrderQueryService,TradeOrderWriter}` 与 `controller.TradeOrderController`。创建只写待处理申请；查询供列表/详情和后续 D 交割关联。`Orders` 保留旧签名作为 Phase 1 适配层，`Plans` 与 `Allocation` 算法仍归 B/C 共用，A 未重复实现调仓算法。|
|`settlement`（成员 D 主责，A 协调）|既有 `Decisions` 仍负责锁单、模拟执行、写交割与入账；仅增加同一事务内同步 `trade_item.item_status`，未改变网关和持仓职责。请 D 在合并验收时复核共享链路。|
|`correction`（成员 D 主责，A 协调）|既有 `Corrections` 保留校验与 `correction_record` 写入；制单改调用 `Orders.createCorrection(account, settlementId, leg, actor)`，使新增来源/幂等字段可追溯，不改变同类替换规则。|
|`audit`（公共）|既有 `Audit.log` 继续追加操作记录；Phase 2 创建在主表/明细同一事务写 `CREATE`，状态操作仍由既有 `Orders.finish`/`Decisions` 写入。|
|前端共享入口|`/trade-order` 改为 `views/trade-order/TradeOrderList.vue`、详情为 `TradeOrderDetail.vue`，仅此路由从通用 `Trading.vue` 分流；交易员既有下单/驳回保留。其他四路由、组合概览、登录和布局不变。|

跨模块调用遵循 Java Service / DTO，不直接访问其他模块 Mapper。新代码不要求其他模块同时迁移到 MyBatis-Plus；完整证据与遗留见 [Phase 2 独立日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md)。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复后的职责补充（2026-12-22）

|范围|职责/边界|
|---|---|
|`order`（A）|新增 `FundTradeValidator` 统一基金申赎/有效状态校验并服务旧适配层、公共命令与执行前复核；`Orders.createInternal` 仍是计划/账户/差错旧入口的统一写入口，负责 V6 快照与 V5 范围登记；`TradeOrderListVO/TradeOrderItemVO` 增加 rejection/referenceNetValueDate。A 不修改 B/C 的匹配/调仓算法或 D 的差错校验规则。|
|`rebalance_plan_account`（A 协调）|计划创建时实际账户范围快照，由 `Orders.createInternal` 同一事务登记；`TradeOrderCommandServiceImpl.resolveSource` 消费以禁止越范围追加。B 的 `Plans/ManualPlans` 与 C 的 `AccountRebalances` 继续走既有调用，不直接写该表；B/C 在各自分支 rebase 后自动生效。|
|`settlement`（D 主责，A 协调）|`Decisions.decide` 在提交网关前调用 A 的 `FundTradeValidator` 复核当前状态；仅新增保护点，不改变网关场景、交割或记账归属。需 D 在合并联调时复核此共享链路。|
|`fund`（A 公共）|`FundQueryService` 契约保持，供 C 后续替换旧 `fund/Funds`；C 负责其账户侧接入与测试，A 未跨分支修改。B 远程 V3 迁移编号冲突待集成协调。|
|`frontend`|交易单列表/详情只增展示 rejection、referenceNetValueDate（null 显示未知）与原备注保留；其他模块页面未改。|

详见 [审查修复日志](../development/logs/trade-order/2026-12-22-review-fixes.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3 模块协作补充（2026-12-22）

|模块/层|职责|
|---|---|
|`order`（A）|`TradeOrderAssembler` 统一装配、`TradeOrderCommandServiceImpl.createPlanOrders` 原子计划批次、`TradeOrderCommandService` 新方法；`Orders` 为旧调用适配；继续拥有订单/明细/范围/幂等/快照/CREATE 日志，不计算调仓方案、不调用网关。|
|`portfolio_rebalance/Plans`（B/C 共用，A 集成适配）|保留原账户锁/匹配/Allocation/响应；删除自行写计划和逐户旧调用，委托订单服务原子计划制单。B `ManualPlans` 原样调用旧 Orders 可过渡；C `AccountRebalances` 经 Plans 自动统一，C 仍负责其查询与后续 FundQueryService 接入。|
|`settlement`/`correction`（D）|不改 D 文件；`Decisions` 执行前基金复核/状态流与 `Corrections→Orders.createCorrection` 仅回归，通用 HTTP 继续拒绝 CORRECTION。|
|数据库|Phase 3 无新增迁移；V5 范围表/实际计划写入现在由统一批次服务维护；模拟合并 B 的 V3 manual 需重编号 V7，非 A 分支改动。|

更细的 T01–T09、跨分支模拟结果见 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## PR #4 共享衔接（2026-12-22）

`order.Orders` 增加只读 `findAccountId` 供 `settlement.Decisions` 先定位再按账户→订单顺序加锁；`Decisions` 签名/返回及内部交割写入未变，最外层RC。`order` 不调用持仓/交割Mapper，`settlement` 仍共享编排，B/C制单/D差错既有入口不改。详见 [修复日志](../development/logs/trade-order/2026-12-22-pr4-deadlock-fix.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

## Phase 4 模块职责补充（2026-12-22）

|模块|Phase 4职责/共享|
|---|---|
|`order`（A）|`OrderStatePolicy`唯一转换/汇总；`Orders.finish`条件更新+审计、`recordItemResult`供D回执逐笔；`TradeOrderLogVO`/QueryMapper日志分页；列表itemCount/明细failureReason只读查询；仍不调用其他模块Mapper/不写交割逻辑|
|`settlement.Decisions`（共享编排）|A决策入口：保留账户→订单锁/RC，输入规范化、回执完整性校验、逐笔交割/明细/持仓原子写入/汇总；D最新SettlementReceipts保持独立渠道，尚未真实合入，模拟合并/共享方法证据见Phase4日志|
|`system`/安全/前端|TradeController Decision参数由服务trim校验；GET logs两角色只读；共用`TradeOrderDecision.vue`仅交易员PENDING可操作，ApiError/详情请求序号/历史独立错误；B/C页面/算法/D差错未改|

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00

## Phase 5 模块边界更新（2026-12-23）

- 上文Phase4“Decisions直接写交割/持仓、D尚未合入本地”的状态由本节更新：本地feature/trade-order已并入D 5ff13e2，`settlement.Decisions` 唯一HTTP编排并委托D `SettlementReceipts.ingest`；A不再直接写交割/持仓，D负责入账/幂等/冲突/持仓划转/交割查询/替代重发；Orders继续状态策略/终态审计/共享recordItemResult。详细文件/测试见Phase5日志。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00
