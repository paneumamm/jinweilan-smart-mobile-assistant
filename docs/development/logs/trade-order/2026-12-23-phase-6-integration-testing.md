# trade-order · Phase 6 系统联调与全链路测试（A）

> 分支：`feature/trade-order`　|　Phase 5 已推送提交：`2a93b32`　|　`origin/develop`：`0b78372`　|　日期：2026-12-23　|　状态：**Phase 6 集成自动回归与本轮开发自测完成，待负责人/阶段审查**
>
> 依据用户提供的 `C:\Users\sr200\Desktop\Member_A_trade-order.md` 中 Phase 6：验证五模块完整闭环、权限、异常、事务及回归，修复缺陷；A 统筹合并审核/全链路测试。本记录只报告实际执行，不把外部真实网关、异步、容量压测或正式阶段验收标为通过。Phase6新增改动未提交/推送/合PR。

## 一、起点与五模块合并审核

- 用户授权“推送至github,并开始阶段6的开发”后，先将 Phase5 已验收的全部55项改动提交 `2a93b32 feat(trade-order): integrate Phase 5 settlement and correction workflows` 并推送 `origin/feature/trade-order`（7dc909b→2a93b32，工作区干净）；随后在本地开展 Phase6，不再推送直至另行授权。
- 当前分支集成范围审核：B 标准/手动组合调仓（`Plans→createPlanOrders`、`ManualPlans/Controller`、V7 manual 与 legacy V3 分离）；C 公共基金查询/账户调仓/持仓快照（`FundQueryService`、`AccountRebalances`、`Accounts.debit`、`Positions.transfer`）；A 通用制单/旧适配/状态策略/决策/历史/锁序；D `SettlementReceipts` 回执唯一入账/交割查询/失败筛选/替代/重发历史与页面。SecurityConfig 并集保留各路由和角色权限；无冲突标记/迁移改动。
- 职责复核：A HTTP `Decisions` 仅做参数/状态前置/当前基金/PR4锁序/网关，网关后交 D `SettlementReceipts.ingest` 唯一写交割/明细状态/持仓；D 回执内部才调用 C `Accounts.debit`（现金申购）及持仓划转，B/C 调仓器不直接写交易单；A 不另写持仓/交割。没有发现需要改生产代码的权限/记账分叉；本轮新增的是独立跨模块自动回归，测试夹具期望按实际自增 ID/实际表结构校正，未放宽业务断言。

## 二、新增 Phase6 自动回归

新增 [Phase6FullChainIntegrationTest](../../../../backend/src/test/java/com/jinweilan/trade/Phase6FullChainIntegrationTest.java)，`@SpringBootTest + MockMvc + 隔离真实MySQL`，每方法独立 `cleanup-test.sql/demo.sql` 且**不使用测试级回滚事务**，验证真实提交后的跨模块事实；`@EnabledIf` 仅允许隔离 `jinweilan_test`，无开发库写入。

### 2.1 `standardPortfolioPartialCorrectionSuccessKeepsEveryModuleConsistent`

真实HTTP请求所有接口（Principal JWT/统一ApiResponse），实际执行结果：

