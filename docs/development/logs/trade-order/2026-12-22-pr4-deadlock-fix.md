# trade-order · PR #4 制单与交易执行并发死锁修复

> 分支：`feature/trade-order`　|　审查版本：`b0c7567`　|　基线：`develop@87b7d67`　|　日期：2026-12-22　|　状态：已自测，待复审
>
> 依据 `command/A-PR4-制单与交易执行并发死锁修复.md`，仅修复这一阻塞问题。PR #4 仍 open、未合并；本修复停在本地工作区，未提交、未推送、未创建/合并 PR。未改 B/C/D 分支、未动前端、未新增迁移。

## 一、起点与范围

- 开工核对 HEAD=`b0c7567` 与 `origin/feature/trade-order` 一致，`origin/develop=87b7d67`，工作区干净；GitHub 核对 PR #4 `open`、`merged=false`、head=`b0c7567`。本地 `stash@{0}` 保存的 Phase 4 WIP 完全保留、未 pop/修改。D 的最新回执代码不在本审查版本中，本修复不合并/改写 D；共享衔接仅做下方向后兼容的小改动。
- 修改源码仅 [Orders.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/order/Orders.java) 与 [Decisions.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/settlement/Decisions.java)，都集中在订单定位/决策入口；网关、持仓、账户、基金校验、差错、回款/交割逻辑、映射 SQL、表结构均未改。

## 二、根因、修复与锁顺序

### 2.1 修复前实测路径

|路径|最外层实际隔离/事务|加锁顺序|结论|
|---|---|---|---|
|`POST /api/plans` ACCOUNT → `AccountRebalances.create` → `Plans.create` → `TradeOrderCommandService.createPlanOrders`|`AccountRebalances` 默认 `@Transactional`，实际最外层 MySQL RR；`Plans` 的 RC 注解加入既有事务，不覆盖外层|`accounts.lock("ACCOUNT")` 账户行 → 计划普通读/计算 → `createPlanOrders` 重入账户锁 → `lockPlan` → `lockPendingOrderIds` 尝试锁 PENDING 订单 → 409 回滚|制单先持有账户锁，再请求订单锁|
|`POST /api/orders/{id}/decision` → `Decisions.decide`（修复前）|`Decisions` 原默认事务，无外层调用者为 RR|`orders.lock(id)` 对 PENDING 订单 `FOR UPDATE` → `accounts.lock("ACCOUNT",account)` 再请账户锁|执行先持有订单锁，再请求账户锁|
|通用 `createOrder` / `createPlanOrders`（PORTFOLIO）/旧 `Orders.create`/`createCorrection`|新命令最外层 RC；被外层 RR 包裹时依靠锁定读|先账户行锁，后幂等/待处理/计划等订单相关锁定读；计划批次按账户 ID 升序|保留，不修改锁顺序|
|D `Corrections.resend`|默认事务|原有首条 `SELECT … FOR UPDATE` 关联 settlement/trade_item/trade_order，随后 `accounts.lock`，再委托 `Orders.createCorrection` 重入账户锁|本次不触碰差错路径；记录为 D 共享注意项，见第七节|

L 用独立连接持有账户 101 的 `SELECT id FROM wealth_account WHERE id=101 FOR UPDATE`。P（新 ACCOUNT 计划）先排在账户锁等待队列；T（执行原单）随后持有原订单行锁、等待同一账户锁。L 释放后 P 获账户锁，随后等待 T 的订单锁；T 等待 P 的账户锁，形成 MySQL 检测到的环路。原版真实 HTTP 为 P=409、T=500，服务日志 `CannotAcquireLockException`/`Deadlock found when trying to get lock`；交易员请求被回滚，原单/资产不变，但不是预期成功终态。

### 2.2 修复内容（精确位置）

- [Decisions.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/settlement/Decisions.java) 第 32–44、51–55 行：
  1. `decide` 最外层事务显式 `@Transactional(isolation = Isolation.READ_COMMITTED)`。`POST /api/orders/{id}/decision` 由非事务 Controller 直接调用本 Bean，因此这里就是实际最外层，RC 生效；不是靠内层注解覆盖外层 RR。
  2. 先 `orders.findAccountId(id)` 普通只读定位账户（不申请订单锁），不存在保持原业务冲突语义；随后 `accounts.lock("ACCOUNT",locatedAccount)`，再 `orders.lock(id)`（`WHERE status='PENDING' FOR UPDATE`）复核最新已提交 PENDING 并读回账户归属，校验等于定位账户。
  3. 只有上述复核通过才进入驳回/参数校验、按当前基金状态复核、`gateway.submitOrder`、回执处理、持仓和终态日志；没有吞异常、没有改 500→409、没有延长等待/删锁/自动重试网关。
  4. 定位普通读在 RC 下不会让事务在等待账户锁之后继续使用旧快照；订单状态/归属用锁定读读取最新已提交版本；取得账户锁后的基金查询与持仓更新为最新已提交数据。路径仍由同一事务保证交割、明细、资产、主单终态、日志原子提交/回滚。
