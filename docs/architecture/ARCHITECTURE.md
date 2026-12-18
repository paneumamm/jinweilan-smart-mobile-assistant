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
