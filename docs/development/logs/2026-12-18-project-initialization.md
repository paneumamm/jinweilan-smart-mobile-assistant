# 开发记录 · Phase 0 基础架构搭建报告

- 日期 2026-12-18
- 任务 项目初始化与最小联调
- 模块 工程基础、前后端、数据库与协作
- 状态 DONE，仅限 Phase 0

## 一、本次完成内容

源目录为空，无 Git 仓库、远程或待保留修改。初始化 main 后切换 chore/phase-0，未提交、推送或发布。只读提取《五个子系统》第五项、白皮书第 58–61 页、需求规格和概要设计模板正文，参考客户端 PDF 开篇和个人报告部分正文。需求规格 .doc 实为 OOXML，按内部 XML 读取。未核对所有插图或旧版 Word 排版。

梳理 R1–R5，按投顾计划、交易员操作、后台回报区分职责。建立可验证的管理端、统一响应、校验、异常处理、日志、安全白名单与数据库版本控制。

## 二、新增及修改文件

根目录 README、AGENTS、环境样例、忽略规则和编辑配置。backend 含 Maven Wrapper、src/main、src/test，frontend 含锁文件、Vite 配置、页面和状态管理。database 提供建库说明，scripts 提供三个 PowerShell 工具，docs 分需求、架构、接口、开发及测试五组。

## 三、架构、接口或数据库变更

Corretto 21.0.13.1、Maven 3.9.11、Boot 3.5.12、MyBatis-Plus 3.5.12、Flyway 11.7.2、MySQL 8.4.10。Node 24.19.0、npm 11.17.0、Vue 3.5.30、TS 5.9.3、Vite 7.3.2。详见 [架构](../../architecture/ARCHITECTURE.md)。

两种调仓共享制单入口，交割存结果，差错引用失败项。TradingGateway 仅定义提交与查询。V1 建用户、角色和映射。其余实体及精度提案见 [数据库](../../architecture/DATABASE.md)。仅健康检查接通，JWT 认证、角色授权、业务服务和模拟引擎待开发。

## 四、测试与验证结果

1. backend 执行 .\mvnw.cmd -B -ntp verify，后续停止占用 JAR 的 Java 进程再执行 .\mvnw.cmd -o -B -ntp clean verify。均构建成功，5 项测试通过。
2. frontend 执行 npm.cmd install --no-audit --no-fund、npm.cmd run build 和 npm.cmd run dev。启动默认 5173，最终同环境通过 node node_modules/vite/bin/vite.js --port 5174 联调。
3. 临时便携 MySQL 绑定 127.0.0.1:13307，设置 DB_URL 和临时 DB_PASSWORD 后在根目录 java -jar backend/target/trade-0.1.0-SNAPSHOT.jar。SHOW TABLES 与 SELECT version, success FROM flyway_schema_history 确认 V1。
4. Invoke-WebRequest 实测 API、Swagger UI 及代理。无头 Chrome 点击五个业务入口与登录页，首页检测通过。完整结果见 [验收清单](../../testing/TEST_REPORT.md)。

## 五、遗留问题

首次下载受 DNS 隔离限制，改用允许联网的环境。MySQL 最初下载地址 404，换用 8.4.10。中文路径截断和沙箱间连接失败，通过英文临时目录及同一主机环境解决。Flyway 兼容提示及业务争议见 [问题台账](../ISSUES.md)。未安装常驻数据库，未更改系统默认 JDK。

## 六、下一步工作

日常启动先按 [环境指南](../ENVIRONMENT.md) 配置开发库与 DB_PASSWORD，分别运行 scripts/start-backend.ps1、scripts/start-frontend.ps1。建议先评审权限、状态、精度、重复回报与同类替换规则，再按 [任务清单](../TASKS.md) 推进。等待下一阶段指令。
