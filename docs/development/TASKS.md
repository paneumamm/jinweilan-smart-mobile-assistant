# 任务清单

|编号|模块|任务|优先级|当前负责人|依赖|状态|验收标准|
|---|---|---|---|---|---|---|---|
|P0-01|分析|资料与模块边界|P0|待定|无|DONE|五个用例有出处及待确认项|
|P0-02|后端|安全、迁移和探针|P0|待定|P0-01|DONE|构建通过，空库迁移与探针成功|
|P0-03|管理端|导航与联调|P0|待定|P0-02|DONE|浏览器显示真实结果，生产构建通过|
|P0-04|文档|整理交付|P0|待定|P0-03|DONE|清单、启动步骤、日志齐全|
|P0-05|开发环境|本机 MySQL 常驻和脚本联调|P0|待定|P0-04|DONE|重启保留 V1，脚本启动后浏览器检测通过|
|P1-01|分析|确认 I01–I05|P0|成员 A|P0-04|REVIEW|形成规则示例与权限表|
|P1-02|系统|身份及基础数据查询|P0|成员 A|P1-01|DONE|越权被拒，目标与持仓可分别查询|
|P1-03|网关|模拟受理与执行|P0|成员 A|P1-01|DONE|异常、部分成功和重复请求可测|
|P1-04|交易单|统一制单、下单、驳回|P0|成员 A|P1-02、03|DONE|三类单可查，重复提交不重下|
|P1-05|组合调仓|生成组合计划|P1|成员 B|P1-04|DONE|匹配与排除案例通过|
|P1-06|账户调仓|独立计划|P1|成员 C|P1-04|DONE|只影响指定账户|
|P1-07|交割单|接收查询与去重|P0|成员 D|P1-04|DONE|逐笔可追溯，重复结果不重复入账|
|P1-08|差错处理|同类替换及重发|P1|成员 D|P1-07|DONE|旧单保留且可查新结果|
|P1-09|数据库|回归迁移兼容性|P1|成员 A|P0-02|DONE|验证重启及增量升级|

P1-01 已形成 [规则及权限评审稿](../architecture/PHASE1_DESIGN.md)。P1-02 至 09 依据该稿完成教学版本验收，教师及小组对业务规则的确认仍未完成。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:47:02 +08:00

A 负责统筹 P1-01 的规则评审，B、C、D 按模块参与。P0 保留历史分工。后续按 [协作规范](COLLABORATION.md) 在功能分支更新模块设计与对应日志，A 汇总 develop 联调结果。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

## UI-01 · DONE

A 负责管理端集成。依赖 P1-02 至 P1-08，优先级 P1。双角色登录、白皮书风格表格和制单范围确认已通过页面验证。

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00

## Phase 2 · 成员 C

|编号|模块|任务|优先级|当前负责人|依赖|状态|验收标准|
|---|---|---|---|---|---|---|---|
|P2-C-01|账户调仓|基础数据与查询骨架|P2|成员 C|P1-06|REVIEW|财富账户与持仓可查询，单户制单骨架复用现有计划，隔离库用例通过|

查询服务（Funds、Accounts、Positions、AccountQueries）与 AccountRebalances 骨架已实现，接口契约、迁移与前端未变。后端 verify 通过，AccountRebalanceTest 2 项因未配置 TEST_DB_URL 跳过，待隔离库复测后确认。见 [Phase 2 日志](logs/account-rebalance/2026-12-21-phase2.md)。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00

## 2026-12-22 · 账户调仓复测与并发回归

|编号|模块|任务|优先级|当前负责人|依赖|状态|验收标准|
|---|---|---|---|---|---|---|---|
|P2-C-01|账户调仓|基础数据与查询骨架（隔离库复测）|P2|成员 C|P1-06|DONE|财富账户与持仓可查询，单户制单骨架复用现有计划，隔离库用例通过|
|P2-C-02|账户调仓|同账户并发制单修复与测试适配|P2|成员 C|P2-C-01|DONE|同账户不同请求仅保留一张待处理单，同请求幂等，不同账户不阻塞，隔离库全量 15 项通过|
|P3-C-01|账户调仓|接入成员 A 的 FundQueryService 并清理重复查询|P3|成员 C|成员 A 合入 develop|BLOCKED|develop 出现 FundQueryService 后合并 develop，账户基础数据改为接入并移除重复 Funds/Fund 查询|

隔离 MySQL 8.4.10 空库 V1–V2 复测 `verify` 15 项全部通过（0 失败、0 错误、0 跳过），P2-C-01 由 REVIEW 更新为 DONE；新增 P2-C-02 已完成，相关日志见 [并发修复记录](logs/account-rebalance/2026-12-22-concurrency-fix.md)。P3-C-01 阻塞：提交前 `origin/develop` 仍为 352cd1f，`modules/fund` 只有 `package-info.java`，未直接合并成员 A 的 feature/trade-order 分支。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00
## 成员 D · Phase 4–7 任务（2026-12-21）

