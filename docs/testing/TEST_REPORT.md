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
