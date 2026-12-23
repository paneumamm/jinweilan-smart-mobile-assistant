# Phase 0 验收清单 · 2026-12-18

|序号|验收内容|结论|证据|
|---|---|---|---|
|1|阅读课程资料|通过|六份文件核对相关章节，旧版个人报告仅抽取正文片段|
|2|需求分析|通过|REQUIREMENTS R1–R5|
|3|目录结构|通过|源码、脚本、数据库和文档齐全|
|4|环境记录|通过|ENVIRONMENT 含实测与缺失项|
|5|Maven 构建|通过|Wrapper clean verify 输出 BUILD SUCCESS|
|6|后端基础测试|通过|HealthTest 5 项，失败、错误、跳过均 0|
|7|Spring Boot 启动|通过|Started TradeApplication，8080|
|8|MySQL 连接|通过|SELECT VERSION() 为 8.4.10|
|9|Flyway 迁移|通过|历史 version=1 success=1，三张身份表|
|10|健康检查|通过|GET /api/health 200，status 与 database 均 UP|
|11|OpenAPI 文档|通过|GET /v3/api-docs 返回 3.1.0，Swagger UI HTML 200|
|12|前端依赖|通过|npm install 生成锁文件|
|13|开发服务器|通过|Vite 启动，5174 浏览器实测|
|14|前端生产构建|通过|vue-tsc 和 Vite 通过，生成 dist|
|15|真实接口调用|通过|Chrome 首页经 Axios、Vite 代理显示可访问和已连接|
|16|业务模块边界|通过|MODULES 服务表、时序图，五条路由逐一点击|
|17|AGENTS.md|通过|含协作和维护顺序|
|18|ARCHITECTURE.md|通过|架构图、技术版本和分层|
|19|进度任务|通过|PROGRESS 和 TASKS 含状态与验收条件|
|20|其余核心文档|通过|数据库、接口、需求、决策和环境均有内容|
|21|README.md|通过|含建库、启动和链接|
|22|首次日志|通过|logs 下初始化报告|
|23|风险记录|通过|ISSUES 含影响与建议|

补充验证通过。非法 probe 返回 400/40000，匿名访问 /api/orders 返回 401/40100。Chrome 登录页两个输入框均禁用。数据库故障 503 由 Mockito 覆盖，未主动断开运行库。三个 PowerShell 脚本已检查语法。

未验证项包括全新机器按脚本完整安装启动、prod 部署、MySQL 增量升级、跨浏览器和压力测试。业务与真实认证不在本阶段验收内。

## 2026-12-18 常驻库复测

通过。使用项目脚本启动，3306 仅监听回环，8080 直连和 5173 代理 GET /api/health 均 200，Chrome 首页和手动刷新显示 UP。停库时返回 503，正常关闭后通过启动快捷方式重启，V1 success=1，三张身份表保留。未注销系统测试登录触发。

## Phase 1 验收 · 2026-12-18

|范围|结论|执行及证据|
|---|---|---|
|后端|通过|scripts/test-backend.ps1 执行 Maven verify，9 项通过，无失败、错误或跳过|
|计算|通过|AllocationTest 2 项，1.01 元按等权分到 0.50 与 0.51，已平衡无交易|
|基础链路|通过|HealthTest 5 项，存活、就绪、故障、参数与访问控制|
|业务集成|通过|WorkflowTest 2 条多步骤流程，真实 MySQL、MockMvc、模拟网关，校验角色、匹配、幂等、超时、下单、驳回、部分成功、同类校验及重发，事务结束后测试库零交易单|
|增量与空库|通过|开发库由 V1 到 V2，测试空库运行两次迁移，重复启动无待迁移版本|
|前端|通过|npm.cmd ci --no-audit --no-fund 安装 102 个包，npm.cmd run build 类型检查和生产构建通过|
|Chrome|通过|开发库登录看到四个账户。隔离实例操作 104 两笔交割，第二笔失败，替换为 F06 后交易单 #3 成功，单户页交易员只读|
|并发|通过|隔离实例同时提交 #1，返回 200 和 409，交割数 1，101 和 104 持仓总额各为 10000.00 元|
|重启|通过|Windows PowerShell 启动脚本复测，原投顾密码可登录，数据未重复写入|

未验证生产部署、长期并发、令牌自然过期、真实外部接口。此前的验收记录仅对应原阶段。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:47:02 +08:00

## 2026-12-21 管理端验证

前端 npm.cmd run build 通过。scripts/test-backend.ps1 执行 9 项测试，全部通过。Chrome 验证双角色登录、错误密码 401、身份选错提示、工作台和五个业务入口、账户数量 4/2/0/2、制单范围 101 和 104、交易员无制单按钮。390 像素宽度下主体无水平溢出。开发库仅作浏览及取消确认，未在新版页面实际提交交易。

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00

## Phase 2 账户调仓基础数据与查询骨架 · 2026-12-21

