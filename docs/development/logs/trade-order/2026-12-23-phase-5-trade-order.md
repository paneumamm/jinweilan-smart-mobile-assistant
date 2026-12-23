# trade-order · Phase 5 交割单与差错处理集成

> 分支：`feature/trade-order`　|　本地基线：`7dc909b`（Phase 4 已推送）　|　集成来源：`origin/feature/settlement-correction@5ff13e2`（D，含926d7d6回执/差额查询/重发历史）　|　日期：2026-12-23　|　状态：**本地开发、联调、自测完成，待审查**
>
> 依据用户提供的 `C:\Users\sr200\Desktop\Member_A_trade-order.md` 中 Phase 5“交割单与差错处理”：A 负责与 D 联调结果更新及重新交易，与 C 确认持仓记账唯一责任。本次未自动提交、推送、合并至 develop 或创建 PR；未推进 Phase 6/7。`develop`/远程均未改动。

## 一、起点、集成方式与责任边界

- 开工 `fetch` 后本地/远程 `feature/trade-order=7dc909b`、`origin/develop=0b78372`、D 分支 `origin/feature/settlement-correction=5ff13e2`，工作区干净；本机仅余旧 Phase4 WIP 备份 stash，不参与本次集成。
- 在本机 `feature/trade-order` 上执行真实三方合并 `origin/feature/settlement-correction`（未提交）：带入 D 的 `SettlementReceipts/SettlementRepository/SettlementItem/SettlementQueries/Controller/View`、交割/差错查询服务、差错仓库/替代基金/状态、`Settlement.vue`/`Correction.vue`/对应 API/路由、D 的历史测试与文档。冲突仅在本地解决，未改 D 远程分支、未改 B/C、未改已执行迁移。
- **责任归属**：订单模块 A 仍拥有主单/明细状态转换、请求校验、锁顺序和 HTTP 决策入口；D 的 `SettlementReceipts` 是回执入账/幂等/冲突/交割与重发历史唯一实现；持仓划转继续由 D 的 `Positions.transfer` 在交割事务内调用，账户现金扣减由 C 的 `Accounts.debit` 完成，报告/查询只读 `holding`，A 不另写持仓或交割、不重复设计 C 的记账算法。唯一“执行入账”写入路径为 `Decisions→SettlementReceipts.ingest→SettlementRepository/Positions`。

## 二、代码/契约变化

### 2.1 HTTP 决策收口到 D 回执服务（消除 A/D 双实现）

- [Decisions.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/settlement/Decisions.java) 重写为**唯一编排**：
  1. 保留 Phase4 参数校验（scenario/rejection 二选一、rejection trim后1–200）、PR #4 最外层 `READ_COMMITTED`、无锁 `orders.findAccountId` → `accounts.lock` → `orders.lock` PENDING 锁定读复核。
  2. 驳回仍由 A `Orders.finish` 终态规则/审计，不调用网关/交割；执行前 A 从数据库读取原始明细数调 `OrderStatePolicy.requireScenarioForItems`（单明细PARTIAL网关前拒绝），并 `FundTradeValidator.requireTradable` 复核当前基金状态。
  3. 网关提交/查询后**不再自行插 settlement、更新 item_status 或 Positions.transfer**，统一调用 D `SettlementReceipts.ingest(orderId,results,actor)`；同一 Spring 事务加入，异常整体回滚，返回 D 汇总的 SUCCESS/FAIL/PARTIAL。订单状态目标仍由 `Orders.finish→OrderStatePolicy.requireTransition` 校验并写审计。
  4. 两模块不再保有重复回执规则。D 的 `SettlementReceipts.query/ingest` 接口可直接调用并具备终态相同回执幂等重放、相同执行号同内容合并/异内容冲突、重复明细/缺项整批回滚；HTTP 重复决策仍由 A 在网关前返回409，不重复入账。
