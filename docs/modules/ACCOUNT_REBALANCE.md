# 账户调仓

成员 C · `feature/account-rebalance` · [开发日志](../development/logs/account-rebalance/)

## 需求与流程

投顾指定单户对比持仓、现金及目标权重，不要求持仓集合与标准组合一致。

锁定选定账户 → 加载配置和持仓 → 计算转换明细 → 空持仓用现金建仓，其他情况按单户调仓。无差额时不制单。

## 代码与接口

前端 `/account-rebalance` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

account_rebalance 现有 AccountQueries（只读查询门面）和 AccountRebalances（单户制单入口）；实际单户计划与转换计算继续复用 portfolio_rebalance/Plans、Allocation 和 portfolio/Portfolios，修改前与 B 协调。基金、账户、持仓基础数据分别由 fund/Funds、account/Accounts、position/Positions 的服务提供。

POST /api/plans，scope=ACCOUNT，subject 为账户编号，requestId 为 UUID。通过 Orders.create 制单。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-06 已覆盖 102 独立调仓、103 建仓及驳回。个别账户限制待确认（I01）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00

### Phase 2 基础数据与查询骨架

新增 `Fund`/`Funds.list()`、`Account`、`Position`，并扩展 `Accounts.list()/find(int)`、`Positions.list(int account)`；`AccountQueries` 提供 `accounts()`、`account(id)`、`holdings(account)`、`snapshot(account)` 只读查询；`AccountRebalances.create(account, requestId, actor)` 校验账户后委托 `Plans.create("ACCOUNT", ...)`，`TradeController` 的 ACCOUNT 范围改走该入口，接口契约与 PORTFOLIO 范围不变。新增 `AccountRebalanceTest` 2 项，依赖 `TEST_DB_URL` 隔离库。详见 [Phase 2 日志](../development/logs/account-rebalance/2026-12-21-phase2.md)。

状态 REVIEW：代码已完成，后端编译及非数据库测试通过，新增隔离库用例与页面验证待复测。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00