1. 投顾 `POST /api/plans {"scope":"PORTFOLIO","subject":1,"requestId":UUID}` →200两个实际订单ID（101/104）；同requestId重放返回同ID。初始计划1、订单2、明细3、交割0、CREATE日志2、PENDING。
2. 交易员对101 `{"rejection":"  风险不匹配，驳回  "}`→200 REJECTED，原因保存trim原文，明细REJECTED，只101有CREATE+REJECTED，无交割；104仍PENDING，101资产不变。
3. 交易员对104 `{"scenario":"PARTIAL"}`→200 PARTIAL，明细[SUCCESS,FAIL]；仅第一腿F02→F01 3500入账：104持仓F01=4500/F02=4500/F05=1000、现金0；101仍REJECTED原始持仓。104日志CREATE+PARTIAL。
4. 交易员/投顾 GET `/api/settlements?account=104...`：总2；outcome=FAIL总1，目标F05、executed0、原因“模拟目标基金暂停申购”、newOrderId null；`/api/corrections/failed?account=104&state=UNRETRIED`同样1。真实失败腿为原计划第二笔 F02→F05转换，不是现金申购。
5. GET `/api/corrections/{失败交割id}/alternatives`返回含F06/混合；投顾POST `/api/corrections {"settlement":失败交割,"target":"F06"}`→200实际新订单ID（断言大于原104 ID，不硬编码自增值）。新单PENDING/CORRECTION/sourceId=失败交割ID/total1000；新明细source=F02,target=F06,CONVERT,PENDING；原104仍PARTIAL，订单总数3/correction_record1；重复重发409/40900且无新增。
6. 交易员对新差错单 `{"scenario":"SUCCESS"}`→200 SUCCESS；最终104持仓F01=4500/F02=3500/F05=1000/F06=1000，现金0，总持仓10000不变；原104仍PARTIAL、两明细/两交割无变；总交割3（2SUCCESS=原第一腿3500+差错新腿1000，1FAIL=原F05失败腿）、correction_record1。原104日志仍CREATE/PARTIAL；新单CREATE/SUCCESS；无重复入账。
7. GET `/api/corrections?account=104`历史总1：原交割ID、原目标F05、替代F06、新订单实际ID、状态SUCCESS；再次对104或新差错单决策409/40900，不新增交割/订单/日志；总订单3、日志6、CREATE每新单恰一次。
8. C `/api/workspace`：accounts/104 snapshot持仓F06=1000、F01=4500、cash=0；基金目录9只与数据库一致。证明公共查询读到的是D唯一入账结果，无第二套余额/持仓结果。

### 2.2 `endpointAuthorizationMatrixRejectsDeniedWritesWithoutSideEffects`

- 匿名健康接口200；匿名 GET workspace/orders、orders/{id}、orders/{id}/logs、settlements/corrections/corrections/failed均401/40100。
- 投顾创建标准组合计划后，投顾POST decision→403/40300；匿名POST corrections→401/40100；交易员POST plans/orders/corrections/portfolio-plans preview/portfolio-plans均403/40300，均在业务前拒绝。
- 投顾与交易员对 workspace、orders列表/详情、订单logs、settlements、corrections、corrections/failed只读均200/code0。
- 全部被拒请求后计划1、范围2、订单2、明细3、交割0、correction_record0、operation_log2，两订单都PENDING；没有越权业务写入/终态日志。其余业务校验/并发权限在既有Phase4/5、D各查询测试中继续回归。

## 三、实际验证结果与本轮证据

|验证|结果|
|---|---|
|新增Phase6定向 `mvnw.cmd test -Dtest=Phase6FullChainIntegrationTest`|**2通过/0失败/0错误/0跳过**，隔离MySQL真实提交|
|最终全量 `backend> mvnw.cmd verify`（隔离MySQL V7，DPAPI test.xml）|退出0，**Tests run:124, Failures:0, Errors:0, Skipped:0，BUILD SUCCESS**：Phase6新增2 + Phase5/此前122全部通过|
|关键既有回归|A/B/C/D Phase3/4/5全部：PR4死锁两方向10、决策并发3、账户并发4、计划原子1、Phase4收据并发/注入、D回执单测8+真实契约6+查询9+分页2+差错契约8等；无跳过/删除断言|
|前端|Phase6无生产前端变更；Phase5推送版最终 `npm ci` + `npm run build` 已通过1698模块，本轮沿用该最终构建；本轮新增仅测试/文档|
|真实HTTP/Browser沿用证据|Phase5实际HTTP失败→重发→再次SUCCESS及投顾Chrome交割/差错三截图为当前同一生产代码（2a93b32）既有验收；Phase6新增MockMvc全链路额外覆盖标准组合转实际/历史/工作台快照。未把MockMvc称作新的两浏览器验收；未重跑完整五页面双角色Phase7界面验收|

证据：`.local/phase6-evidence/maven-verify-124.log`、`phase6-targeted-tests.log`（本机忽略目录脱敏）。开发库未写业务，保持V6、交易单0；测试库V7且测试清理用户/业务0；无临时服务/浏览器残留（本轮仅Maven测试）。

