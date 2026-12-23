# trade-order · Phase 4 交易单下单、驳回与状态管理

> 分支：`feature/trade-order`　|　本地 HEAD：`0b78372`（`origin/develop`，已含 PR #2/#3/#4/#5/#6 的 A/C/B 集成）　|　PR #4 修复提交 `95dbb34` 已随 develop 合入　|　日期：2026-12-22　|　状态：**实现、自测、双角色浏览器验收完成，待审查**
>
> 依据 `command/A-Phase4-交易单下单驳回与状态管理.md`。继续开发时把 `stash@{0}` 的 Phase 4 WIP 恢复到最新集成基线，只解决了 Orders/Decisions/SecurityConfig 与 PR #4 的冲突；PR #4 的账户→订单锁序、最外层 RC、版本两方向回归全部保留。未提交、未推送、未创建/合并 PR，未启动 Phase 5。`stash@{0}` 仍保留作安全备份（已应用未 drop）。

## 一、边界、基线与共享衔接

- 本地分支快进到 `origin/develop@0b78372`（已包含 A Phase3 `7fea929`、PR #4 死锁修复 `95dbb34`、C 公共基金接入 `a1202b8`、B 手动调仓 V7；B/C 原分支未改写）。当前 Phase 4 变更均为本地工作区改动。
- **保留 PR #4 锁序**：`Orders.findAccountId` 无锁定位→`accounts.lock("ACCOUNT")`→`orders.lock` PENDING 锁定读；`Decisions.decide` 最外层 `READ_COMMITTED`。Phase 4 的订单状态校验、请求规范化、回执完整性检查、逐笔/汇总、原子事务都在此顺序之后/之内，不重新引入订单→账户反向持锁。
- **D 共享接口**：本地分支不含 D 最新回执提交；隔离模拟合并确认 D `SettlementReceipts` 需要 `Orders.OrderState/lockForResult`、`recordItemResult(orderId,itemId,outcome)`、`finish`。A 的 Orders 现已提供这些增量方法（`recordItemResult` 仅把本单 PENDING 明细更新为终态，不改主单/资产/交割），原 `findAccountId/lock/create/createCorrection` 不变。A 的 HTTP 决策仍由 A `Decisions` 编排；D 的 `SettlementReceipts` 保持其独立服务/测试能力，未经真实 develop 合入验收。去向 D 的契约见第七节。
- 仅改交易单/决策共享衔接、订单查询与页面；未改 B/C 算法、D 分支文件、网关、差错算法、迁移或账户资产表结构。`OrderStatePolicy`、回执校验、历史查询和前端组件均在 A 范围。

## 二、P4-A01 统一状态转换

### 2.1 当前分支事务/写表顺序

1. `POST /api/orders/{id}/decision` → `TradeController.decide`（非事务，仅 Principal 为操作人）→ `Decisions.decide` 开启最外层 RC。
2. 无锁定位归属账户 → 账户行锁 → PENDING 订单锁定读；事务内再次读全部明细（`ORDER BY id FOR UPDATE`）。
3. 参数/驳回与 `OrderStatePolicy.requireScenarioForItems`、当前基金 `FundTradeValidator.requireTradable` 校验完成前不调用网关。
4. 模拟网关返回后完成逐笔归一/完整性检查；逐笔 `settlement` 插入、`trade_item.item_status` 更新、成功腿 `Positions.transfer`（仅该腿成功后按当前基金/份额规则加减）→ `OrderStatePolicy.summarize` → `Orders.finish` 条件更新主单+审计日志。全部在一个 `@Transactional` 内；任一步异常回滚。

### 2.2 唯一状态/汇总规则

[OrderStatePolicy.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/order/service/OrderStatePolicy.java)：