|范围|结论|执行及证据|
|---|---|---|
|后端构建|通过|Maven 3.9.15 执行 `verify`，BUILD SUCCESS；共 11 项，0 失败、0 错误、4 跳过|
|单元与探针|通过|AllocationTest 2 项、HealthTest 5 项通过|
|新增账户调仓用例|未执行|AccountRebalanceTest 2 项因未设置 `TEST_DB_URL` 隔离库而跳过，需配置测试库后复测|
|业务集成|未执行|WorkflowTest 2 项因同一原因跳过|
|前端构建|通过|npm ci --ignore-scripts 安装 102 包，vue-tsc --noEmit 与 vite build 通过；沙箱限制下的替代执行方式未改项目脚本|
|页面联调|未执行|本阶段未改前端，待隔离库就绪后回归账户调仓页面|

后端 verify 额外使用 `-Djdk.attach.allowAttachSelf=true` 以绕开当前沙箱对 Mockito 自附加的限制，未修改项目配置。未验证项仅记录为未执行，不代表功能结论。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00

## 2026-12-22 账户调仓并发回归（隔离库复测）

|范围|结论|执行及证据|
|---|---|---|
|隔离库|通过|临时目录安装 MySQL 8.4.10，空库运行 Flyway V1–V2；专用用户访问 `jinweilan_test`，连接 `sslMode=REQUIRED&connectionTimeZone=UTC`|
|后端全量|通过|Maven 3.9.15 `verify` BUILD SUCCESS，15 项全部通过：0 失败、0 错误、0 跳过；含 AllocationTest 2、HealthTest 5、WorkflowTest 2、AccountRebalanceTest 2、AccountRebalanceConcurrencyTest 4|
|并发回归|通过|新增 4 项用例单独连续执行 3 次全部通过；同账户不同 requestId 并发返回 200/409 且仅一张待处理单；相同 requestId 返回同一订单；不同账户不被账户锁阻塞；缺失/待处理冲突无残留计划|
|测试清理|通过|全量结束后 `trade_order`、`rebalance_plan`、`holding`、`wealth_account`、`fund` 计数均为 0|
|P3 集成|未执行|提交前 `origin/develop` 仍为 352cd1f，`modules/fund` 仅 `package-info.java`；`FundQueryService` 未合入，待成员 A 合并后集成|

`verify` 使用 `-DargLine=-Djdk.attach.allowAttachSelf=true` 以绕开当前沙箱下 Mockito 自附加限制，未修改项目配置；测试库为临时隔离实例，未使用开发库。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00

## Phase 2 验收 · 2026-12-21

范围：基金基础数据、交易单/明细 V3/V4 迁移、TradeOrderCommandService/QueryService、HTTP 创建/查询、基础列表/详情、兼容与文档。执行人：成员 A（自测，待负责人验收）。

