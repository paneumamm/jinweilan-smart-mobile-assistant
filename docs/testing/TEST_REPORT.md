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