|原状态|事件|主单/明细|资产/交割/日志|拒绝或回滚|
|---|---|---|---|---|
|PENDING|全部成功|SUCCESS/全部SUCCESS|成功腿各入账一次、每笔一成功交割、一条 SUCCESS 终态日志|—|
|PENDING|全部失败|FAIL/全部FAIL|失败交割记 executed=0+原因、无资产变化、一条 FAIL 日志|—|
|PENDING|部分成功|PARTIAL/至少一成一败|仅成功腿入账/一成功交割、失败腿一失败交割+原因、一条 PARTIAL 日志|单明细 PARTIAL 网关前拒绝|
|PENDING|交易员驳回|REJECTED/全部REJECTED|不调用网关、无交割/资产变化、一条 REJECTED 日志、原备注保持原因独立|空/纯空白/超200字拒绝|
|PENDING|TIMEOUT/校验失败/技术异常|保持PENDING/明细PENDING|本次业务写入全回滚，仅原 CREATE|可同原单重试，不自动重复提交|
|任一终态|重复下单/再次驳回/交叉操作|保持原终态|不再次调用网关、不重复写日志/交割/入账|409|

- `Orders.finish` 用 `OrderStatePolicy.requireTransition` 校验仅 PENDING→终态；SQL `UPDATE … WHERE status='PENDING'` 必须影响1行；REJECTED 时同步全部 PENDING 明细为 REJECTED；审计写操作人/状态。非法目标状态400、已处理409（错误语义向后兼容的细化）。
- 网关范围/完整性/结果全部由数据库原始明细集合决定，不使用收到列表长度直接汇总。

## 三、P4-A02/A03 实现要点

### 3.1 决策输入/错误契约

- 权限：匿名401/40100；投顾调用403/40300；仅 SCOPE_trader 可决策，操作人只取认证 Principal，不接收请求体操作人。
- `TradeController.Decision` 仅 `scenario`、`rejection` 两字段；移除原原始长度注解，由服务先判断“两字段同时提供 / 均未提供”→400参数错误，再 trim。rejection 纯空白→400“驳回原因不能为空”，trim 后>200→400；trim 后1–200合法，保存 trim 后原文。未知枚举/坏 JSON 由统一 binding 处理400/40000。
- 不存在订单沿用业务冲突409/40900“交易单不存在或已处理”；已终态409“交易单已处理: STATUS”；单明细 PARTIAL 409“部分成功需要多笔明细”；TIMEOUT 409“模拟超时，未执行。交易单保持待处理状态”。这些均为明确业务冲突，不是把内部异常改409。
- 驳回走相同账户→订单锁但无网关/无交割；已暂停基金的下单在基金复核处409且不调用网关，但驳回分支在基金复核前直接允许，仍可整单驳回。

### 3.2 回执校验与原子写入（A Decisions）

[Decisions.java](../../../../backend/src/main/java/com/jinweilan/trade/modules/settlement/Decisions.java) 在锁内加载原始明细并归一回报：

- 以 `itemId` 归属数据库原始明细，与回报顺序无关；要求非空执行号（trim、最长80）、明细属于本单、每笔明细恰一回报、执行号不重复（同批相同或不同内容重复都拒绝，不合并猜测）、成功金额两位内且与本明细申请金额精确相等、失败金额只能0且须有非空原因（trim最长200）。
- 缺项、重复明细、重复执行号、跨单/未知明细、金额错误任一冲突都发生在写库前；即使提前写入了部分行，事务异常也整体回滚。合法回报乱序输入时按明细 ID 匹配并正确归属。
- 逐笔写 `settlement(execution_id,item_id,outcome,executed,reason)`、更新 `trade_item.item_status`；成功才 `Positions.transfer`；最后用原始明细总数/成功数汇总并 `Orders.finish`。没有在 order 复制交割/持仓 SQL，没有直接调用其他模块 Mapper；保留 D 既有 settlement 表结构以维持桥接。
- 网关注入/持久化异常不吞，事务回滚；`Mockito`/计数包装仅测试替身，不进入生产。

### 3.3 服务端按单历史