|范围|实际结论|实际执行及证据|
|---|---|---|
|改前基线|通过|隔离 test 库执行 Maven Wrapper `verify`：AllocationTest 2 + HealthTest 5 + WorkflowTest 2，共 9 通过、0 失败/错误/跳过|
|后端最终回归|通过|同一隔离库 `jinweilan_test`（V1–V4）执行 `.\mvnw.cmd verify`：**35 通过、0 失败、0 错误、0 跳过，BUILD SUCCESS**。旧 9 项 + 新 26 项（FundQueryService 5、TradeOrderService 5、TradeOrderValidation 5、TradeOrderQuery 4、TradeOrderApi 3、TradeOrderRollback 1、TradeOrderConcurrency 3）|
|基金服务|通过|真实隔离库：F01 风险 R4/净值 1.2356 四位小数/日期/状态；F99 与空代码异常；批量去重排序省略未知；类型、R5、暂停申购 F08、暂停赎回 F07、停用 F09、净值日期筛选；canSubscribe/canRedeem/isActive 数据符合测试目录|
|交易单创建/精度|通过|单笔/多笔主表明细落库；总额 1000.00/350.50 两位小数；参考净值 1.2356/1.1520，参考份额 809.3234 等 HALF_UP 四位；`createdBy`、备注、来源、组合、计划关联、CREATE 日志正确；只 PENDING，settlement 0、账户 103 现金仍10000.00、持仓未写|
|参数与业务校验|通过|直接 Java Service 也拒绝 null/空字段、空明细、null 明细、非法方向/来源基金组合、0/负数/三位小数/超上限金额、未知/停用/暂停申赎/关闭基金、缺失/不匹配计划、错误差错来源、201 条明细；全失败时 trade_order/item 0|
|幂等与待处理冲突|通过|同请求重放 duplicate=true 原单号/创建时间，order/item/log 各1；同键改金额 409 幂等冲突；同键不同账户各自建单；同账户不同键 409 待处理；账本无额外行|
|事务回滚|通过|不使用测试级事务，公共 Service 自开真实 MySQL 事务；Mapper/Writer spy 在第一条明细真实插入后令取第二条时抛异常：trade_order、trade_item、operation_log、settlement 计数均0；清桩同幂等键重试成功，1单/2明细/1日志|
|并发|通过（修复后）|真实多线程+CountDownLatch 各自提交：同键同账户并发两线程均返回同一原单（一 created 一 duplicate），仅1单；同账户不同键并发仅1成功另一409；同键不同账户并发两单均成功。首次运行第三场景出现真实死锁，V4 调整索引顺序+创建事务 READ_COMMITTED 后 3/3 通过并全量回归通过|
|查询服务|通过|ID/编号一致返回多项详情及明细；不存在 ID/编号404、非法参数400；默认/分页排序 `created_at desc,id desc`；按编号片段、来源类型/来源ID、账户、组合、状态、时间闭区间及组合条件均命中正确集合；page1/2/3、size2/3/100边界，非法页码/size/时间倒置/超长400；空结果 items=[] total=0|
|HTTP/权限|通过|MockMvc+真实隔离 MySQL：匿名 GET/POST 401，trader POST 403，advisor GET 空分页200，缺失 items/非法方向BUY/三位金额/伪造 CORRECTION 400/40000，缺失详情404/40400带原因；合法创建忽略 body 的 spoofed createdBy 使用 JWT advisor；重放 duplicate；trader 可读列表筛选（含 Instant 查询绑定）与详情；新建 PENDING 单可被既有 decision 成功处理并同步明细状态及唯一 settlement（兼容回归）|
|数据库迁移|通过|备份开发库 `.local/pre-phase2-v3.sql`（16 KB，15表/9 INSERT，Dump completed）；开发库 Flyway V1–V4 成功，重启日志 now at version v4，交易表全0、基金9；隔离 test 库 V3/V4 成功且测试后业务表全0；最终 V4 构建在全新隔离验收库一次应用 4 migrations 到 v4 成功并自动种 2 用户/4 账户/9 基金，验收后已 DROP；dev 教学目录重启可重复计数 9/9|
|前端构建|通过|`frontend> npm.cmd run build`：vue-tsc 无错误、1681 modules transformed、Vite 构建成功，产出新 TradeOrderList/Detail 的 js/css|
|真实页面最小闭环|通过|Chrome 159 无头 1440×1000，最终 V4 jar + 全新隔离库 + 既有 Vite 代理：投顾 tg 登录→`/trade-order` 空状态；经真实 HTTP 新 `POST /api/orders` 建仓1张及既有 `/api/plans` 组合2张/账户1张；列表显示4行真实编号/来源/账户/组合/金额/状态/时间及中文分页“共4条”；来源、账户、状态、编号、本地时间范围、未来空结果、倒置400错误告警、重置均实测；详情 id3 展示2笔转换、金额/净值/估算份额/方向/状态、制单日志与Phase4提示，返回仍4行；交易员 jy 登录可见4行既有“一键下单/驳回”并标注沿用Phase1（未点击）|
|浏览器异常|通过|最终验收网络非2xx仅有故意触发的时间倒置400；无未处理JS异常/崩溃。曾出现的 favicon.ico 404 为 Vite 默认静态资源缺失，与应用接口无关，不影响页面/断言|
|证据位置|已留存|自动化报告 `backend/target/surefire-reports`（本机构建产物）；截图被忽略目录 `.local/phase2-trade-order-{empty,list,detail,trader}.png`；独立日志 [Phase 2 日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md)|

未验证/不宣称：新业务规则 I01–I05 的教师确认；纯赎回/按份额/净值成交/费用；V3 回填对真实历史旧单样本；高并发压测/多实例；新页面窄屏回归；实际点击交易员下单/驳回的 Phase 2 UI 扩展（按钮为沿用 Phase1，仅确认可见与后端兼容）；生产部署。开发与自测期间未提前提交；完成后经用户明确授权提交并推送至 `feature/trade-order`，未合并到 `develop` 或 `main`。开发库与测试库最终交易业务表均为零，无自动化验收写入残留。I06 Flyway 兼容提示、I09 workspace 全量/内存令牌、I10 无份额历史模型等遗留仍开放。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:19:35 +08:00

## 交易单审查修复验收 · 2026-12-22

范围：统一基金交易限制、计划账户范围、历史参考净值日期、驳回原因展示及回归。执行：成员 A 自测，待代码审查/PR 集成；详细证据与协调事项见 [审查修复日志](../development/logs/trade-order/2026-12-22-review-fixes.md)。