- [SettlementReceipts.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/settlement/SettlementReceipts.java) 的直接入口 `ingest` 也统一 PR #4 锁序：`orders.findAccountId(orderId)` 无锁定位 → `accounts.lock("ACCOUNT",located)` → `orders.lockForResult(orderId)` 锁定读并核对归属，随后才查已有交割/执行写入。移除了原先“先锁订单、后锁账户”的反向顺序，避免直接回执重放与同账户制单竞争再次形成环路等待。
- [Orders.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/order/Orders.java) 保留 Phase4/PR #4 超集：`findAccountId`、`lockForResult`、`recordItemResult`、`lock`、`finish`；`recordItemResult` 仅允许本单 PENDING 明细置终态，主单由 D ingest 汇总后 `finish`；订单终态日志仍仅由 `finish` 写入，D 交割写入不会重复 CREATE/终态审计。
- [SecurityConfig.java](../../../../backend/src/main/java/com/jinweilan/trade/security/SecurityConfig.java) 取双方并集：保留 `/api/orders`、详情、`/{id}/logs` 两角色只读与 portfolio/plans 路由；加入 D `/api/settlements`、`/api/settlements/**`、`/api/corrections`、`/api/corrections/**` GET 两角色只读；POST corrections/plans 仍 advisor、POST decision 仍 trader。
- 没有新增数据库迁移，沿用 V1–V7；沿用 settlement/ trade_item/ correction_record 表，D 的 `CorrectionController` 已提供失败筛选/替代基金/重发历史 REST，前端直接复用。A 的 Phase4 `logs`、参考净值/估算份额、`failureReason` 字段仍保留。

### 2.2 合并中兼容调整（仅集成分支/测试，不改业务断言强度）

- D `Orders` 新方法重复合并时取 A Phase4 超集（已含 D 需要的 `recordItemResult` 等），无删减。
- D `SettlementReceiptsTest` 纯 Mockito 替身：新增 `orders.findAccountId(101)→104` 桩；拒绝已驳回单的断言改为“账户锁已取得、未查明细、未插交割/finish/transfer”，验证新账户优先锁顺序且拒绝无业务写入。
- A `Phase4ReceiptInjectionTest` 错误文案对齐 D 统一回执语义：重复明细“同一交割明细…”，重复执行号“同一执行编号…”，失败金额“失败回执执行金额应为零”，失败无原因“失败回执需提供原因”；仍逐类验证409+全量回滚。
- D 旧 `Phase3RebalanceContractTest` 对不存在账户9999的ACCOUNT计划断言同步最新 C 契约：仍409但消息“财富账户不存在”，不再要求过时的“没有匹配且需要调整的账户”；未跳过/删除用例。
- 合并共享文档用双方并集保留 D 历史签名及 A Phase4 历史；本次在下文追加 Pan 实际时间。D 的 SETTLEMENT/CORRECTION/独立日志/个人报告等保持原样。

### 2.3 HTTP/页面契约

- 决策路径/成功状态字符串、错误边界保持 Phase4。回执直接服务若遇同执行号同内容幂等返回原汇总；同执行号内容冲突、已有交割明细重复等409且回滚，具体消息以 D `SettlementReceipts` 为准；单明细PARTIAL/暂停基金/终态重复仍网关前 A 拒绝。
- `GET /api/settlements?account&outcome&kind&fund&category&page&size` 与 `/{id}`、`GET /api/corrections/failed?account&category&state=ALL|UNRETRIED|RETRIED`、`GET /api/corrections/{settlementId}/alternatives`、`POST /api/corrections {settlement,target}`、`GET /api/corrections?account&status` 与 `/{settlementId}` 为 D 已合并契约；A 只整合权限/路由，未改字段。原 `/api/workspace`、交易单列表/详情/历史保留。

## 三、实际验证

### 3.1 隔离后端全量（最终本地集成代码）

`backend> mvnw.cmd verify`（JDK21、隔离 MySQL `jinweilan_test` V7、DPAPI test.xml，无开发库写入）：**Tests run:122, Failures:0, Errors:0, Skipped:0，BUILD SUCCESS**。