## 四、缺陷/风险与后续

1. 本轮新增自动回归过程中发现的是测试夹具问题：交易单自增ID不能在清理后硬编码为3；须使用真实响应ID（已改断言）；D交割表无order_id，按订单统计须join trade_item（已按真实schema）；测试未改生产逻辑或放宽业务断言。未在所覆盖五模块闭环中发现需要追加生产修复的新缺陷；不据此宣称不存在其他缺陷。
2. 仍保留的边界：未确认真实外部网关/异步回执/冲正/费用/实际成交份额/容量压测；D I02同类分类与全局重试上限等待业务确认；这些不被Phase6自动测试标为通过。
3. Phase6为“系统联调与测试”阶段，本轮已完成跨模块真实HTTP+真实库全链路/权限自动回归，Phase6尚未经负责人验收；不自动推进Phase7（完整界面打磨、个人报告/答辩材料等）。如后续给出具体Phase6补充清单，可继续补充。
4. Git：Phase5已提交并推送 `2a93b32`；Phase6仅新增本测试和文档（新日志/测试报告/进度/任务），相对2a93b32为本地未提交改动，未push、未合develop、未创建PR；`stash@{0}`旧备份不影响。`git diff --check`通过，分支工作区保留待审查。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:50:51 +08:00

## 五、阶段复审与最新版联合验证

当前 A 已推送 Phase5 集成版本 2a93b32，develop 为 0b78372，B 为 9eb04c4，D 为 5ff13e2。A 的 Phase6 测试和文档仍为本地修改。C 更新至 aa6db44，PR #7 开放，新增账户调仓预览、专用页面及回归。

- 在独立 Git 工作区以 A 2a93b32 为起点，加入本地 Phase6 测试并模拟合并 C aa6db44。发现 SecurityConfig.java、router/index.ts 和五份公共文档存在冲突。权限取并集，保留两角色的账户预览、交割/差错查询、订单历史和原有写操作角色限制；注册专用账户调仓路由，继续保留交易单、交割、差错独立组件；公共文档保留双方记录与签名。
- 全量后端：专用 MySQL 8.4 临时数据库，Flyway V1–V7，Maven verify 实际 145 项通过，0 失败、0 错误、0 跳过。A Phase6 全链路2项、C Phase6 6项、PR4死锁两方向10项均通过。
- 前端：在同一合并副本运行 npm ci 与 npm run build，TypeScript 检查及 Vite 1702 模块生产构建成功。
- 真实 HTTP（启动同一构建、隔离库、18126）：匿名账户预览401；投顾查看103建仓预览，标准组合计划重复提交返回原订单。投顾越权决策403；交易员驳回101、部分成功104，差错替代F06重发后成功，重复重发409；103账户计划建仓成功，预览从可执行变为已平衡、无待处理单；103与104资产各10000元，104 F06持仓1000元，交易历史可查询。
- 手动组合真实 HTTP：交易员预览403，投顾将目标改为 F01/F02/F03 的30%/40%/30%，预览匹配101/103、排除102/104；确认后两笔订单，重复提交返回原单，交易员逐笔成功执行，两个账户资产各10000元。
- 临时服务已关闭、测试库已删除。证据目录 .local/phase6-review-aa6db44 保留 verify.log、frontend-build.log、http.log、http-manual.log、api.log 与 integration-candidate.patch（以2a93b32为基线的模拟合并候选补丁）。候选仅用于后续合并复审，尚未提交到任何分支。
- 结论：Phase6 系统联调、自测和复审验证完成，145 项联合回归及真实五模块接口闭环通过，未发现需要本轮生产修复的阻塞项。PR #7 与 A/D 在 develop 的正式合并、负责人阶段验收仍待授权；完整浏览器五页面人工验收、异步网关等边界保留。MockMvc 为 HTTP 层模拟测试，本节另行执行的 HTTP 请求为真实网络访问。

> 修改者签名：Pan　|　修改时间：2026-12-23 19:33:53 +08:00