|范围|实际结论|实际执行及证据|
|---|---|---|
|后端全量|通过|隔离 MySQL `jinweilan_test`（最终 Flyway V6）执行 `backend> .\mvnw.cmd verify`：**45 通过，0 失败/错误/跳过，BUILD SUCCESS**。原 35 项全部保持通过，新增 FundTradeRestrictionIntegrationTest 5、TradePlanScopeApiTest 1、TradeOrderHistoryIntegrationTest 3；TradeOrderApiTest 原 3 增至 4（新增 rejection/remark）|
|基金限制真实事务|通过|FundTradeRestrictionIntegrationTest 无测试级事务、真实提交/回滚：账户103正常申购F07 10000并执行成功（现金0、F07持仓10000、1交割）；直接 F07→F01 与账户调仓转出 F07 均409且现金/持仓/订单/明细/日志不变、无新待处理、无孤立 plan/范围；F08暂停申购、F09停用目标与来源拒绝；多明细含非法项整笔无落库；暂停F05时账户102计划及组合1整批回滚（101已写也回滚）无孤立计划/订单/范围；差错 F06不可申购时重发409、订单/明细/日志不变、correction_record=0、失败交割仍FAIL、104持仓现金不变，恢复后原失败可重发并成功执行；F01暂停申购/F02暂停赎回在制单后发生→执行409、订单明细仍PENDING、无交割/终态日志/持仓变化，恢复后重试成功|
|计划范围真实 HTTP|通过|TradePlanScopeApiTest 无测试级事务：POST /api/plans 组合1返回2单，trade_order/范围表均[101,104]；原计划UUID向102追加F03→F01 100无PENDING却409/40900原文原因，订单/明细/日志/范围计数不变、102持仓不变无订单；同requestId重试返回原两张编号，无新增计划/订单/日志/范围；原单详情仍可查PENDING|
|历史净值/日期|通过|TradeOrderHistoryIntegrationTest：F01=2.3456/2026-12-18 创建公共直单单据保存2.3456与日期；改为3.0000/2026-12-21后FundQueryService返回新值而原单按ID/编号仍2.3456/2026-12-18且DB明细未变；旧计划入口101/104两单含F01明细同样快照日期且更新基金后不回写；模拟旧历史date NULL→详情返回null（净值仍1.2356），不取当前fund日期|
|驳回原因 HTTP/DB|通过|TradeOrderApiTest 新用例真实隔离库+MockMvc：投顾创建原备注，交易员既有decision填中文原因→REJECTED；投顾详情与列表 status=REJECTED 均独立返回 rejection 原文及 remark 原文，明细状态REJECTED，DB两列独立。原权限/校验/回滚/并发/查询测试全部保持通过|
|数据库迁移/清理|通过|开发库迁移前备份 `.local/pre-fix-v5-v6.sql`（21141字节，15表、9 INSERT、Dump completed）；开发库 V1–V6 全 success，业务表订单/明细/日志/交割/差错/范围均0、基金9；隔离 test 库 V6 且业务表0/用户0/基金0；全新验收库一次应用6迁移到v6，验收后DROP|
|前端构建|通过|`frontend> npm.cmd run build`：vue-tsc无错误、1681 modules transformed、Vite成功，生成更新后的列表/详情资源|
|双角色 Chrome|通过|最终后端jar+全新隔离库+Vite dev，Chrome159 1440×1000。投顾列表3行备注列可见无交易员按钮；A(103申购F07 10000，库中F07改为3.0000/2026-12-21)详情仍显示参考净值2.3456/日期2026-12-18且不出现新值；C(模拟旧历史date NULL)明细日期显示“未知”；交易员jy实际在提示框输入原因并点击确认驳回B，提示已处理·已驳回，行显示已驳回/原备注/驳回原因原文；投顾重新登录刷新后列表与详情均显示该原文，详情驳回原因/备注独立两行，明细与终态已驳回，操作日志有trader已驳回。无应用API非2xx/JS异常，仅Vite favicon404噪音。截图本机忽略 `.local/phase3-fix-*.png`|

未验证/待协作：未与 B/C 直接通信，只核对远程提交并写入契约/集成建议；B/C 分支未合并，本分支未执行三方联调。**B 远程 V3 手动作业迁移与 A 已执行 V3 冲突**，需先审 A 再让 B 重编号（I16）；**C 仍用旧 Funds 并断言6只基金**，应由 C 接入公共 FundQueryService/9只并复测（I17）；执行复核与基金状态更新的极端并发未单独压测（I18）。仅功能/构建验证，非容量压测或生产验收。未直接推 develop/main、未经授权不合并 PR；本轮功能提交与 PR 状态见交付汇报。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3 调仓交易单创建与联调 · 自测报告（2026-12-22，待审查）

仅记录实际执行结果；A 单分支与隔离副本模拟分开，均不等于 develop 已联调或负责人验收。完整 T01–T09 请求/返回/数据库断言见 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)。

