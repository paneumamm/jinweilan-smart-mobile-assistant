# 总体架构

Windows 开发环境，浏览器与 Java 模块化单体分开构建。单一进程降低部署成本，保留本地事务边界。页面只负责展示与输入，Controller 校验协议，Service 编排事务，Mapper 访问所属表。目录与依赖见 MODULES.md。

```mermaid
flowchart LR
 UI[Vue 管理端] -->|Axios /api| V[Vite 开发代理]
 V --> S[Spring Security]
 S --> C[MVC 健康检查]
 C --> D[(MySQL)]
 F[Flyway] --> D
 S -->|JWT| M[调仓、制单、交割与差错服务]
 M -->|JdbcTemplate| D
 M -->|TradingGateway| T[进程内教学网关]
```

业务服务使用 JdbcTemplate 和 Spring 事务，MyBatis-Plus 依赖保留，尚无业务 Mapper。生产部署需同源反代，关闭接口文档。禁止跨模块直接访问 Mapper、前端金额运算、真实交易、微服务及消息中间件。

## 版本与目录

- backend/src/main/java/com/jinweilan/trade 下 common 管响应与异常，security 管访问策略，modules 为业务包，integration/trading 定义模拟边界。resources 放 profiles 和 db/migration，src/test 为 MVC 切片。
- Java 21，Maven 3.9.11，Boot 3.5.12 管理 MVC 6.2.17、Security 6.5.9（含 JWT 依赖）、Hibernate Validator 8.0.3.Final、Flyway 11.7.2、Connector/J 9.6.0、SLF4J 2.0.17、Logback 1.5.32、JUnit 5.12.2、Mockito 5.17.0。MyBatis-Plus 3.5.12，SpringDoc 2.8.16，MySQL 8.4.10 实测。
- frontend/src 中 App.vue 管布局，router 管入口，views 管页面，api 和 stores 管通信与状态，assets 放样式。Vue 3.5.30、TypeScript 5.9.3、Vite 7.3.2、Element Plus 2.13.5、Vue Router 4.6.4、Pinia 3.0.4、Axios 1.15.2。图表按需再加。
- 根目录 scripts 为启动工具，database 为建库指南，docs 为交付记录。依赖版本以 pom.xml 和 package-lock.json 为准。使用 [Apache Maven Wrapper](https://github.com/apache/maven-wrapper) 3.3.4（Apache-2.0）生成 backend/mvnw、mvnw.cmd 和 .mvn 配置，仅用于引导构建。无复制第三方交易业务代码。

## Phase 1

[初始设计](PHASE1_DESIGN.md) 定义权限、状态及试行规则。security/LoginController 登录，system/controller/Workspace 聚合教学数据，TradeController 仅校验和转发写请求。浏览器以 api/trade.ts 管登录态和请求，views/Trading.vue 按五条路由展示不同操作。登录态在页面内存中，健康状态由 Pinia 管理。日志及交割查询为小数据量全量快照，后续拆分分页。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 集成边界

A 维护架构和交易单，负责 develop 联调。B、C 分别负责组合和单户入口，共用计划服务。D 维护交割与差错。共享控制器、快照查询和 Trading.vue 的改动按[协作规范](../development/COLLABORATION.md)协调。分支划分不改变单体部署方式。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

## Phase 2 基础数据与交易单分层

2026-12-21 在既有模块化单体上增量补齐公共基础能力，不另建工程、不引入 Docker/微服务/消息中间件。`fund` 与 `order` 新增 entity/mapper/dto/vo/enums/service/controller 分层：基金与交易单的新数据访问使用 MyBatis-Plus Mapper，交易单分页联表使用 `resources/mapper/order/TradeOrderQueryMapper.xml`；其他既有模块继续使用 JdbcTemplate + Spring 事务，两者共享同一数据源、事务管理器与表。

- 公共服务：`fund/service/FundQueryService` 提供基金只读查询；`order/service/TradeOrderCommandService` 负责待处理交易单创建，`TradeOrderQueryService` 负责 ID/编号/分页查询。模块内部优先以 Java Service 协作，HTTP 仅增加 `POST/GET /api/orders`、`GET /api/orders/{id}` 供列表、详情和最小联调使用，不替代内部契约。
- 写入边界：`TradeOrderCommandServiceImpl.createOrder` 在单个 `READ_COMMITTED` Spring 事务中完成账户行锁、幂等、来源/基金校验、主表/明细插入与 CREATE 日志，失败整体回滚；`TradeOrderWriter` 只负责持久化并加入调用方事务。`Orders` 保留为 Phase 1 `Plans/Corrections/Decisions` 的适配层，不改变调仓算法或网关。
- 读写分离：创建只落 `PENDING` 申请；交割、持仓、模拟网关和终态仍由 Phase 1 既有 `Decisions`/`Positions`/`TeachingGateway` 处理。`Decisions` 在既有事务中同步明细状态，`Corrections` 调用 `createCorrection` 保留失败交割来源。
- 时间与精度：新 API 使用 `Instant`（ISO-8601 UTC）读写 `TIMESTAMP(6)`；Hikari 连接初始化 `SET time_zone = '+00:00'` 与连接串 `connectionTimeZone=UTC` 对齐，避免 JDBC 时间偏移。金额、净值、份额、权重分别使用 BigDecimal 与 DECIMAL，公共规范见 [DATABASE.md](DATABASE.md)。
- 前端：`/trade-order` 使用独立 `TradeOrderList.vue`，`/trade-order/:id(\\d+)` 使用 `TradeOrderDetail.vue`，其余四条业务路由继续共用 `Trading.vue`；`App.vue` 将详情路径归并到交易单标签。详见 [Phase 2 独立日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md)。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复：统一交易政策与计划范围（2026-12-22）

- 基金交易限制收敛到 `order/service/FundTradeValidator`：公共命令、旧 `Orders.createInternal` 与 `settlement/Decisions` 执行前复核共用，不在各入口复制规则。创建失败整笔回滚；执行复核在锁单/锁账户后、网关受理前，失败保留待处理且不产生持仓/交割变化。组件只依赖公共 `FundQueryService` 与 `order.Leg`，未新增跨模块 Mapper 访问。
- `rebalance_plan_account` 是 A 协调的计划账户范围快照，由所有计划制单共用的 `Orders.createInternal` 在订单事务内登记；`TradeOrderCommandServiceImpl.resolveSource` 用其限制公共创建只引用原计划账户。B/C 的算法、D 的网关/交割策略未变；A 未修改 B/C 分支。
- `V6` 使 `trade_item` 同时保存参考净值及对应日期快照，查询只读明细；历史未知日期为 null，由前端显示未知。`rejection` 与 `remark` 在表、VO、接口、页面全链路独立。详细与跨成员事项见 [审查修复日志](../development/logs/trade-order/2026-12-22-review-fixes.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3：订单模块成为计划制单统一落库边界（2026-12-22，待审查）

- 新增 `TradeOrderAssembler` 作为创建装配唯一核心；公共单笔、计划批次、旧 `Orders` 适配共享金额/基金/参考净值日期/四位份额/幂等指纹/实体构造，`TradeOrderWriter` 继续唯一持久化主表/明细/CREATE 日志。旧入口 `Orders.create/createCorrection` 签名和返回值保留。
- 新增受限 Java `TradeOrderCommandService.createPlanOrders(CreatePlanOrdersRequest)`：B/C 的计划流程仍拥有匹配/预览/分配与账户锁，传入已确定账户/明细；订单模块原子写计划、实际账户范围、整批订单/明细/日志。`Plans.create` 保留选择算法和 API 返回，只委托新服务落库，解决首次制单范围先后依赖及外层隔离不覆盖问题（锁定读/升序账户锁）。普通 HTTP `/api/orders` 不可登记范围、通用 HTTP 仍拒 CORRECTION；D 差错/执行链不变。
- 隔离副本模拟合并 B/C 后测试通过不等于 develop 已联调；B V3 迁移冲突/重编号与 C 旧 Funds 清理分别由负责人/B/C 协调，详见 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## PR #4 并发锁协议补充（2026-12-22，待复审）

- 跨模块共享数据库事务遵循**财富账户行锁先于待处理交易单/计划相关锁**。创建：账户（计划批次按ID升序）→计划（如有）→幂等/PENDING订单锁定读→写。执行 `POST /api/orders/{id}/decision`：`Orders.findAccountId` 无锁定位→`accounts.lock("ACCOUNT")`→`Orders.lock` 锁定读复核PENDING→当前基金/网关/交割/持仓/终态/日志同一事务。禁止再出现“先订单锁、后账户锁”。
- 决策入口 `Decisions.decide` 为实际最外层 READ_COMMITTED（Controller 非事务）；ACCOUNT计划POST外层是C `AccountRebalances`默认RR，其既有先锁账户后普通读仍有效，不能把Plans内层RC当成覆盖。共享接口仅 `Orders` 增加只读 `findAccountId`，其余调用/D不变；更细见 [死锁修复日志](../development/logs/trade-order/2026-12-22-pr4-deadlock-fix.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

## Phase 4 执行编排与页面边界（2026-12-22，待审查）

- 交易员决策仍由 `TradeController→settlement.Decisions` 共享编排：定位只读→账户行锁→订单PENDING锁定读（PR4）→请求/状态/数量/当前基金复核→同步网关→回执归一校验→逐笔交割/明细/持仓→`OrderStatePolicy`汇总→`Orders.finish`条件主单+审计，全部最外层RC同一事务。订单模块持有唯一状态转换/汇总/终态规则，不访问其他模块Mapper；回执校验/写入编排保留在共享Decisions，B/C制单路径不改。
- A工作区通过`Orders.recordItemResult`兼容D最新SettlementReceipts逐笔状态回写；D服务在真实develop尚未合入，A不宣称D正式联调。D合并需保持账户→订单锁序、统一新单/终态日志/明细状态口径，实际入口由负责人审查。详见[Phase4日志](../development/logs/trade-order/2026-12-22-phase-4-trade-order.md)。
- 查询读模型增加订单明细数/可靠失败原因；历史独立`GET /api/orders/{id}/logs`服务端按订单分页，旧workspace保留。前端仅增量共用决策组件与列表/详情，不重做导航/样式/权限模型。

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00

## Phase 5 交割/差错统一编排（2026-12-23，待审查）

- A `Decisions` 成为纯HTTP决策编排/状态前置校验，最外层RC、账户→订单锁/网关位置保持；网关回执交给D `SettlementReceipts.ingest` 唯一完成幂等/冲突校验、交割入库、明细终态、成功腿Positions.transfer与汇总；`Orders.finish`仍唯一主单终态+审计，A不再直接写settlement/item_status/positions。
- D直接入口也统一账户→订单锁。唯一记账责任：D回执服务触发持仓划转（现金申购调用C Accounts.debit，基金转换更新holding），A决定/审计不重复记账，C算法/账户数据不被改写。失败/重发/查询页面来自D本地合并，权限在Security取并集。
- 真实HTTP 103失败→重发F06→新单SUCCESS与Chrome页面证据见 [Phase5日志](../development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。本次本地合并未提交/推送/合develop；未宣称Phase6/7或外部真实网关。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00
