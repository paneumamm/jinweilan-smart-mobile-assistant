# 项目进度 · 2026-12-18

Phase 1 教学版已完成开发验证，需求规则待小组评审。当前本机 MySQL 常驻，应用通过 scripts 目录启动。首次演示见根目录 README。测试证据见 [验收记录](../testing/TEST_REPORT.md)。

|模块|状态|当前成果|剩余主要工作|最后更新|
|---|---|---|---|---|
|架构与身份|DONE|V2、双角色授权、JWT、隔离库|超出教学规模前评估会话管理|2026-12-18|
|组合调仓|DONE|匹配、预览及批量制单|核实阈值|2026-12-18|
|账户调仓|DONE|现金建仓与独立调整|核实限制|2026-12-18|
|交易单|DONE|分类、决策与操作历史|评审驳回粒度|2026-12-18|
|交割单|DONE|逐笔交割和成功入账|评审冲正|2026-12-18|
|差错处理|DONE|同类重发及结果追踪|评审多次重试|2026-12-18|
|规则评审|REVIEW|I01–I05 暂行方案|教师及组内确认|2026-12-18|

状态为 TODO、IN_PROGRESS、BLOCKED、REVIEW、DONE。当前只模拟金额转换，不支持真实交易。保留 Flyway 兼容提醒 I06。建议下一步先用 101 至 104 的用例核对课程要求。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:46:17 +08:00

## 协作基线

沿用 Phase 1 教学版。A 负责交易单及集成，B 负责组合调仓，C 负责账户调仓，D 负责交割和差错。按[四条功能分支](COLLABORATION.md)维护，develop 联调，main 保留稳定版本。当前仅建立本地基线，远程共享尚未配置。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

## 管理端更新

完成双角色登录、组合环图、账户明细、交易与交割表格、差错重发入口、制单范围确认。保留成员 B 的四类筛选。见 [界面调整记录](logs/infrastructure/2026-12-21-console.md)。

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00

## 2026-12-21 账户调仓 Phase 2

成员 C 完成基础数据与查询服务（Funds、Accounts、Positions）、AccountQueries 只读门面及 AccountRebalances 单户制单骨架；`scope=ACCOUNT` 经 TradeController 进入骨架后继续复用 Plans/Allocation。后端编译与非数据库测试通过，前端类型检查与构建通过。新增隔离库用例因本机未配置 TEST_DB_URL 跳过，待复测；账户调仓状态 REVIEW。见 [Phase 2 日志](logs/account-rebalance/2026-12-21-phase2.md)。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00

## 2026-12-22 账户调仓并发回归

成员 C 完成同账户并发制单修复：`AccountRebalances.create` 先锁账户再建立读快照；`AccountRebalanceTest` 移除基金总数 6 的硬编码；新增 `AccountRebalanceConcurrencyTest` 4 项。隔离 MySQL 8.4.10 空库复测后端全量 15 项全部通过，并发用例单独连续 3 次通过；P2-C-01 由 REVIEW 更新为 DONE。P3 集成阻塞：`origin/develop` 尚未合入成员 A 的 `FundQueryService`，待合并后再接入并清理重复查询。见 [修复日志](logs/account-rebalance/2026-12-22-concurrency-fix.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00
