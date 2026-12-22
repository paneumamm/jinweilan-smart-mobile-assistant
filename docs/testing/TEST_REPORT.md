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

## 成员 D · Phase 2 验收 · 2026-12-21

|范围|结论|执行及证据|
|---|---|---|
|后端构建与测试|通过|JDK 21.0.13.1 + Maven 3.9.11 执行 `mvn verify`：BUILD SUCCESS；19 项测试全部通过，0 失败、0 错误、0 跳过（AllocationTest 2、HealthTest 5、ModuleQueryTest 9、QueryEndpointsTest 1、WorkflowTest 2）|
|查询接口集成|通过|`QueryEndpointsTest`：独立 `jinweilan_test` MySQL 8.4.10 空库经 Flyway 迁移，MockMvc 走通 104 部分成功 → 失败交割分页/详情 → 未重发筛选 → F06 替代候选 → POST 重发 → 重发历史/已重发筛选；未认证 401、非法分页 400、缺失差错 404 均符合预期|
|单元逻辑|通过|`ModuleQueryTest` 9 项：分页校验、空结果短路、详情 404、失败筛选状态映射、非法状态 400、替代基金仅对失败交割、替代候选排除来源与目标、重发状态映射|
|前端|通过|`npm ci --no-audit --no-fund` 安装 102 个包；`npm run build`（vue-tsc --noEmit && vite build）通过，产出 Settlement、Correction 独立页面构建物|
|数据|通过|无新增迁移；V2 结构直接复用，测试库 Flyway 迁移正常|

验证环境备注：本次使用临时隔离 MySQL 8.4.10（127.0.0.1:3306，`jinweilan_test`）运行集成测试，未连接或写入开发库；前端依赖安装与构建通过。未验证项：新页面的浏览器人工操作、日期范围筛选、生产部署及长期并发。阶段以 [Phase 2 开发日志](../development/logs/settlement-correction/2026-12-21-phase2.md) 为准。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:05:00 +08:00

> 合并处理签名：lcy13　|　修改时间：2026-12-21 09:06:20 +08:00

## 成员 D · Phase 3 联调测试数据与回执验收 · 2026-12-21

|范围|结论|执行及证据|
|---|---|---|
|测试数据|通过|新增 `backend/src/test/resources/phase3/receipt-fixtures.sql`，准备账户 901/902/903/904/905 与组合 9/10 的隔离夹具；测试事务结束回滚，不接触开发库|
|模拟回执|通过|`Phase3RebalanceContractTest` 覆盖 `SUCCESS`、`FAIL`、`PARTIAL`、`TIMEOUT`，核对 `SIM-<itemId>`、执行金额、失败原因与未入账行为|
|金额与失败交易|通过|1.01 元建仓分 0.50/0.51；组合调仓只选 902 并保留 201.01 元总值；903 部分成功 3500.00/失败 0.00；905 全失败 0.00 且持仓不变；失败交割可由交割与差错查询接口读到|
|异常与幂等|通过|未认证 401、角色不符 403、非法参数 400、权重合计非 1/待处理单冲突 409、同 requestId 重放返回同单；TIMEOUT 保持 PENDING 且不写交割|
|后端全量|通过|临时隔离 MySQL 8.4.10（`jinweilan_test`）执行 `mvn verify`：BUILD SUCCESS；27 项测试全部通过，0 失败、0 错误、0 跳过（新增 Phase3 8 项）|
|缺陷修复|通过|发现非法 `scenario` 枚举原先因 `HttpMessageNotReadableException` 返回 500；修改 `common/exception/ApiErrors` 映射为 400/40000 后复测通过；未改调仓算法|

验证环境备注：使用临时隔离 MySQL 8.4.10（127.0.0.1:3306，`jinweilan_test`），未连接或写入开发库；前端无改动。测试数据与回执约定见 [Phase 3 测试数据](PHASE3_TEST_DATA.md)，阶段以 [Phase 3 开发日志](../development/logs/settlement-correction/2026-12-21-phase3.md) 为准。未验证真实外部网关、异步回执/重复回报、生产部署及长期并发。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:33:39 +08:00