- D：SettlementReceiptsTest8（幂等/冲突/缺项/终态/查询委托）、Phase4ReceiptContractTest6（真实库幂等重放/终态/驳回无序/部分成功失败腿/再次失败重发闭环）、ModuleQueryTest9、PaginationOffsetTest2、Phase3RebalanceContractTest8、QueryEndpointsTest1。
- A：Phase4Api2、Decision7、ReceiptInjection4、Concurrency3；Phase4原88项中的其余 A/B/C/D/PR4 全部回归，含 TradeOrderDeadlockRegression10、TradeOrderDecisionConcurrency3、AccountRebalanceConcurrency4、Workflow4等。
- 证明：A HTTP 决策已走 D SettlementReceipts（Phase4Decision/Concurrency/T10 真实库均通过），PR4 两方向制单/执行10次仍无死锁；D 直接回执幂等/重复回滚/锁序单测通过；旧差错新单再次失败/多级重发 D 真实库测试通过。

### 3.2 前端最终集成构建

`frontend> npm.cmd ci --no-audit --no-fund` 退出0；`npm.cmd run build` 退出0，vue-tsc通过，**1698 modules transformed**，生成 D `Settlement/Correction/settlement` 资源及 A `TradeOrderDecision/List/Detail`。

### 3.3 真实 HTTP 端到端（隔离 `jinweilan_phase5_accept`，最终 jar+Vite）

全新库 Flyway V1–V7；本机教学账号 advisor/trader 真实登录；所有请求真实 HTTP，未直写业务表。证据 `.local/phase5-evidence/http-e2e-result.json`（脱敏，无令牌）。

|步骤|请求/返回|数据库/资金核对|
|---|---|---|
|建仓+全失败|投顾 POST `/api/plans {"scope":"ACCOUNT","subject":103,"requestId":新UUID}` →200 `[1]`；交易员 POST `/api/orders/1/decision {"scenario":"FAIL"}` →200 data `FAIL`|订单#1 `TO-20261223-4D6EC047F472` OPEN/OPEN FAIL 10000；三明细失败，D 写3笔 FAIL executed0 reason“模拟目标基金暂停申购”，assets不变|
|失败筛选/替代|GET `/api/settlements?account=103&outcome=FAIL&page=1&size=20` →200 total3，目标F05/F02/F01，F05 settlementId=3、无重发；GET `/api/corrections/3/alternatives` → `[F06/混合]`|原三笔仍FAIL；替代同类、非原来源/目标|
|权限/重发|匿名 POST corrections→401；trader→403；advisor POST `/api/corrections {"settlement":3,"target":"F06"}` →200 data `2`；重复同请求→409/40900“请检查是否已重发…”|新单#2 `TO-20261223-85F9D515BB4F` CORRECTION/CORRECTION sourceId3 PENDING 2000；correction_record(sid3,new2,advisor)；原失败3笔不变；无资产变化|
|失败/重发筛选|GET `/api/corrections/failed?account=103&state=UNRETRIED` → total2；state=RETRIED → total1且 settlementId3；GET `/api/orders?accountId=103&status=PENDING` → total1即新单#2|原单一笔F05已重发、F01/F02仍未重发；新单待交易员复核，无自动执行|
|新单再次下单成功|POST `/api/orders/2/decision {"scenario":"SUCCESS"}` →200 data `SUCCESS`|新单#2状态SUCCESS，D新增 settlement id4/execution SIM-4/orderId2/F06/SUCCESS/executed2000；三笔原FAIL保持3；历史GET `/api/corrections?account=103` total1：sid3 original FAIL→target F06/newOrder2/status SUCCESS/advisor advisor；资金：103现金10000→8000，新增F06持仓2000，其他账户/基金持仓不变|
|详情/总账|GET `/api/settlements/4` → settlementId4、execution SIM-4、orderId2、target F06、SUCCESS、executed2000、reason null；交易单日志：#1 advisor CREATE、trader FAIL；#2 advisor CREATE、trader SUCCESS|最终计划1、订单2（1FAIL OPEN、2SUCCESS CORRECTION）、交割4（3FAIL+1SUCCESS）、correction_record1、operation_log4；无重复入账/重复重发/新单自动执行。`backend-accept.log` 无 Deadlock/CannotAcquireLock/ERROR/Exception|