- [Orders.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/order/Orders.java) 第 105–120 行：新增只读 `Integer findAccountId(long order)` 供执行路径定位账户；原 `lock(long)` SQL/返回账户/错误语义不变，仅补锁顺序契约注释。没有改 `finish`、`create`、`createCorrection` 或任何写入规则。
- 统一后的决策锁顺序为 **定位只读 → 财富账户行锁 → 交易单锁定读复核 → 基金复核 → 网关 → 交割/持仓/明细/主单/审计**。制单/计划仍为 **账户（按 ID 升序）→ 计划（如有）→ PENDING 订单锁定读 → 写单/范围/日志**，两条路径不再反向持锁。

### 2.3 外层传播核对

- ACCOUNT 计划的真实 HTTP 入口是 `AccountRebalances` 外层 RR；C 的既有修复在事务内先 `accounts.lock`，之后才 `accounts.find`/Plans 快照/普通读，所以第一个一致性读发生在取得账户锁之后。若 T 先排队并提交，P 后取得账户锁时建立的 RR 快照看到执行后的最新持仓，差额已收敛，不新增计划/订单；若 P 先取得账户锁，它先完成待处理检查并 409 回滚，T 随后执行。P 内部的 `createPlanOrders` 仍重入账户锁并用锁定读，外层 RR 不改变结论。
- PORTFOLIO 计划直接由 `Plans.create` 开启最外层 RC；通用 `createOrder`、`createPlanOrders` 自身最外层 RC，被外层事务包裹时幂等/待处理/计划均用锁定读；旧 Orders/差错重发仍先 `orderMapper.lockAccount` 再锁定读 PENDING。本次仅需要重新安排决策路径，未放宽任何锁。
- 复审注意：若未来新增“先用外层 RR 事务包住 `Decisions.decide`”的调用方，Spring 内层 RC 会被忽略；届时必须像 C 一样在首次普通读前先锁账户，或使用当前读，不能假设本注解可覆盖外层。目前唯一生产调用方为无事务的 `TradeController.decide`，直接 Service 并发测试同样由本方法开启最外层 RC。

## 三、新增回归测试

### 3.1 `TradeOrderDeadlockRegressionTest`（10 次重复真实库）

- `@SpringBootTest` 真实 MySQL `jinweilan_test`，每轮 `cleanup-test.sql + demo.sql` 重建独立数据，`@RepeatedTest(5)` 两方向各 5 次。真实事务/真实 `Plans`、`Decisions`、`TeachingGateway`；`@MockitoSpyBean Accounts` 只用于在线程到达 `accounts.lock` 时触发同步屏障，保证 P/T 都在外部连接 L 持锁时已进入等待，不使用睡眠猜测可绕过同步；L 是 `DataSource` 独立 JDBC 连接，finally 回滚/关闭，线程池在 finally shutdown。首单单号从实际 `plans.create` 返回的列表读取，不写死订单 ID。
- P 先（`planWaitsAccountFirst…`）：L 持锁 → P 到账户锁等待 → T 进入 → L 回滚释放。断言 P 业务 409“账户 101 有待处理交易单”，T 返回 `SUCCESS`；计划1、订单1、明细1、交割1、日志2（advisor CREATE / trader SUCCESS）、修正表0，持仓101 F01/F02/F05=4500/3500/2000，现金0，无新计划/新单。
- T 先（`decisionWaitsAccountFirst…`）：L 持锁 → T 到账户锁等待 → P 进入排队 → L 回滚释放。断言 T `SUCCESS`；P 取得锁后看到最新持仓，返回 409“没有匹配且需要调整的账户”，不再新增计划/订单；同一单笔成功交割、日志、持仓与上相同。
- **先证旧版失败**：临时恢复 `b0c7567` 的 Orders/Decisions 并保留新测试运行，结果 `Tests run: 10, Failures: 5`，失败全为 P-first 各次，实际 P=409“账户 101 有待处理交易单”、T=`CannotAcquireLockException … SELECT id FROM wealth_account … FOR UPDATE; Deadlock found…`；T-first 5 次原版已能成功。随后恢复修复，同一用例 **10 passed / 0 failed / 0 errors / 0 skipped**。证据保留在忽略目录 `.local/pr4-deadlock-evidence/original-regression-test.log`、`fixed-regression-test.log`。

### 3.2 `TradeOrderDecisionConcurrencyTest`（3 项）