|编号|任务|状态|验收证据|
|---|---|---|---|
|D4-01|确认模拟回执与交易状态接口并完成交割适配|DONE|`SettlementReceipts`、`SettlementItem` 接入 `Decisions` 与 `TradingGateway`；回执契约测试通过|
|D4-02|契约与异常测试|DONE|`Phase4ReceiptContractTest` 6 项，覆盖幂等、冲突、缺项回滚、部分成功和驳回单|
|D5-01|交割记录与失败筛选联调|DONE|失败原因、详情、重发状态与 `UNRETRIED`/`RETRIED` 查询通过|
|D5-02|同类替换、重发与结果跟踪|DONE|`POST /api/corrections`、替代基金、历史查询与状态跟踪通过|
|D6-01|成功/失败/部分成功/重复回执/再次失败闭环回归|DONE|全量 `mvn verify` 41 项通过；再次失败多轮重发测试通过|
|D7-01|页面、设计文档、测试证据与个人报告|DONE|页面筛选与重置完善、`npm run build` 通过；模块/验收文档更新并生成个人报告（未提交）|

> 修改者签名：lcy13　|　修改时间：2026-12-21 12:28:48 +08:00

## Phase 2 · 基础数据与交易单模块骨架

负责人：成员 A（公共基础/订单/集成）；依赖 Phase 1 基线。状态仅反映本阶段交付物的实现与自测，阶段验收待负责人确认；不自动推进 Phase 3。

|编号|模块|任务|优先级|当前负责人|依赖|状态|验收标准/证据|
|---|---|---|---|---|---|---|---|
|P2-01|公共基础|复核契约、精度/时间/错误码与枚举，补 PageResult|P0|成员 A|P1-01 评审中|DONE|DATABASE/DECISIONS/API_CONTRACT；错误处理/时间修正有测试|
|P2-02|基金基础|扩展 fund、实现可重复教学目录与 FundQueryService|P0|成员 A（公共）|P2-01|DONE|FundQueryServiceTest 5 项、全新库 9 基金、dev 重启仍 9/9；归属待组内确认|
|P2-03|交易单数据库|V3 扩展/回填/约束索引、V4 幂等索引、实体与 Mapper|P0|成员 A|P2-01|DONE|Flyway V1–V4 在隔离/开发库成功；V4 经并发复测|
|P2-04|交易单创建|TradeOrderCommandService、校验、来源、事务回滚、幂等/并发|P0|成员 A|P2-02、P2-03|DONE|Service/Validation/Rollback/Concurrency/Api 测试；只写 PENDING|
|P2-05|交易单查询|TradeOrderQueryService、ID/编号/筛选/分页/详情 VO|P0|成员 A|P2-03|DONE|QueryServiceTest 4 项、ApiTest；稳定排序与空/缺失处理|
|P2-06|交易单页面|新列表、筛选分页、详情、空/加载/异常、保留既有入口|P1|成员 A|P2-05|DONE|npm build 成功；Chrome 最终 V4 隔离验收通过并留截图|
|P2-07|兼容/测试/文档|Phase 1 适配、真实隔离测试、接口/开发日志/报告|P0|成员 A|P2-02..06|DONE|mvnw verify 35/35 通过；旧 WorkflowTest/HealthTest/AllocationTest 通过；文档带签名|
|P2-08|阶段验收|负责人确认公共契约、基金归属、共享链路与文档|P0|负责人|P2-01..07|REVIEW|等待验收与 Phase 3 指令；本表不替代负责人签字|

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复任务 · 2026-12-22

依据 `D:\learn\实训\command\A-交易单管理.md`，基线 `cbfaadd`，在 `feature/trade-order` 完成；阶段审查/集成状态 `REVIEW`。