### 3.4 真实浏览器页面验证（Chrome159，投顾 advisor）

同一最终隔离环境、真实登录 tg 后侧栏导航（SPA保持登录）至 `/settlement`、`/correction`：

- 交割单管理：页面Title/筛选/分页正常，Table Total4四行：新差错单#2→教学配置成功成交2000/无重发；原单#1三腿教学均衡/稳健/成长均失败成交0，其中教学均衡行重发列显示`#2 · 成功`，其余`—`；真实截图 `.local/phase5-settlement-list.png`。
- 差错处理：默认“待处理失败交割”显示2行未重发——教学稳健/固收3500（失败原因模拟目标基金暂停申购）、教学成长/权益4500同因，均有投顾“差错处理”入口；已重发的教学均衡不再出现。截图 `.local/phase5-correction-failed.png`。
- 点击“重发历史”：显示1行：原交割3、账户103教学模拟C、教学均衡→教学配置、混合、原交易单#1→重发单#2、处理人advisor、重发时间、状态成功、详情。截图 `.local/phase5-correction-history.png`。浏览器无未处理JS异常/HTTP5xx；页面文档/实际展示保存在 `.local/phase5-evidence/browser-pages-result.json`。
- 验收后停止Chrome/Vite/后端、DROP `jinweilan_phase5_accept`；开发库保持V6、交易单0；隔离测试库V7业务/用户0；`.local/phase5-evidence/` 保留 http-e2e-result、browser-pages-result、maven-verify、frontend-build、backend-accept 等本机脱敏证据。

## 四、交付、剩余风险与待协调

1. **功能完成范围**：Phase5 的失败结果接收/查询、同类替代基金、重发交易单、重复重发409、再次下单成功、原失败历史保留、成功项只入账一次、A/D 单一回执入账职责已在统一代码和真实环境验证。D 的“再次失败后继续替换”由真实库 `Phase4ReceiptContractTest.repeatedFailureKeepsHistoryAndCanBeCorrectedAgain` 回归通过；本轮 HTTP 演示为首次失败F05→F06成功。
2. **未确认业务规则不虚构**：D 原有 I02（同类基金分类、全局重试上限、再次失败是否人工停止）仍待负责人/业务确认，当前实现允许每次失败记录只重发一次、再次失败产生新记录可继续按既有规则处理，不宣称已确认无限或有限上限；I03 异步回执/冲正、真实外部网关、费用、实际成交份额仍不在本阶段。并发仅现有自动测试/真实两方向竞争，未做长时间高负载压测。
3. **锁/事务**：HTTP `Decisions` 与 D 直接 `SettlementReceipts.ingest` 均为账户→订单顺序，最外层RC（A）或D自身事务加入；全量 PR4/Phase4并发通过。未来新增外层RR调用仍需先锁后读。A/C/D 唯一记账职责：D 回执触发 Positions.transfer（C Accounts.debit 扣现金），A 只决定与审计，无第二写入者。
4. **Git/交付状态**：本地 `feature/trade-order` HEAD仍`7dc909b`（已推送Phase4），本次 D 集成为本地未提交改动；合并用本地真实三方合并解决，未推送、未提交、未合入 develop/main、未创建 PR、未自动推进 Phase6/7。远程 `origin/feature/trade-order` 仍`7dc909b`，D 远程未改。`git diff --check`通过。合并后变更清单（相对7dc909b）：A核心集成修改 `settlement/Decisions.java`、`settlement/SettlementReceipts.java`、`security/SecurityConfig.java`；A/D测试契约更新 `SettlementReceiptsTest.java`、`Phase4ReceiptInjectionTest.java`、`Phase3RebalanceContractTest.java`；并入 D 的结算/差错/公共分页服务、控制器、仓库、视图、前端页面/API/路由、真实库测试及文档；新增本 Phase5 日志与本文档增量。所有新追加 Markdown 带 Pan 实际本地时间签名，D/B/C 历史签名保留。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00
