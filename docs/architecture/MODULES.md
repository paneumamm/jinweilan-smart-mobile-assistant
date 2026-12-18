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
