# 金微蓝协作入口

东北大学软件学院实训。仅做教学交易管理，禁止接真实交易系统或导入真实凭据与账户。当前为 Phase 1，规则以 docs/architecture/PHASE1_DESIGN.md 的教学假设为准。

1. 开始前检查 git status -sb、git branch、git remote -v 和未提交差异。读本文件，再依次读 docs/architecture/ARCHITECTURE.md、MODULES.md、docs/development/PROGRESS.md、TASKS.md。
2. 按需读 docs/requirements/REQUIREMENTS.md、docs/architecture/DATABASE.md、docs/api/API_CONTRACT.md 和 docs/development 下的 ENVIRONMENT、ISSUES、DECISIONS。参考材料只读。
3. backend 为 Java 21、Spring Boot、MyBatis-Plus 和 MySQL 单体，frontend 为 Vue 3、TS、Vite。database 放初始化说明，scripts 放 PowerShell。组合与单户调仓负责计划，order 统一制单，settlement 管结果，correction 管替换，支撑模块各管自身数据。
4. 按需建 controller/service/mapper/entity/dto/vo。控制器校验输入，服务负责事务、状态和幂等。禁跨模块直接访问 Mapper。REST 统一响应，关键计算后端 BigDecimal。改公共契约先协商并同步文档。迁移仅新增 V数字__描述.sql，禁改已执行脚本。
5. 在功能分支小范围修改，不覆盖他人工作，勿擅自提交、推送或发布。合并前 backend 执行 .\mvnw.cmd verify，frontend 执行 npm.cmd ci 和 npm.cmd run build。接口变动复测联调。
6. 阶段结束更新进度、任务、问题与 docs/testing/TEST_REPORT.md，按 docs/development/COLLABORATION.md 将日志写入对应模块子目录。长期决策追加记录。未验证不得标为通过。
7. 修改或新增 Markdown 时保留历史，追加本次修改者签名及本地时间（含时区）。开发库禁止跑写入式自动化验收，测试使用隔离库。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 分支与资料

先查 [协作分工](docs/development/COLLABORATION.md) 和 docs/modules 下对应文档。A 管交易单与集成，B 管组合调仓，C 管账户调仓，D 管交割与差错。各自在指定 feature 分支工作，统一合入 develop 联调，稳定后再合入 main。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:42 +08:00