|范围|实际结论|执行及证据|
|---|---|---|
|A 后端全量（官方脚本）|通过|重置隔离 `jinweilan_test` 空库后仓库根执行 `.\scripts\test-backend.ps1`，退出码0；Flyway V1–V6全部成功；`Tests run: 51, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。含新增 Phase3PlanOrderIntegrationTest 4、Phase3PlanAtomicityTest 1，TradeOrderConcurrencyTest 由3增至4、TradePlanScopeApiTest 补401/403；其余2+5+5+5+4+4+3+4+1+5+5+1+2分布见日志|
|T01 标准组合计划/重放/范围|通过 A|真实隔离 MySQL无测试事务：101/104各一单、计划1/范围2/明细3/日志2；总额2500/4500、快照1.2356/2026-12-18/2023.3085；同requestId返回原IDs计数不变；追加102/103均409且无新行；现金持仓前后相同|
|T02 B 手动路径|通过（仅隔离副本模拟）|合并 B685bc97 临时副本真实 `WorkflowTest.manualPortfolioChange`、`staleManualPreview` 通过；预览只选101/104、确认/重放同IDs、金额与B分配一致；A单分支无B手动代码，不记A单独通过|
|T03 单户102/103建仓/错配|通过 A；C模拟合并回归|t03真实库：102 REBALANCE/ACCOUNT_REBALANCE/6500/3明细；103 OPEN/source OPEN/plan关联/10000/3条SUBSCRIBE；各自重放同ID；错误账户/组合400无残留；现金持仓不变。模拟合并C AccountRebalanceTest2+并发4通过|
|T04 同账户并发|通过 A；C并发模拟通过|TradeOrderConcurrencyTest 4项真实线程独立连接：同键同内容→原单同ID一新一重放；同键异内容→一成功一409幂等，仅1单/明细/日志；不同键→一成功一409待处理，仅1单；跨账户同键→两单。C并发4项在模拟合并通过|
|T05 同计划跨账户失败原子性|通过 A|Phase3PlanAtomicityTest真实MySQL writer spy第二户抛异常：第一户已写后整体回滚，plan/范围/order/item/log/settlement/correction均0；重试成功plan1/范围2/订单2/明细3/日志2，重放同IDs不新增|
|T06 基金限制/正常方向|通过 A|FundTradeRestrictionIntegrationTest5项全保留通过；F07正常申购执行/暂停赎回拒绝，F08/F09拒绝，制单后状态变化执行回滚保持PENDING；本轮T01/T03创建前后现金持仓全同、无settlement|
|T07 驳回后重放/新键追加/新计划|通过 A|t07真实库：两单驳回后同key重放原REJECTED IDs、0 PENDING、无新行；新key原计划101 409不可追加；新requestId新计划2张新PENDING、plan2/范围4/订单4/明细6，重放稳定|
|T08 权限/双角色页面/历史快照|通过 A|TradePlanScopeApiTest匿名401/投顾角色trader403/advisor200+重放；TradeOrderApiTest双角色；Chrome159真实UI投顾提交计划#1/#2、数据库行与前端源/类型/总额/明细一致；F01改3.0000/2026-12-21后投顾刷新重开、交易员登录列表/详情仍1.2356/2026-12-18；无应用API非2xx/JS异常|
|T09 D差错/决策/执行前复核回归|通过 A|WorkflowTest2、TradeOrderApiTest decision兼容、FundTradeRestrictionIntegrationTest执行前F01/F02状态变化与F06失败不误标/恢复重发全部通过；D文件未改、创建不调网关不改持仓|
|前端官方构建|通过|`frontend> npm.cmd ci --no-audit --no-fund` 退出0；`npm.cmd run build` 退出0，vue-tsc无错、1681 modules、Vite成功；Phase3未改前端源码|
|跨分支隔离副本后端|通过（模拟）|detached worktree=be3d99e+A工作树；合并B685bc97→临时提交caeafa5，合并C f8df1a3→临时提交`2bdcf84`；B V3 manual仅副本改V7；`mvnw.cmd verify`在隔离库V1→V7后59通过0失败错误跳过（A51+B新增2+C6）；副本已清理，不属真实develop联调|
|跨分支隔离副本前端|通过（模拟）|副本 npm ci + npm run build退出0，1687 modules transformed含B新页面与A订单页面；未在副本做浏览器验收|
|数据库/清理|通过|A最终开发库V6业务表0、基金9；最终隔离test库V6业务表/用户0；全新验收库V1–V6+Chrome后已DROP；临时Chrome/Vite/验收后端停止、临时worktree移除；未对开发库写业务验收；Phase3无新迁移|

未验证/未宣称：PR #2 仍开放，本轮按指令未 commit/push/创建 PR/合并，因此 Phase3 改动只在本机工作区（HEAD仍be3d99e）；develop 没有 A V3–V6，B/C 真实合入后的联调尚未发生，T02及跨分支59项仅为副本模拟。B 真实 V3 重号尚未在 B 分支修复、C 旧 Funds 接入仍待其完成；若已有库单独执行过 B V3 冲突版本需另行兼容/备份评审。多实例/高并发容量压测、真实交易、Phase4 状态机/异步/独立赎回/费用/净值成交均不在本轮。Flyway I06兼容提示仍存在。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## 2026-12-22 同步 develop 2c7062c

在独立工作区和专用 MySQL 8.4 库执行 Maven verify，51 项通过，失败、错误及跳过均为 0。前端 npm ci、npm run build 通过。合并账户调仓与公共制单测试清理顺序，覆盖账户并发请求和幂等回归。公共基金查询服务已随 develop 引入，账户侧旧查询的替换仍由成员 C 负责。 本次仅验证本分支与 develop 的组合，未运行浏览器人工回归或四分支联合验收。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:57:59 +08:00

## 2026-12-22 账户调仓 P3 接入公共基金查询

在已同步 `develop` `2c7062c` 的 `feature/account-rebalance`（合并提交 `c8b83a3`）上，账户持仓查询改用 `FundQueryService.listByCodes`，删除账户侧旧 `Fund`/`Funds`，`AccountRebalanceTest` 改按 F01/F02/F05 校验且不依赖基金数量；未改接口、Flyway 迁移和前端。

|范围|实际结论|实际执行及证据|
|---|---|---|
|后端全量|通过|独立 MySQL 8.4.10 隔离库 `jinweilan_test`（V6），`mvn --batch-mode -Dmaven.repo.local=E:\学习\软件实训\.m2-repo -DargLine=-Djdk.attach.allowAttachSelf=true verify`：**51 通过，0 失败/错误/跳过，BUILD SUCCESS**；含 `AccountRebalanceTest` 2 项、`AccountRebalanceConcurrencyTest` 4 项及 A 侧既有用例|
|账户并发/清理|通过|并发 4 项在本次全量通过（同账户不同请求、同请求幂等、不同账户不阻塞、冲突无残留）；测试后隔离库 `trade_order`、`trade_item`、`rebalance_plan`、`rebalance_plan_account`、`holding`、`wealth_account`、`fund` 均为 0，待处理交易单最终为 0|
|未验证|未执行|本次未重跑前端构建、浏览器页面回归与跨成员联合验收；并发结论为隔离库正确性回归，非容量压测|

详见 [P3 日志](../development/logs/account-rebalance/2026-12-22-fund-query-integration.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:05:09 +08:00

## Phase 3 同步 develop（87b7d67）

PR #3 合入后的账户调仓代码已合并到 A 功能分支。仅三份公共进度、任务、测试文档存在文本冲突，已保留双方记录。合并后专用隔离 MySQL 8.4 库执行 Maven verify，57 项测试全部通过（0 失败、0 错误、0 跳过），前端 npm run build 通过。本次未重新执行浏览器人工回归，B/D 分支的联合验收仍待进行。阶段状态为待 PR 审查。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:06:16 +08:00

## PR #4 制单与交易执行并发死锁修复 · 复测报告（2026-12-22，待复审）

审查版本 `b0c7567`，基线 `develop@87b7d67`；仅 A 订单/决策共享衔接和回归测试，无前端/迁移改动。完整证据、HTTP 请求响应、代码位置与剩余风险见 [死锁修复日志](../development/logs/trade-order/2026-12-22-pr4-deadlock-fix.md)。

|项目|实际结果|
|---|---|
|全量后端 `.\scripts\test-backend.ps1`（内部 Maven verify）|退出0，**Tests run: 70, Failures: 0, Errors: 0, Skipped: 0，BUILD SUCCESS**；隔离 MySQL `jinweilan_test` V6，无开发库业务验收写入|
|新增 `TradeOrderDeadlockRegressionTest`|两方向各 `@RepeatedTest(5)` 共10通过；真实 MySQL/独立外部锁连接/真实服务与网关，仅有线程到达账户锁的观察屏障。未修复源码同用例：P-first 5次全部失败（P业务409，T `CannotAcquireLockException`/MySQL Deadlock），T-first 5次通过；修复后10/10通过，两方向各连续5次无死锁/锁超时|
|新增 `TradeOrderDecisionConcurrencyTest`|3通过：两线程同单 SUCCESS 只一胜者、网关 submit/query各1、交割/日志/资产一次；下单/驳回竞争仅一终态，按胜者核对网关0或1次、无重复交割；不同账户103/102并发均成功、网关2次、各记自身资产。计数包装真实 `TeachingGateway`，不是 mock 回执|
|真实 HTTP 修复前|`jinweilan_pr4_fix` 新库、旧 jar、投顾/交易员真实登录、独立连接持账户101锁、实际首单ID=1：P先排队新计划→409/40900“账户 101 有待处理交易单”；T执行→500/50000；服务日志 MySQL Deadlock / `CannotAcquireLockException`；DB计划1/原单PENDING/交割0/日志仅CREATE/持仓2000,6000,2000|
|真实 HTTP 修复后|同脚本新库：P-first 5轮（实际ID2..6）P全409/40900“账户 101 有待处理交易单”、T全200/0/SUCCESS；T-first 5轮（ID7..11）P全409/40900“没有匹配且需要调整的账户”、T全200/0/SUCCESS。10轮DB均计划1/原单SUCCESS/明细SUCCESS/交割1 SUCCESS2500.00/日志CREATE+SUCCESS/持仓4500,3500,2000/现金0；服务日志死锁/锁超时/ERROR/Exception命中0；验收后停服务并DROP验收库|
|原有回归|同账户并发制单4、计划范围/重放4+1、两户写入失败原子回滚1、基金暂停/停用/驳回/恢复5、既有工作流2、旧差错重发/执行等全部保留并随最终70项通过；未删除并发断言、未降级为跳过|
|前端/未验证|无前端源码改动，本次未重跑 npm ci/build/浏览器；PR #4 原版记录保留。未验证真实外部网关/异步/高并发容量；外层 RR 包裹决策的未来调用方需先锁后读，D `Corrections.resend` 首轮联合锁定在账户锁之前的既有路径未改，留待 D/A 后续审查|

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:32:07 +08:00

## 2026-12-23 账户调仓 Phase 3 自测

范围：持仓对比、单户调仓预览与校验、专用账户调仓页面。执行：成员 C 自测，待页面人工验收和 PR 审查。

|范围|实际结论|实际执行及证据|
|---|---|---|
|后端编译|通过|Maven `test-compile` 成功（78 个主源文件、20 个测试源文件）|
|隔离库|通过|临时英文路径启动独立 MySQL 8.4.10 空库 `jinweilan_test`，专用 `jinweilan_test` 用户；Flyway 首次应用 6 个迁移到 V6|
|后端全量|通过|Maven `verify` BUILD SUCCESS，**Tests run: 75, Failures: 0, Errors: 0, Skipped: 0**；含新增 `AccountRebalancePreviewTest` 5 项（102 调仓预览、103 现金建仓、待处理单阻止制单、基金暂停申购与权重和错误、缺失账户冲突），及 `AccountRebalanceTest` 2 项、`AccountRebalanceConcurrencyTest` 4 项和既有回归|
|测试清理|通过|测试后隔离库 `trade_order`、`trade_item`、`rebalance_plan`、`rebalance_plan_account`、`fund`、`holding`、`wealth_account` 计数均为 0|
|前端|通过|`npm ci --no-audit --no-fund --ignore-scripts` 退出 0（102 个包）；`npm run build` 退出 0（vue-tsc 无错误，Vite 7.3.2 构建成功）|
|未验证|未执行|未执行浏览器人工页面回归、跨成员联合联调和容量压测；本次无新增迁移、未改 `Allocation`/`Plans`/`Orders` 与 `POST /api/plans` 契约|

详细改动与证据见 [Phase 3 日志](../development/logs/account-rebalance/2026-12-23-phase3.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:39:19 +08:00

## 2026-12-23 账户调仓 Phase 4 自测

范围：账户调仓页面交易单状态反馈、制单到交易员决策的真实 HTTP 联调、计划创建与实际持仓不变验证。执行：成员 C 自测。

|范围|实际结论|实际执行及证据|
|---|---|---|
|隔离库|通过|临时英文路径启动独立 MySQL 8.4.10，空库 `jinweilan_test`、专用用户，连接 `jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC`；Flyway 应用 6 个迁移到 V6|
|后端全量|通过|Maven `verify` BUILD SUCCESS，**Tests run: 77, Failures: 0, Errors: 0, Skipped: 0**；含新增 `AccountRebalancePhase4IntegrationTest` 2 项（制单→状态查询→SUCCESS 单次交割、驳回/FAIL 不改持仓且释放账户），及 `AccountRebalancePreviewTest` 5 项、`AccountRebalanceTest` 2 项、`AccountRebalanceConcurrencyTest` 4 项和既有回归|
|测试清理|通过|测试后隔离库 `trade_order`、`trade_item`、`rebalance_plan`、`fund`、`holding`、`wealth_account`、`settlement` 计数均为 0|
|前端|通过|`npm run build` 退出 0（vue-tsc 无错误，Vite 7.3.2 构建成功）；页面新增每 5 秒待处理状态自动刷新|
|未验证|未执行|未执行浏览器人工页面回归、与 A Phase 4/5 合并后的跨成员联调及容量压测；本次无新增迁移，未改 `POST /api/plans`、`/api/orders` 契约|

详细改动与证据见 [Phase 4 日志](../development/logs/account-rebalance/2026-12-23-phase4.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:51:48 +08:00

## 2026-12-23 账户调仓 Phase 5 自测

范围：唯一记账契约下的持仓更新与重复回执回归验证、A Phase 5 记账路径临时副本联调验证。执行：成员 C 自测。

|范围|实际结论|实际执行及证据|
|---|---|---|
|隔离库|通过|独立 MySQL 8.4.10（`E:\dsh-mysql\mysql-8.4.10-winx64`，数据目录 `E:\dsh-mysql\data`），专用用户 `jinweilan_test`；空库 `jinweilan_test` 按服务器默认 `utf8mb4_0900_ai_ci` 创建，Flyway 应用 6 个迁移到 V6|
|新增 C 侧回归|通过|`AccountRebalancePhase5PostingTest` 4 项通过：SUCCESS 决策只记账一次且重复决策 409 不改资产、PARTIAL 仅成功明细记账且重放 409、并发重复决策仅一胜且 409、重复交割回执行触发唯一约束且资产不变|
|后端全量（当前分支）|通过|Maven `verify` BUILD SUCCESS，**Tests run: 81, Failures: 0, Errors: 0, Skipped: 0**（含新增 4 项及既有账户调仓/交易单回归）|
|跨分支临时副本|通过|仓库外复制 A `feature/trade-order@2a93b32` 快照到 `E:\dsh-trade-order-p5`，只新增本测试；重置隔离库后 Maven `verify` BUILD SUCCESS，**Tests run: 126, Failures: 0, Errors: 0, Skipped: 0**，覆盖 A `Decisions → SettlementReceipts.ingest → Positions.transfer` 路径；A/D 尚未合入 `develop`|
|测试清理|通过|验证后隔离库 `trade_order`、`trade_item`、`rebalance_plan`、`settlement`、`holding`、`wealth_account`、`fund`、`portfolio`、`operation_log` 计数均为 0|
|前端|通过（未改前端）|`npm run build` 退出 0（vue-tsc 无错误，Vite 7.3.2 构建成功）；本次无前端源码改动|
|未验证|未执行|浏览器人工页面回归、容量压测、A/D 合入 `develop` 后的完整联调；当前分支仍使用已合入的旧决策契约|

详细改动与证据见 [Phase 5 日志](../development/logs/account-rebalance/2026-12-23-phase5.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:02:13 +08:00

## 2026-12-23 账户调仓 Phase 6 自测

范围：账户调仓边界缺陷修复与资金不足、持仓异常、精度、权限、只读回归测试。执行：成员 C 自测。

|范围|实际结论|实际执行及证据|
|---|---|---|
|隔离库|通过|独立 MySQL 8.4.10（工作区 `.local/mysql-c` 经英文 junction 启动，隔离库 `jinweilan_test`，测试账号 `jinweilan_test`）；Flyway 应用 6 个迁移到 V6，排序规则 `utf8mb4_0900_ai_ci`|
|新增单元测试|通过|`AccountRebalancePreviewServiceUnitTest` 4 项：基金缺失与净值异常、现金/持仓不足、金额/份额精度与上限、超过 200 条明细|
|新增集成回归|通过|`AccountRebalancePhase6Test` 6 项：无差异/零资产、资金不足与持仓异常的事务回滚及重试、精度与尾差、基金限制与金额上限、预览只读与角色权限|
|后端全量|通过|Maven `verify` BUILD SUCCESS，**Tests run: 91, Failures: 0, Errors: 0, Skipped: 0**；首次运行 1 项因 JSON 浮点断言的 scale 丢失失败，修正测试为直接校验服务返回值后全绿|
|测试清理|通过|验证后隔离库 `trade_order`、`trade_item`、`rebalance_plan`、`rebalance_plan_account`、`settlement`、`holding`、`wealth_account`、`fund`、`portfolio`、`operation_log` 计数均为 0|
|前端|通过（未改前端）|`npm run build` 退出 0（vue-tsc 无错误，Vite 7.3.2 构建成功）；本次无前端源码改动|
|未验证|未执行|浏览器人工页面回归、容量压测、A/D Phase 4/5 合并入 `develop` 后的跨成员完整联调；当前分支仍使用已合入的交易单/决策契约|

详细改动与证据见 [Phase 6 日志](../development/logs/account-rebalance/2026-12-23-phase6.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:15:33 +08:00

## 2026-12-23 账户调仓 Phase 7 页面与文档自测

范围：账户调仓页面完善、账户建仓历史/待处理提示缺陷修复、浏览器自动化与窄屏回归、阶段文档与个人报告。执行：成员 C 自测。

|范围|实际结论|实际执行及证据|
|---|---|---|
|隔离库后端全量|通过|独立 MySQL 8.4.10（工作区 `.local/mysql-c`，经临时英文 junction 启动），隔离库 `jinweilan_test`、账号 `jinweilan_test`；Maven `verify` BUILD SUCCESS，**Tests run: 91, Failures: 0, Errors: 0, Skipped: 0**；本轮未改后端源码|
|测试后清理|通过|验证后隔离库 `fund`、`wealth_account`、`holding`、`trade_order`、`trade_item`、`rebalance_plan`、`settlement`、`sys_user` 等业务表计数均为 0；已停止 MySQL/后端/静态服务并删除临时 junction 与 Edge 配置目录|
|前端构建|通过|`npm run build` 退出 0（`vue-tsc --noEmit` 无错，Vite 7.3.2 构建约 7.26s）；本次修改 `frontend/src/views/account/AccountRebalance.vue` 与 `frontend/src/api/account-rebalance.ts`|
|浏览器自动化|通过|本机 Edge headless + CDP 对构建产物（`127.0.0.1:4173`，`/api` 代理至隔离库后端 8081）执行 `.local/p7-browser-check.mjs`，10/10 通过：投顾登录、103 预览可制单、确认建单后待处理 1 笔、390×844 无页面横向溢出/两列指标/工具区纵向/按钮满宽、交易员登录、交易员无确认入口、无控制台与网络错误；报告 `.local/p7-browser-report.json`（忽略目录）|
|缺陷修复验证|通过|根因：账户建仓订单公共 `source_type=OPEN`，原按 `sourceType=ACCOUNT_REBALANCE` 查询拉不到历史；改为按 `accountId` 拉取订单，页面历史筛选 `ACCOUNT_REBALANCE`/`OPEN`，待处理计数使用全部 `PENDING`。修复后自动化确认历史出现 `/trade-order/196`、待处理提示 1 笔且投顾确认按钮禁用|
|截图证据|已留存|`docs/testing/evidence/account-rebalance-phase7-desktop.png`（1440×1000，待处理单与历史入口）、`docs/testing/evidence/account-rebalance-phase7-mobile.png`（390 CSS px，设备缩放 2）；已人工查看截图内容|
|未验证|未执行|A/D Phase 4/5 合入 `develop` 后的跨成员合并态联调；容量压测；正式人工验收（自动化浏览器检查不等于完整人工页面验收）|

详细改动与证据见 [Phase 7 日志](../development/logs/account-rebalance/2026-12-23-phase7.md) 与 [个人报告](../development/account-rebalance-personal-report.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:28:00 +08:00