## 成员 D · Phase 4–7 回执适配与闭环验收 · 2026-12-21

|范围|结论|执行及证据|
|---|---|---|
|回执适配与幂等|通过|新增 `SettlementReceipts` 与 `SettlementItem`，`Decisions` 经网关查询后统一交割；`SettlementReceiptsTest` 8 项覆盖幂等重放、冲突、金额/原因校验、同批合并、缺项拒绝、部分成功和终态保护|
|契约与事务|通过|`Phase4ReceiptContractTest` 6 项（隔离 MySQL）：幂等重放与重复决策、缺项回滚后重试、非法/冲突回执、驳回单无交割、部分成功失败腿保留、再次失败多轮重发与历史保留|
|闭环回归|通过|全量 `mvn verify`：BUILD SUCCESS，41 项测试通过，0 失败、0 错误、0 跳过；详见 [Phase 4 日志](../development/logs/settlement-correction/2026-12-21-phase4.md) 与 [Phase 5–7 日志](../development/logs/settlement-correction/2026-12-21-phase5-7.md)|
|前端|通过|`npm run build`（vue-tsc --noEmit && vite build）通过；Settlement/Correction 页面完善类别筛选、重置按钮和提示文案|
|交付文档|通过|模块文档、进度、任务、问题、决策、测试报告与个人报告已更新/生成；未执行 git commit 或 push|
|未验证项|未验证|完整浏览器人工回归、真实外部网关、异步回执/冲正、长期并发及 I02/I03 待确认边界未纳入已通过证据|

验证环境备注：后端测试使用临时隔离 MySQL 8.4.10（127.0.0.1:3306，`jinweilan_test`），未连接或写入开发库；Mockito 运行使用本机临时目录和自附加参数；前端依赖安装与构建完成。个人报告输出为工作区根目录 `个人报告-刘城岳-交割与差错处理.docx`（由模板填写生成，格式与占位检查完成）。

> 修改者签名：lcy13　|　修改时间：2026-12-21 12:28:48 +08:00

## 代码复核与分页偏移缺陷修复复验 · 2026-12-22

|范围|结论|执行及证据|
|---|---|---|
|静态复核|发现并修复|交割与差错重发历史查询的 `OFFSET` 使用 `int` 乘法，`page=Integer.MAX_VALUE, size=100` 时溢出为负数；两处仓库统一改为 `(long)` 乘法|
|回归测试|通过|新增 `PaginationOffsetTest` 2 项，校验最大页码下交割与差错查询均传入 `214748364600L` 偏移量|
|后端全量|通过|使用隔离 MySQL 8.4.10（`jinweilan_test`）执行 `mvn verify`：BUILD SUCCESS，43 项测试通过，0 失败、0 错误、0 跳过；含 `PaginationOffsetTest` 2 项|
|前端构建|通过|`npm run build`（`vue-tsc --noEmit && vite build`）通过，1681 个模块完成构建|

验证环境备注：后端测试使用临时隔离 MySQL 8.4.10（127.0.0.1:3306，`jinweilan_test`），未连接或写入开发库；临时 MySQL 实例在验证后停止并清理。前端构建使用本机 Node/npm，未修改依赖锁文件。

> 修改者签名：lcy13　|　修改时间：2026-12-22 18:52:34 +08:00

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

## 2026-12-22 同步 develop 2c7062c

在独立工作区和专用 MySQL 8.4 库执行 Maven verify，79 项通过，失败、错误及跳过均为 0。前端 npm ci、npm run build 通过。D 的回执服务继续负责幂等入账。提交前复核申赎状态，新增回执同步更新明细状态，重发保留原交割编号。修正测试夹具缺失的来源计划，并断言部分成功时的明细和重发来源。 本次仅验证本分支与 develop 的组合，未运行浏览器人工回归或四分支联合验收。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:57:59 +08:00
