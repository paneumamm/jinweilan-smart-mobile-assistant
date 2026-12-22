# account-rebalance · 接入公共基金查询服务（P3 集成）

## 任务

按 2026-12-22 账户调仓 P3 要求：成员 A 的 `FundQueryService` 已随 `develop` 合入（`2c7062c`，PR #2），先同步最新 `develop` 到 `feature/account-rebalance`，再让账户调仓接入公共基金查询并清理重复查询；不改 A 的交易单逻辑、接口契约、数据库迁移与前端。本次同步由 Pan 合并为 `c8b83a3`（已包含在本次拉取中），账户侧集成由 C 完成。

## 实际改动

- 同步基线：`feature/account-rebalance` 已拉取到 `c8b83a3`，其父提交包含 `develop` 的 `2c7062c`（`FundQueryService`、`FundVO`、基金目录 9 只等）。C 未直接合并 `feature/trade-order`。
- 持仓查询接入：`modules/position/Positions.list(int account)` 现只从 `holding` 表读取 `fund_code`、`amount`（`amount > 0`，按基金编码排序），通过 `FundQueryService.listByCodes(...)` 批量取得 `FundVO`，再组装 `Position(fundCode, fundName, category, amount)`；基金元数据缺失时显式抛出冲突 `基金数据缺失: <编码>`。不再直接 `JOIN fund` 表，不跨模块访问 Mapper。
- 测试适配：`AccountRebalanceTest` 改用 `FundQueryService.listByCodes(List.of("F01","F02","F05"))`，只校验这三只基金的名称与分类（教学成长/权益、教学稳健/固收、教学均衡/混合）及 `AccountQueries` 的持仓展示，不依赖基金总数 6/9；无关基金可容忍，必需基金缺失会被发现（新目录 9 只基金下用例通过）。
- 清理重复查询：删除 `modules/fund/Funds.java` 与 `modules/fund/Fund.java`（此前仅用于账户测试与持仓查询）；`grep` 确认账户调仓无其他引用。账户侧不再保留第二套基金查询。
- 保留上一轮并发修复：`AccountRebalances.create` 仍先 `accounts.lock("ACCOUNT", account)` 再 `find`，随后委托 `Plans.create`。
- 文档：更新本日志、模块文档、任务清单、项目进度、测试报告和问题记录，均保留历史并追加 `hc` 签名。未改 REST 契约、Flyway 迁移和前端。

## 验证

- 隔离库：在当前机器临时目录启动独立 MySQL 8.4.10，库 `jinweilan_test`、专用户 `jinweilan_test`，连接 `jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC`；Flyway 已为 V6。
- 编译：`mvn --batch-mode -Dmaven.repo.local=E:\学习\软件实训\.m2-repo test-compile` 成功（70 个主源文件、15 个测试源文件）。
- 后端全量：`mvn --batch-mode -Dmaven.repo.local=E:\学习\软件实训\.m2-repo -DargLine=-Djdk.attach.allowAttachSelf=true verify` 成功（BUILD SUCCESS），**51 项通过：0 失败、0 错误、0 跳过**（含 `AccountRebalanceTest` 2 项、`AccountRebalanceConcurrencyTest` 4 项及 A 的 45 项）。`-DargLine=-Djdk.attach.allowAttachSelf=true` 仅用于绕开当前沙箱下 Mockito 自附加限制，未修改项目配置。
- 并发结果：`AccountRebalanceConcurrencyTest` 4 项在本次全量中通过（同账户不同 `requestId` 并发仅保留一张待处理单、同 `requestId` 返回同一订单、不同账户不阻塞、缺失账户与已有待处理单冲突不改变持仓且无残留计划）；P3 未改动锁逻辑，上一轮单独连续 3 次执行记录保留在并发日志。
- 清理结果：全量测试后 `trade_order`、`trade_item`、`rebalance_plan`、`rebalance_plan_account`、`holding`、`wealth_account`、`fund` 计数均为 0，**本机隔离库待处理交易单最终为 0**。
- 未验证：本次未重新执行前端构建、浏览器页面回归和跨成员联合验收（P3 未改前端与接口，A 的 51 项组合验证中前端构建此前已由 Pan 记录）；并发结论限于隔离库正确性，非容量压测。

## 问题与下一步

- 本分支需提交并推送，经 PR 交 `develop` 审查；不直接推送 `develop`/`main`，未经授权不合并 PR。
- I17 账户侧接入已完成并复测，待 A/负责人确认合入。
- `feature/trade-order` 等分支与本分支的三方联调仍由负责人按集成流程组织。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00