|编号|模块|任务|优先级|负责人|依赖|状态|验收证据|
|---|---|---|---|---|---|---|---|
|P2F-01|交易单/基金|抽取统一 FundTradeValidator 接入新旧制单与执行前复核|P1|成员 A|P2-04|DONE|FundTradeRestrictionIntegrationTest 5 项、全量回归|
|P2F-02|数据库/计划|V5 计划账户范围表、登记/回填、resolveSource 限制越范围追加|P1|成员 A|P2-04|DONE|TradePlanScopeApiTest；同请求重试原两单|
|P2F-03|数据库/查询|V6 明细参考净值日期快照，XML 从明细读取，未知返 null/显示未知|P2|成员 A|P2-03|DONE|TradeOrderHistoryIntegrationTest 3 项、Chrome|
|P2F-04|查询/页面|列表/详情独立 rejection、保留原文备注；交易员既有驳回页面验证|P2|成员 A|P2-05、P2-06|DONE|TradeOrderApiTest 新用例、Chrome 实际驳回→投顾刷新|
|P2F-05|测试/文档|隔离全量后端 45 项、前端构建、双角色页面、Pan 签名日志/契约/问题|P0|成员 A|P2F-01..04|DONE|见 2026-12-22-review-fixes 日志与 TEST_REPORT|
|P2F-06|集成|B/C 接口确认、B V3 迁移重编号、C 接入后三方联调与 PR 审查合并|P0|成员 A/B/C/负责人|P2F-01..05|REVIEW/BLOCKED|I16/I17/I18；不在本分支擅自合并，待协作与授权|

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3 · 调仓交易单创建与联调（成员 A）

依据 `command/A-Phase3-调仓交易单创建与联调.md`；状态为自测/审查口径，阶段待负责人验收，不宣称完成。

|编号|模块|任务|优先级|负责人|依赖|状态|验收证据|
|---|---|---|---|---|---|---|---|
|P3A-01|订单公共核心|TradeOrderAssembler 唯一装配，重构公共单笔/旧 Orders 适配共用金额/基金/快照/指纹/写单；保留签名|P0|成员 A|P2F|DONE（自测）|全部旧回归+35/45系列保持；全量51通过|
|P3A-02|计划原子制单|受限 createPlanOrders；账户升序锁/锁定读/计划/范围/整批订单明细日志同事务；重放/终态追加/历史指纹兼容|P0|成员 A|P3A-01|DONE（自测）|Phase3PlanAtomicityTest、Phase3PlanOrderIntegrationTest、TradeOrderConcurrencyTest|
|P3A-03|计划适配/跨模块|Plans.create 保留算法委托统一服务；核对 B ManualPlans/C AccountRebalances/D Corrections/Decisions|P0|成员 A|P3A-02|DONE（A适配）；B/C分支未改写|模拟合并真实B/C测试通过；C旧Funds接入仍归C|
|P3A-04|查询/页面|复用列表/详情核对来源/账户/明细/历史，投顾/交易员真实页面验收|P1|成员 A|P3A-02|DONE（自测）|npm build；Chrome计划提交与双角色刷新截图/DB|
|P3A-05|测试/文档|T01–T09实际证据、跨分支模拟、契约/架构/模块/数据库/报告/日志 Pan签名|P0|成员 A|P3A-01..04|DONE（待审查）|2026-12-22-phase-3-trade-order.md、TEST_REPORT|
|P3A-06|集成交付|处理 PR#2、授权提交/推送/创建新 PR、真实 develop 合入 B/C 后复测|P0|负责人/成员 A/B/C|P3A-05、PR#2|BLOCKED（待审查/授权）|I19–I22；未经授权未提交/推送/建PR/合并|

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 19:53:44 +08:00

## Phase 5 · 成员 A 交割单与差错处理集成

|编号|任务|负责|状态|证据|
|---|---|---|---|---|
|P5-A01|合入D结果更新/查询/替代/重发服务与页面，统一HTTP决策为D回执唯一入账|A/D|DONE（待审查）|本地三方合并5ff13e2；Decisions委托SettlementReceipts；Orders状态/审计保留|
|P5-A02|核对并统一直接回执账户→订单锁序；保留PR4双方向与Phase4并发|A/D|DONE（自测）|SettlementReceipts先findAccountId→Accounts.lock→lockForResult；122项含死锁10/并发回归通过|
|P5-A03|真实HTTP/浏览器失败筛选、替代基金、重发新单、重复保护、成功入账/原失败保留；更新契约/证据|A|DONE（待审查）|真实103闭环见Phase5日志；Chrome3截图；npm build1698；未提交/推送，业务未确认规则留D I02|

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00

## Phase 6 · 成员 A 系统联调与测试

|编号|任务|负责|状态|证据|
|---|---|---|---|---|
|P6-A01|核对五模块集成/权限并集/唯一入账/事务与锁序|A|DONE（待审查）|Phase5推送2a93b32；A Decisions→D回执唯一写，B/C/D服务/页面/权限已核对|
|P6-A02|新增真实HTTP+真实库跨模块闭环/权限矩阵自动回归|A|DONE（自测）|Phase6FullChainIntegrationTest2通过；最终全量124通过0失败错误跳过；Phase6仅测试/文档未推送|
|P6-A03|整理证据/剩余风险与审查记录，不自动进入Phase7/不宣称正式阶段验收|A|DONE（待审查）|Phase6日志、TEST_REPORT、证据 `.local/phase6-evidence/`；业务未确认项与真实网关/异步等继续保留|