- 新 `GET /api/orders/{id}/logs?page=1&size=20`，投顾/交易员只读（Security 显式放行），匿名401。订单不存在404/40400；无效 id、page<1、size不在1..100或非数字400/40000；默认 page=1,size=20。
- [TradeOrderController](../../../../backend/src/main/java/com/jinweilan/trade/modules/order/controller/TradeOrderController.java) → `TradeOrderQueryService.queryOrderLogs` → `TradeOrderQueryMapper.selectLogs/countLogs`，只读 `operation_log JOIN trade_order`，**按 created_at ASC,id ASC 稳定升序**，分页返回统一 `PageResult<TradeOrderLogVO>`。每条 `id,orderId,orderNo,actor,action,occurredAt`；操作者/动作/时间缺失保留空值/null，页面显示“未知”，不推造中间状态或当前时间。
- 每张新单恰一 CREATE（原公共命令/旧适配/差错入口沿用 writer/audit）；每次有效终态恰一对应审计；被拒绝重复、TIMEOUT、校验失败、事务回滚无新审计。旧 `/api/workspace` 全量日志保留供其他页面使用，交易单详情不再依赖它筛选。
- `TradeOrderListVO.itemCount` 增加（SQL 每单 `COUNT(trade_item)`）供确认框明细数量；`TradeOrderItemVO.failureReason` 来自 `LEFT JOIN settlement` 的可靠失败原因，非失败/无交割为 null。无新表/无迁移，沿用 V1–V7。

### 3.4 前端增量

- 新增共用 [TradeOrderDecision.vue](../../../../frontend/src/components/TradeOrderDecision.vue)：仅交易员且 PENDING 显示“一键下单/驳回”，投顾只读不见按钮。列表与详情均复用；提交中两按钮和弹窗确认禁用防重复点击。
- 下单确认框显示订单号、来源、账户、总额、明细数量、当前场景；场景仅 SUCCESS/FAIL/PARTIAL/TIMEOUT，单明细禁选 PARTIAL（默认 SUCCESS），双明细可选。确认才发请求，取消不发。
- 驳回对话框显示订单摘要、`ElInput textarea maxlength=200 show-word-limit`、trim后字数提示/错误；空/纯空白禁确认，取消不发请求；成功保存 trim 原因，原备注不覆盖。
- `api/trade.ts` 新增 `ApiError(status,code,kind)`，区分 HTTP 409/400/5xx、超时 `ECONNABORTED/ETIMEDOUT`、网络无响应；组件遇409提示并重查当前单，超时/网络提示“结果未知，已重新查询，请先核对，未自动重复提交”，校验错误明确提示；5xx也刷新，不把未知显示成交失败。通知由列表/详情外层显示，成功/冲突刷新后不因行消失丢失。
- 列表成功/409/未知后 `load()` 保留当前筛选、page/size；详情 `load(id,keepNotice=true)` 同时刷新主单/全部明细/历史第一页，快速切换用订单与日志递增请求序号丢弃过期响应，不串单。历史独立 `logsLoading/logsError/logs/total/page/size`，历史失败仅提示“操作记录加载失败…主单明细独立”，提供重试按钮，不伪造日志；分页默认20可选10/20/50/100，越界空页保留 total。时间缺失/无法解析显示未知；动作映射制单/成功/部分成功/失败/驳回，原始未知动作仍显示原值不编造。失败明细展示可靠 failureReason，缺失显示“未知（无可靠交割原因）”；份额列始终标“估算”，说明不是实际成交份额。

## 四、T01–T12 逐项结果

A 集成分支（本地 `0b78372` + 本 Phase4 工作区）实际结果；浏览器使用最终 jar/最终源码 Vite，全新 `jinweilan_phase4_accept` V1–V7。D 的真实集成另见第六节，不混入 A 证据。