- 计数包装真实 `TeachingGateway`（`@Primary`，不伪造回执），`runTogether` 两线程各自独立连接/事务：
  - 同单并发两次 SUCCESS：仅一次 `SUCCESS`，另一方业务冲突；网关 submit/query 各1，交割1、唯一 SUCCESS 终态日志、现金9000/持仓 F01=1000；之后再次请求仍冲突、无新增调用/交割。
  - 同单并发下单与驳回：恰一 String 终态、一409；若 SUCCESS 胜则 submit/query=1、交割1、资产已变更且无 rejection；若 REJECTED 胜则网关0次、交割0、资产不变、明细REJECTED、原因保存；终态日志仅 CREATE+胜者一条，无重复/交叉结果。
  - 不同账户 103 现金申购与102基金转换并发：两者均 `SUCCESS`，网关 submit/query=2，各一交割，103现金9000/F01=1000，102 F01=1000/F02=4000/F03=5000/现金0，各自日志 CREATE+SUCCESS。
- 首轮全量曾因新增测试对空格原因断言与当前分支原行为不一致失败1（该分支 Phase 4 trim 未合入）；测试改用合法已去空白原因后全量通过，未为测试修改生产业务/扩大修复范围。

## 四、真实 HTTP 前后对照

仅使用全新隔离验收库 `jinweilan_pr4_fix`（独立用户可清理、未连开发库写业务验收）。旧版/修复版均 `mvnw clean package -DskipTests` 后启动真实 jar（dev profile 教学账号），Node 原生 fetch 投顾/交易员真实登录令牌；独立 mysql 客户端子进程连接 `START TRANSACTION; SELECT … FOR UPDATE` 持账户锁，释放后等待两个真实 HTTP 返回。每轮清理业务表并重放 `demo.sql`，保留教学用户；初始计划/订单 ID 均取实际响应，不写死。

### 4.1 修复前（审查版本 b0c7567）

|字段|实测|
|---|---|
|请求|投顾 `POST /api/plans {"scope":"ACCOUNT","subject":101,"requestId":"<UUID A>"}` → 200，`data:[1]`（本次实际订单ID=1）；L 锁账户；投顾新 UUID B 请求先排队；约 600ms 后交易员 `POST /api/orders/1/decision {"scenario":"SUCCESS"}`；两条均在等待时释放 L|
|P 返回|HTTP 409，业务码 40900，“账户 101 有待处理交易单”，3285ms|
|T 返回|HTTP 500，业务码 50000，“服务异常”，2842ms；服务日志 `CannotAcquireLockException` / `Deadlock found when trying to get lock; try restarting transaction`，语句 `SELECT id FROM wealth_account WHERE id=? ORDER BY id FOR UPDATE`|
|DB|计划1、订单1（101 REBALANCE PENDING）、明细1 PENDING、交割0、日志仅 advisor CREATE、持仓101=2000/6000/2000、现金0|

### 4.2 修复后（本工作区）

同一脚本连续运行：P-first 5轮 + T-first 5轮，共10轮全部符合；无 HTTP 500；`.local/pr4-deadlock-evidence/server-after.log` 中 `Deadlock|CannotAcquireLock|LockTimeout|Lock wait timeout|ERROR|Exception` 命中 **0**。`http-before.json`/`http-after.json` 为脱敏证据（不含凭据/令牌）。

|方向|轮数/实际订单ID|P（投顾新计划）|T（交易员执行原单）|每轮 DB 核对|
|---|---|---|---|---|
|P 先取得账户锁|5轮，ID=2..6|全部 HTTP409/40900“账户 101 有待处理交易单”；1139–1158ms|全部 HTTP200/0/`SUCCESS`；596–627ms|计划1、订单1、状态SUCCESS、明细1 SUCCESS、交割1 SIM-<itemId>/SUCCESS/2500.00/无失败原因、日志2（advisor CREATE→trader SUCCESS）、持仓4500/3500/2000、现金0；无新计划/订单/重复交割|
|T 先取得锁|5轮，ID=7..11|全部 HTTP409/40900“没有匹配且需要调整的账户”；581–603ms|全部 HTTP200/0/`SUCCESS`；1137–1152ms|同上：只保留原计划/原单/1笔成功交割/2条正确日志，资产与单独执行一致，无新增调仓计划|

耗时包含脚本在释放 L 前刻意等待双方排队约550ms；结果不是靠延长超时或重试得到。修复后单独重试原单也不再出现死锁（同一成功终态规则见回归）。验收后已停止 8080 服务、DROP 隔离验收库；开发库仍 V6、交易单0；最终隔离测试库 V6、业务/用户清理为0。

## 五、全量验证