> 修改者签名：Pan　|　修改时间：2026-12-23 18:50:51 +08:00

## 账户调仓 P3 公共基金查询接入 · 2026-12-22

基线为已同步 `develop` `2c7062c` 的 `c8b83a3`，在 `feature/account-rebalance` 完成。

|编号|模块|任务|优先级|负责人|依赖|状态|验收证据|
|---|---|---|---|---|---|---|---|
|P3-C-01|账户调仓/基金|接入 `FundQueryService`，清理账户侧旧 `Fund`/`Funds`，隔离库全量回归|P0|成员 C|P2-C-01、并发修复|DONE|`Positions.list` 改用公共查询；`AccountRebalanceTest` 不依赖基金总数；后端 verify 51 项全部通过（含账户 2 项、并发 4 项）；隔离库测试后待处理交易单 0；见 P3 日志与 TEST_REPORT|

本表不替代负责人签字；PR 合入与三方联调仍由负责人组织。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:05:09 +08:00

## PR #4 制单与交易执行并发死锁修复（2026-12-22）

|编号|任务|负责|状态|验收/证据|
|---|---|---|---|---|
|PR4-FIX-01|复现原版真实 HTTP 及自动化 P-first/T-first 竞争，确认反向锁序|A|DONE|旧版 HTTP P=409/T=500+MySQL Deadlock；新回归原版 P-first 5/5失败、T-first 5/5通过|
|PR4-FIX-02|决策改为定位只读→账户锁→订单锁定读复核，核对实际最外层隔离/外层传播；保留其他锁与业务|A|DONE（待复审）|`Orders.findAccountId`只读新增，`Decisions`最外层RC与顺序；新回归修复后10/10通过|
|PR4-FIX-03|补充双执行/驳回竞争/不同账户独立与网关计数回归；全量 verify/文档|A|DONE（待复审）|决策并发3通过；最终70通过0失败错误跳过；修复HTTP两方向各5轮；日志/测试报告Pan签名。未提交/推送/合并|

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:32:07 +08:00

## Phase 4 · 成员 A 交易单下单、驳回与状态管理

状态为自测完成待审查；未提交/推送/合并，不宣称阶段验收完成。

|编号|任务|负责|状态|证据|
|---|---|---|---|---|
|P4-A01|统一状态转换/明细汇总/终态校验/审计，保留PR4锁序|A|DONE（自测）|OrderStatePolicy、Orders.finish、Decisions；Phase4DecisionIntegration7、ReceiptInjection4|
|P4-A02|决策接口权限/参数trim/错误契约/回执校验/并发事务保护|A|DONE（自测）|Phase4ApiIntegration2、Concurrency3、ReceiptInjection4；T02/T07–T10通过|
|P4-A03|GET /api/orders/{id}/logs按订单分页+缺失字段未知|A|DONE（自测）|TradeOrderLogVO/查询mapper/service/security；Phase4ApiIntegration.t11与Chrome历史|
|P4-A04|TradeOrderDecision共用组件；列表/详情操作/字数校验/禁重复/409与未知刷新/历史分页失败/防串单/失败原因估算|A|DONE（自测）|组件、List/Detail、ApiError；Chrome T12两会话通过，截图6张|
|P4-A05|T01–T12验收/全量/文档；D共享与模拟合并记录|A|DONE（待审查）|官方verify88、npm ci/build、T12实际；D模拟121/122，1旧文案待D；Phase4日志/Pan签名|
|P4-INT|D最新回执真实合入/委托口径、D旧测试同步最新C契约、提交推送PR|D/A/负责人|待协调/授权|无真实develop D集成；未改D分支；stash备份保留；规则STOP at Phase4|

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00
> 修改者签名：Pan　|　修改时间：2026-12-22 19:53:44 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-23 18:50:51 +08:00

## Phase 6 复审补充

|任务|状态|证据|
|---|---|---|
|P6-A04 最新C分支联合审查与回归|DONE（模拟集成）|A 2a93b32 + C aa6db44；145/145，前端构建通过，保留各模块路由权限|
|P6-A05 真实HTTP跨模块验收|DONE|标准与手动组合、单户建仓、双角色、驳回、部分成功、重发、余额与历史查询；临时服务及库清理|
|P6-A06 正式合并及阶段验收|待授权/负责人验收|PR #7及A/D集成未进入develop；保留候选补丁、测试日志，不提前开始Phase7|

> 修改者签名：Pan　|　修改时间：2026-12-23 19:33:53 +08:00
