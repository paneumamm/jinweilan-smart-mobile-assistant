# account-rebalance · 并发制单修复与隔离库回归

## 任务

按 2026-12-22 账户调仓任务单处理三项：修复相同账户的并发制单问题；移除测试对基金数量的硬编码；等待成员 A 的 `FundQueryService` 合入 `develop` 后集成并清理重复查询。本次不改接口契约、数据库迁移和前端。

## 实际改动

- 并发修复：`AccountRebalances.create` 在 `accounts.find(account)` 之前先执行 `accounts.lock("ACCOUNT", account)`。这样事务在等待目标账户行锁之后才建立普通读快照，`Plans.create` 中的幂等查询与 `Orders.create` 的待处理单检查能看到对方已提交的结果。原实现先做普通查询，在 MySQL 可重复读下等待锁后仍可能沿用旧快照，导致同账户并发产生两张待处理单或唯一键报错。`AccountRebalances` 仍委托 `Plans.create("ACCOUNT", ...)`，转换计算不变。
- 测试解耦：`AccountRebalanceTest` 不再断言基金总数恰好为 6，改为按 F01、F02、F05 编码检查基金存在及名称、分类（教学成长/权益、教学稳健/固收、教学均衡/混合），后续基础数据增补不会破坏账户测试。
- 并发回归：新增 `AccountRebalanceConcurrencyTest` 4 项与 `backend/src/test/resources/cleanup-test.sql`，覆盖同账户不同 `requestId` 并发仅保留一张待处理单、同 `requestId` 并发返回同一订单、不同账户不被账户锁阻塞、缺失账户与已有待处理单冲突不改变持仓且无残留计划。测试使用独立连接的事务与真实行锁，沿用 `TEST_DB_URL` 隔离库开关，测试后清理数据。
- 文档：更新本日志、模块文档、任务清单、项目进度和测试报告。

## 验证

- 隔离库：在当前机器临时目录安装 MySQL 8.4.10，空库启动 Flyway 迁移至 V2；使用隔离库 `jinweilan_test` 与专用测试用户，连接参数 `sslMode=REQUIRED&connectionTimeZone=UTC`。
- 后端全量：`mvn --batch-mode -Dmaven.repo.local=E:\学习\软件实训\.m2-repo -DargLine=-Djdk.attach.allowAttachSelf=true verify` 成功（BUILD SUCCESS），15 项全部通过：0 失败、0 错误、0 跳过。包含 `AllocationTest` 2 项、`HealthTest` 5 项、`WorkflowTest` 2 项、`AccountRebalanceTest` 2 项、`AccountRebalanceConcurrencyTest` 4 项。`-DargLine=-Djdk.attach.allowAttachSelf=true` 仅用于绕开当前沙箱下 Mockito 自附加限制，未修改项目配置。
- 并发用例单独连续执行 3 次，每次 4 项全部通过（分别耗时约 6.3 秒、6.7 秒、6.5 秒）。
- 清理结果：全量测试后 `trade_order`、`rebalance_plan`、`holding`、`wealth_account`、`fund` 计数均为 0。
- P3 集成未执行：提交前通过 GitHub API 确认 `origin/develop` 仍为 `352cd1f`，`modules/fund` 下只有 `package-info.java`，成员 A 的 `FundQueryService` 尚未合入；按任务要求不直接合并 `feature/trade-order`，待 A 合入 `develop` 后再集成。

## 问题与下一步

- `Funds` 与 `Fund` 目前仍保留，供账户测试和账户查询使用；待 `FundQueryService` 进入 `develop` 后按任务单接入并清理重复查询。
- 未改 REST 契约、Flyway 迁移、前端页面；并发问题在真实隔离 MySQL 上已复测，本阶段结论仅覆盖本次修复与测试适配。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00
