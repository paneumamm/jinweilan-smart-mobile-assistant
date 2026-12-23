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

### 2026-12-22 并发回归与测试适配

`AccountRebalances.create` 调整为先用 `accounts.lock("ACCOUNT", account)` 取得账户行锁，再执行 `accounts.find(account)`，避免可重复读快照在等待锁前建立而导致待处理单漏判；制单仍委托 `Plans.create`。`AccountRebalanceTest` 改为按 F01/F02/F05 编码校验基金名称与分类，不再依赖基金总数 6。新增 `AccountRebalanceConcurrencyTest` 4 项与 `cleanup-test.sql`，覆盖同账户不同请求并发、相同请求幂等、独立账户不阻塞、缺失账户与待处理冲突。隔离 MySQL 8.4.10 空库 V1–V2 下后端 verify 15 项全部通过（含新增并发用例），并发用例单独连续 3 次通过；P2-C-01 隔离库复测完成，状态更新 DONE。`origin/develop` 尚未合入 `FundQueryService`，P3 集成待 A 合并后按任务执行。详见 [日志](../development/logs/account-rebalance/2026-12-22-concurrency-fix.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00

### 2026-12-22 接入公共基金查询服务（P3）

`feature/account-rebalance` 已同步 `develop` `2c7062c`（合并提交 `c8b83a3`）。`Positions.list(int account)` 现只从持仓表读取编码与数量，通过 `FundQueryService.listByCodes` 获取基金名称与分类，基金元数据缺失时显式冲突；`AccountRebalanceTest` 改按 F01/F02/F05 编码校验存在与属性，不再依赖基金总数；删除账户侧旧 `Fund`/`Funds` 重复查询，未跨模块访问 Mapper，未改接口、迁移和前端。隔离 MySQL 8.4 下后端 verify 51 项全部通过（含 `AccountRebalanceTest` 2 项与 `AccountRebalanceConcurrencyTest` 4 项），测试后隔离库待处理交易单为 0；P3-C-01 状态 DONE，I17 账户侧接入完成待合入。详见 [P3 日志](../development/logs/account-rebalance/2026-12-22-fund-query-integration.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00
