# 金微蓝交易管理系统

金微蓝是东北大学软件学院的教学实训项目，用于演示基金投顾业务从调仓制单到逐笔交割的过程。系统使用模拟账户、基金数据和交易结果。

## 主要功能

- **组合调仓**：按目标权重预览各账户的调整明细，并为符合条件的账户批量制单。
- **账户调仓**：查询单户持仓、比较目标配置并提交调仓或建仓计划。
- **交易单管理**：按账户、来源和状态查找交易单，查看明细和操作历史。交易员可以模拟执行或填写原因驳回。
- **交割单管理**：查询逐笔成交金额、失败原因及原始交易单。
- **差错处理**：投顾可为失败明细选择同类基金并发起重发，跟踪新单结果。

## 本地运行

1. 在 Windows 上准备 JDK 21、Node.js 24、npm 11 和 MySQL 8.x，按[快速启动说明](快速启动说明.txt)配置数据库。首次启动需要下载构建依赖。
2. 双击项目根目录的 [Start-Jinweilan.bat](Start-Jinweilan.bat)。前后端和数据库就绪后，脚本会打开[登录页](http://127.0.0.1:5173/login)。
3. 登录后可进入工作台。使用本机教学快捷登录配置时，投顾使用 `tg`，交易员使用 `jy`，教学口令为 `123456`。使用自建库时，登录凭据按[运行环境说明](docs/development/ENVIRONMENT.md)配置。

可以通过[健康检查](http://127.0.0.1:8080/api/health)确认数据库连接，通过 [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)查看接口。

## 技术与文档

前端采用 Vue 3、TypeScript、Vite 和 Element Plus，后端采用 Spring Boot、Spring Security、MyBatis-Plus 和 MySQL，使用 Flyway 管理数据库迁移。

| 目录 | 内容 |
| --- | --- |
| `frontend/` | 工作台、业务页面和 API 客户端 |
| `backend/` | 业务服务、REST API、数据库迁移及测试 |
| `database/` | 教学库初始化说明 |
| `scripts/` | 环境检查、启动及测试脚本 |
| `docs/` | [业务需求](docs/requirements/REQUIREMENTS.md)、[系统架构](docs/architecture/ARCHITECTURE.md)、[数据设计](docs/architecture/DATABASE.md)和[接口说明](docs/api/API_CONTRACT.md) |
