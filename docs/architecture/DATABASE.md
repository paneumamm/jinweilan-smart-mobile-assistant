# 数据设计

MySQL 8.x / InnoDB / utf8mb4。V1 仅落地 sys_user、sys_role、sys_user_role，多对多关联用联合主键和外键。用户名及角色编码唯一，用户仅存密码哈希。V2 已实现下列概念关系。计划范围用 scope 和 subject_id 表达多态引用，操作人存用户名快照。

```mermaid
erDiagram
 User ||--o{ UserRole : has
 Role ||--o{ UserRole : grants
 User ||--o{ OperationLog : acts
 Portfolio ||--o{ PortfolioComponent : targets
 Fund ||--o{ PortfolioComponent : included
 Account ||--o{ Position : owns
 Fund ||--o{ Position : held
 Portfolio ||--o{ RebalancePlan : benchmark
 Account o|--o{ RebalancePlan : specific
 RebalancePlan o|--o{ TradeOrder : generates
 Account ||--o{ TradeOrder : trades
 TradeOrder ||--|{ TradeOrderItem : instructs
 Fund ||--o{ TradeOrderItem : subject
 TradeOrderItem ||--o{ Settlement : executes
 Settlement ||--o{ CorrectionRecord : failed
 Fund ||--o{ CorrectionRecord : substitute
 CorrectionRecord o|--o{ TradeOrder : retries
```

## V2 实现

|表|关键列与约束|
|---|---|
|fund、portfolio、portfolio_component|基金 code，分类 category，组合及基金联合主键，weight DECIMAL(12,10)|
|wealth_account、holding|账户关联标准组合，cash 及正持仓 amount 按元计，持仓以账户和基金为联合主键|
|rebalance_plan|UUID 主键即幂等键，scope 区分组合与单户，subject_id 为对应编号，advisor 留痕|
|trade_order、trade_item|每计划每户唯一；差错单无计划。明细含来源、目标和金额，空来源为现金|
|settlement|execution_id、item_id 分别唯一，记录 outcome、executed 和 reason|
|correction_record|settlement_id 主键，new_order_id 唯一，关联重发投顾|
|operation_log|订单、操作人、动作及时间|

表列 snake_case，交易主键 BIGINT，账户和组合 INT，时间 TIMESTAMP(6)。金额 DECIMAL(20,2)，Java BigDecimal。教学接口使用 JSON 数字，前端只格式化。大额和超出 JS 安全范围的 ID 上线前需改为字符串。当前无净值及份额模型。持仓允许余额为零，快照忽略零余额。方案按制单时数据生成，保留指令明细，历史权重与持仓的独立版本尚未实现。

只在 backend/src/main/resources/db/migration 新增 V数字__描述.sql。先备份，验证空库与升级，已应用迁移不可改，禁用 clean。V2 不带种子，dev 下 DemoData 在账号及基金为空且提供两个演示密码时才加载 demo.sql。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 手动调仓快照

V3__manual_portfolio_plan.sql 新建 manual_portfolio_plan，以 plan_id 为主键引用 rebalance_plan，保存 preview_hash 和两份 JSON 配置 previous_weights、target_weights。确认事务中同步替换所选组合的 portfolio_component。

> 修改者签名：Codex（成员 B 辅助开发）　|　修改时间：2026-12-22 12:21:05 +08:00