|编号|实测操作/请求|实际结果与数据库证据|测试/证据|
|---|---|---|---|
|T01|既有 `Plans→createPlanOrders` 创建 PORTFOLIO101/104、ACCOUNT102、OPEN103，重用 requestId；浏览器准备调用的真实认证HTTP：PORTFOLIO返回`[1,2]`、ACCOUNT102返回`[3]`|原ID稳定；三条初始PENDING、sourceType依次PORTFOLIO/ACCOUNT、范围正确，CREATE各一条；无自动交割/资产变化，交易员后续操作前101/102/104均待处理|`Phase3PlanOrderIntegrationTest`4、`Phase3PlanAtomicityTest`1、`TradePlanScopeApiTest`、`WorkflowTest`4；HTTP setup见 browser-t12-result|
|T02|匿名/投顾/trader对同一待处理单依次决策：匿名有效SUCCESS→401/40100，投顾→403/40300；trader非法：双字段、空对象、纯空白、201字、空白+201、未知场景、空原因、坏JSON均400/40000；不存在订单409/40900；trim后恰200字带首尾空白→200 REJECTED|所有非法/未授权无状态/明细/交割/日志/资产写入，仅原CREATE；200字保存trim原文长度200，原备注保留，操作人trader，日志CREATE+REJECTED；不存在无写入。201字/空白原因400|`Phase4ApiIntegrationTest.t02`真实MockMvc+隔离MySQL；`TradeOrderDecisionConcurrencyTest`权限外的审计证据|
|T03|103现金建仓3腿SUCCESS；101转换1腿SUCCESS；真实网关|103现金10000→0，持仓F01/F02/F05=4500/3500/2000，3笔成功交割/各1次；101现金0不变，F01 2000→4500、F02 6000→3500、F05保持2000，1笔成功交割，其他账户未变；二次决策409无重复|`Phase4DecisionIntegrationTest.t03_cash…`、`t03_conversion…`；浏览器最终104两笔成功资产见T12|
|T04|103现金建仓模拟FAIL→原3腿失败交割/原因/executed0，资产不变；通过既有`Corrections.resend(失败F05交割,"F06","advisor")`重发新单，再SUCCESS，重复resend|原单保持FAIL、3笔失败交割与原日志保留；新单PENDING kind/sourceType=CORRECTION，sourceId失败交割ID，关联correction_record，新单仅CREATE；旧单失败不重复入账，重发后现金10000→8000，新增F06持仓2000，新单1成功交割；再次resend冲突，交割总数4、原3笔不变|`Phase4DecisionIntegrationTest.t04_…`真实库/真实Corrections，模拟真实TeachingGateway FAIL|
|T05|104两腿模拟PARTIAL；单明细103请求PARTIAL|104主单PARTIAL，明细[SUCCESS,FAIL]，交割2：第一腿F02→F01 3500成功/入账、第二腿F02→F05 1000失败executed0有原因不入账；104 F01 1000→4500、F02 8000→4500、F05保持1000；详情失败原因可靠；重复请求无新增。单明细PARTIAL409且 `gateway.submitOrder/queryExecutionResult never`，无交割/资产/新日志，随后可驳回|`Phase4DecisionIntegrationTest.t05_…`、`Phase4ReceiptInjectionTest.t05_…`（网关替身仅用于调用计数/单明细边界）|
|T06|PORTFOLIO101/104：101用带首尾空格原因驳回；另102通用订单带原备注驳回；对101再次下单/再次驳回；兄弟104再SUCCESS|101 REJECTED原因trim、明细REJECTED、备注null、无交割；102原备注保留、原因独立trim；重复操作409且结果/原因/日志不变；104仍可独立SUCCESS，其2笔交割/入账；总3单/6 CREATE+终态日志。浏览器102详情驳回与101另一终端先驳回后旧UI409一致|`Phase4DecisionIntegrationTest.t06_…`；真实Chrome列表/详情驳回与409刷新|
|T07|103建仓订单TIMEOUT→同单SUCCESS；102订单制单后F01暂停申购，先SUCCESS再驳回|TIMEOUT409原单/明细PENDING、交割0、资产/日志仅CREATE，同单SUCCESS成功1交割、日志CREATE+SUCCESS无TIMEOUT日志；暂停时SUCCESS409“不可申购”，网关替身确认submit/query 0次、订单PENDING/无交割、然后驳回REJECTED不调用网关，正常回归F01恢复/其他暂停腿见原5项|`Phase4DecisionIntegrationTest.t07_…`两项、`Phase4ReceiptInjectionTest.t07_…`、`FundTradeRestrictionIntegrationTest`5|
|T08|真实线程/独立连接：同单两SUCCESS；同单SUCCESS与驳回；不同账户103/102执行；制单/决策P-first/T-first各5次|同单两次只一胜者，网关submit/query各1，交割1、唯一终态日志、现金/持仓一次；下单驳回恰一终态，SUCCESS胜网关1/资产一次，REJECTED胜网关0/资产不变/原因保留；不同账户两者均成功、网关2、各自交割/资产/日志；制单决策两方向10次无死锁，P-first P409/T200，T-first P409无匹配/T200；全部无重复交割/扣款/日志、PENDING≤1|`Phase4ConcurrencyIntegrationTest`3、`TradeOrderDecisionConcurrencyTest`3、`TradeOrderDeadlockRegressionTest`10、`TradeOrderConcurrencyTest`4、`AccountRebalanceConcurrencyTest`4|
|T09|104两腿真实订单注入7类非法回报：缺项、重复item、重复executionId、跨单实际其他单item、成功金额+0.01、失败金额非零、失败缺原因；随后完整乱序[item1,item0]|每种非法均409原因对应，事务后订单/两明细仍PENDING、交割0、持仓/现金回滚原值、仅CREATE；合法乱序SUCCESS两明细/两成功交割分别归到正确item/执行号，F01=4500/F02=3500/F05=2000，日志CREATE+SUCCESS|`Phase4ReceiptInjectionTest.t09_…`（`@MockitoBean TradingGateway` 注入非法回报；明确为测试替身，不是外部实盘）|
|T10|104两腿回执均合法SUCCESS，`@MockitoSpyBean Positions`第一腿真实transfer后第二腿抛技术异常；清桩同单重试|第一腿在事务内真实写入后失败，最终主单/两明细PENDING、交割0、修正0、持仓/现金恢复操作前、日志仅CREATE；重试成功2交割2明细SUCCESS，资产Final F014500/F023500/F052000，日志CREATE+SUCCESS，网关submit累计2（首次+重试），无自动重发|`Phase4ReceiptInjectionTest.t10_…`真实隔离MySQL/真实事务+持久化替身|
|T11|logs真实API：A单CREATE+REJECTED、B单CREATE+SUCCESS；page=1/2 size=1两角色；默认分页；越界page9；空历史（独立新单删除测试库日志）；insert空actor/action+NULL created_at；匿名/非法分页/不存在|匿名401；两角色200只返回本单，page/size/total/items稳定，字段id/orderId/orderNo/actor/action/occurredAt，升序且每单恰CREATE+终态；不断到另一单；空历史items[] total0；缺失字段返回空/null；越界空items保留真实total；page0/size0/101/非数字400、不存在404。Chrome历史显示制单/驳回/成功及时间操作人，刷新与409重查不丢|`Phase4ApiIntegrationTest.t11_…`真实库MockMvc；Chrome截图/结果JSON|
|T12|两个独立 Chrome159会话：投顾`tg`登录、交易员`jy`登录；隔离库V1–V7最终jar+Vite；准备三张真实待处理单101/102/104（真实认证HTTP POST /plans）|投顾初始列表3待处理、只读无操作组件；交易员列表筛选PENDING→104确认框显示实际单号/来源/账户/4500.00/2笔/SUCCESS，确认后成功通知、104行移出但筛选仍PENDING、剩2行。102详情驳回：空/纯空白禁确认并提示、取消无请求/日志仍1、合法trim原因后已驳回3明细全REJECTED历史[制单,驳回]；101单明细联动确认框PARTIAL禁用默认SUCCESS、取消不变；另一交易员HTTP先驳回101后旧详情点击成功路径返回409，提示“交易单状态冲突：交易单已处理: REJECTED。已重新查询…”，页面自动刷新已驳回、原因/历史[制单,驳回]来自胜者，无再次网关/终态。投顾刷新一致：104成功、101/102已驳回，104详情两笔成功/历史[制单,成功]/时间操作人正确/份额标估算/无操作按钮。两浏览器无未处理JS异常、无HTTP5xx、后端日志无ERROR/Exception|`.local/phase4-evidence/browser-t12-result.json`、`.local/phase4-*.png`六张、`backend-browser.log`|

