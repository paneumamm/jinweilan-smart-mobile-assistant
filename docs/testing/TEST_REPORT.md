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