仓库根实际执行 `.\scripts\test-backend.ps1`（内部 `mvnw.cmd verify`，隔离 MySQL `jinweilan_test`、DPAPI test.xml，无开发库业务写入），最终退出码0：

**Tests run: 70, Failures: 0, Errors: 0, Skipped: 0；BUILD SUCCESS。**

|测试类|通过数|回归点|
|---|---:|---|
|AccountRebalanceConcurrencyTest|4|C 同账户并发/计划键/其他账户/失败重试；保持原断言|
|AccountRebalanceTest|2|单户调仓骨架/资金持仓不变|
|AllocationTest|2|调仓算法|
|FundQueryServiceTest|5|公共基金查询|
|FundTradeRestrictionIntegrationTest|5|执行前基金暂停/停用/恢复、驳回、差错失败保护|
|HealthTest|5|基础健康/登录等|
|Phase3PlanAtomicityTest|1|第二户持久化失败整批回滚/重试|
|Phase3PlanOrderIntegrationTest|4|计划范围/重放/建仓/并发前置/历史指纹|
|TradeOrderApiTest|4|权限/参数/幂等/驳回原因与备注/决定兼容|
|TradeOrderConcurrencyTest|4|同账户并发制单、同键重放/异内容、跨账户同键|
|**TradeOrderDeadlockRegressionTest**|**10**|新增：两方向各5次，原版 P-first 5次失败已证|
|**TradeOrderDecisionConcurrencyTest**|**3**|新增：执行/驳回竞争、网关次数、不同账户独立|
|TradeOrderHistoryIntegrationTest|3|参考净值/日期历史快照|
|TradeOrderQueryServiceTest|4|列表详情查询/分页|
|TradeOrderRollbackTest|1|单笔后续失败回滚重试|
|TradeOrderServiceTest|5|公共制单/幂等/精度|
|TradeOrderValidationTest|5|来源/参数校验|
|TradePlanScopeApiTest|1|计划范围与入口权限|
|WorkflowTest|2|端到端既有工作流、差错重发/驳回/执行|

前端无源码变化，本次未新增前端验收；PR #4 原版 npm ci/build 记录保留。未跑真实外部网关/异步/容量压测，本修复仅同步模拟并发。

## 六、提交/复审清单

- [x] 新增真实库回归在原版可捕获死锁（P-first 5/5失败，T-first原版通过）；修复后两方向各连续5次全部通过。
- [x] 真实 HTTP 原版复现 409/500 + MySQL Deadlock；修复后 P-first 409“有待处理” + T 200/SUCCESS，T-first P409“没有匹配且需要调整” + T 200/SUCCESS；各5轮日志无死锁/超时/500。
- [x] 双执行、执行/驳回单胜者，网关调用/交割/资产/日志无重复；不同账户独立完成。
- [x] 全量 Maven verify 70通过；既有同账户并发制单、重放、计划范围、两户回滚、基金暂停、驳回、差错重发测试全部回归通过。
- [x] 文档带 Pan 实际本地时间签名；未提交/推送/合并，PR #4 暂缓状态保持。

## 七、剩余风险、待协调与 Git

1. **等待时间换串行化**：修复消除了环路等待；若交易员执行持锁较久，同账户新制单会先等账户锁后按最新状态返回409，不同账户不受同一账户锁影响（已由独立完成测试覆盖）。未做高并发/长事务容量测试。
2. **外层事务约束**：当前 HTTP 决策最外层 RC 已核对；未来若增加外层 RR 包裹 `decide`，需在首次普通读前先锁账户/改用当前读，不能依赖内层 RC 覆盖。C 的 RR 制单路径已有先锁后读，不依赖内层 RC。
3. **D 共享衔接**：`Decisions` 签名、返回字符串、错误与提交/回滚语义未变；`Orders.lock` SQL未变，仅新增只读 `findAccountId`，旧 `Orders.create/createCorrection` 未改。D 最新交割回执逻辑及本地 Phase4 WIP 均保留未动；未来若由 D 的 `SettlementReceipts` 接管决策，必须同样保持账户→订单锁序和状态/基金最新读。既有 `Corrections.resend` 的首条联动 `FOR UPDATE` 在账户锁之前，本次限于复现问题未重排，建议 D/A 后续单独审查其与并发执行的锁序；本次全量差错重发回归通过。
4. **Git**：分支 `feature/trade-order`，HEAD 仍 `b0c7567`，与 `origin/feature/trade-order` 一致；未 commit/push/PR。工作区改动：修改 `Orders.java`、`Decisions.java`；新增 `TradeOrderDeadlockRegressionTest.java`、`TradeOrderDecisionConcurrencyTest.java`、本日志及文档增量。`stash@{0}` Phase4 WIP 保留未动。`git diff --check` 通过。无迁移/表结构/前端改动。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00