T12 最终页面验收库只读核对：`rebalance_plan=2`、`trade_order=3`（#1 101 REJECTED“另一终端已驳回该单”、#2 104 SUCCESS总额4500、#3 102 REJECTED“风险等级不匹配，请重新评估”总额6500）；`trade_item=6`（101一枚REJECTED，104两枚SUCCESS，102三枚REJECTED）；`settlement=2`（104 F01 3500、F05 1000均SUCCESS）；`operation_log=6`（每单CREATE；#2 trader SUCCESS；#3/#1 trader REJECTED）；持仓104=4500/3500/2000，101/102初始持仓不变，103现金10000，其余现金0。验收后Chrome/Vite/后端全停、验收库DROP，开发库仍V6订单0；最终隔离测试库V7、业务/用户0。

## 五、A 集成分支实际验证

- 后端官方 `.\scripts\test-backend.ps1`（`mvnw verify`，隔离MySQL V1–V7，无开发库写入）：退出0，**Tests run: 88, Failures: 0, Errors: 0, Skipped: 0，BUILD SUCCESS**。
  - 新增 Phase4：`Phase4ApiIntegrationTest`2、`Phase4ConcurrencyIntegrationTest`3、`Phase4DecisionIntegrationTest`7、`Phase4ReceiptInjectionTest`4，共16通过。
  - 既有集成回归：AccountRebalanceConcurrency4、AccountRebalance2、Allocation2、FundQuery5、FundTradeRestriction5、Health5、Phase3Atomicity1、Phase3PlanOrder4、TradeOrderApi4、TradeOrderConcurrency4、TradeOrderDeadlockRegression10、TradeOrderDecisionConcurrency3、History3、Query4、Rollback1、Service5、Validation5、PlanScopeApi1、Workflow4（B/C已并入），共72；合计88。
- 前端（根目录要求命令）：`frontend> npm.cmd ci --no-audit --no-fund` 退出0；`npm.cmd run build`退出0，vue-tsc通过，**1690 modules transformed**，Vite成功，生成TradeOrderDecision/List/Detail等资源。
- 真实浏览器最终源码与上面构建一致；T12证据为实际输出，不将后端替身测试说成真实外部网关。全量未跳过/未删并发断言。

## 六、临时模拟合并 D 的结果（不是真实 develop 联调）

- 在 `$env:TEMP` 临时 detached worktree 基于 `0b78372` 叠加本 Phase4 工作区（模拟WIP提交`b935815`），再 `merge --no-ff --no-commit origin/feature/settlement-correction@5ff13e2`；仅副本解决冲突并提交 `36c4faa01a157f4d0756a12f2b8baf83734c11e9`（临时无远程引用，已清理worktree；主分支/远程未动）。
- 冲突/桥接：`Orders`自动合入重复record需取 A 版并补 D 所需共享 `recordItemResult`；`Decisions/SecurityConfig`取A Phase4版合并D路由（settlements/corrections只读、orders/logs等）；文档冲突在副本取A仅用于测试。合并的源码实际包含D `SettlementReceipts/Settlements/Correction`新服务/页面及测试。
- 合并副本后端 `mvnw verify`：**Tests run: 122, Failures: 1, Errors: 0, Skipped: 0**。通过121含 D `SettlementReceiptsTest`8、`Phase4ReceiptContractTest`6、`ModuleQueryTest`9、`PaginationOffsetTest`2、`Phase3RebalanceContractTest`7/8、`QueryEndpointsTest`1、A Phase4 16、A/PR4全部回归；唯一失败 `Phase3RebalanceContractTest.invalidPlanRequestsAreRejectedByConfirmedContract:302`：D旧测试期望不存在账户9999的ACCOUNT计划返回409“没有匹配且需要调整的账户”，最新C集成实际返回409“财富账户不存在”；属D分支尚未同步最新C错误契约，不是Phase4失败，未改测试/断言/跳过。`recordItemResult`使D直接回执测试全部可编译通过，证明共享桥接方向可行。
- 合并副本前端 `npm ci`、`npm run build`退出0，**1698 modules transformed**。未在D合并副本做浏览器验证；浏览器结果来自A集成分支。证据 `.local/phase4-evidence/d-integration-verify.log`。真实 `origin/develop@0b78372` 尚未包含D最新提交，本工作区也未改D真实分支。

## 七、待协调、未验证与复审注意

1. **D 契约/真实合入仍待办**：建议 D 将 `SettlementReceipts` 合入最新 develop 后，统一二选一：由 A `Decisions` 继续作为 HTTP 唯一编排（D服务仅直接调用/测试）或让 `Decisions` 委托 D `SettlementReceipts.ingest`；后者需保留 A `OrderStatePolicy` 汇总/状态校验、明细 `recordItemResult`、输入trim规则、A无效回报重复执行号拒绝等契约，并重跑A Phase4及D两套测试。D旧不存在账户测试需由D按最新C错误契约更新，不在A改D测试。
2. **验证口径**：T04/T05/T06/T07/T09/T10模拟结果使用真实TeachingGateway或测试替身注入；不宣称实盘/异步回调/冲正。未做真实外部网关、异步回执、费用/独立赎回/成交份额（仍估算参考）/整批计划驳回/容量压测。
3. **状态/锁边界**：交割、明细、账户资产与日志仍同事务；账户锁先于订单，PR4两方向回归在本Phase4代码上仍通过。历史API返回缺失字段为null/空，前端显示未知；旧工作台接口保留。最终 `OrderStatePolicy` 中 `isTerminal`/独立枚举可为后续复用。
4. **Git**：本地分支 `feature/trade-order` 指向 `0b78372`，等于 `origin/develop` 领先旧 `origin/feature/trade-order@95dbb34`；本Phase4全部未提交/未推送。`stash@{0}` 原始WIP仍保留（已apply，不drop）。变更文件见下节；`git diff --check`通过。不得将本日志理解为已创建 Phase4 PR或已完成 develop 真实D联调。

## 八、变更清单

- 后端修改：`order/Orders.java`（D共享recordItemResult，保留PR4定位/锁/状态校验）、`settlement/Decisions.java`（输入/回执归一/校验/逐笔与汇总/RC/账户→订单）、`system/controller/TradeController.java`（Decision参数去除raw长度，trim服务校验）、`order/controller/TradeOrderController.java`（logs端点）、`order/service/TradeOrderQueryService.java`+impl、`order/mapper/TradeOrderQueryMapper.java`、`resources/mapper/order/TradeOrderQueryMapper.xml`、`order/vo/{TradeOrderListVO,TradeOrderItemVO}.java`、`security/SecurityConfig.java`（logs只读）。
- 后端新增：`order/service/OrderStatePolicy.java`、`order/vo/TradeOrderLogVO.java`；测试新增 `Phase4ApiIntegrationTest.java`、`Phase4ConcurrencyIntegrationTest.java`、`Phase4DecisionIntegrationTest.java`、`Phase4ReceiptInjectionTest.java`。
- 前端修改：`api/trade.ts`（ApiError超时/网络/状态）、`api/tradeOrder.ts`（itemCount/failureReason/log/scenario/decision类型与API）、`views/trade-order/TradeOrderList.vue`、`TradeOrderDetail.vue`（复用决策、结果通知、历史分页/失败隔离/快速切换防串单、估算与失败原因）。新增 `components/TradeOrderDecision.vue`。
- 文档：本日志、TRADE_ORDER、API_CONTRACT、PROGRESS、TASKS、ISSUES、DECISIONS、TEST_REPORT、ARCHITECTURE、MODULES、README（如实际修改）；保留合并引入的B/C/PR4历史签名，本次新增 Pan 实际时间。

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00
