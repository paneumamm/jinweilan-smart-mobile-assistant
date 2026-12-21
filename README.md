# 金微蓝 · 交易管理子系统

东北大学软件学院教学实训。Phase 1 已接通双角色登录、组合与单户调仓、交易员下单或驳回、模拟交割、差错重发及操作记录。只处理虚构账户。

## 快速启动（PowerShell）

在项目根目录使用 JDK 21、Node 24、npm 11、MySQL 8.x。已配置本机常驻库的用户直接执行下方命令，无需输入密码。其他机器先按 [环境指南](docs/development/ENVIRONMENT.md) 建库并设置连接变量。Maven Wrapper 首次运行需要网络。

```powershell
.\scripts\check-env.ps1
.\scripts\start-backend.ps1
```

第二个终端在根目录运行

```powershell
.\scripts\start-frontend.ps1
```

打开 [工作台](http://127.0.0.1:5173/)、[健康检查](http://127.0.0.1:8080/api/health)、[Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)。首页应显示可访问、已连接。Ctrl+C 分别停止前后端，MySQL 保持运行。已配置本机加密凭据时，可另开终端运行 ` .\scripts\mysql.ps1 ` 进入数据库。

参见 [详细环境](docs/development/ENVIRONMENT.md)、[协作指南](AGENTS.md)、[Phase 0 报告](docs/development/logs/2026-12-18-project-initialization.md)、[验收清单](docs/testing/TEST_REPORT.md)、[下一步](docs/development/TASKS.md)。

## 本机快速登录

使用项目默认启动脚本后，打开 [投顾登录](http://127.0.0.1:5173/login/advisor) 输入 tg 或 [交易员登录](http://127.0.0.1:5173/login/trader) 输入 jy，两者测试密码均为 123456。开发页自动填入，可直接点击登录系统。教学数据持久化，建议用两个标签页分别测试。简化账号限本机，勿将端口转发到公网。禁用方式见 [环境指南](docs/development/ENVIRONMENT.md)。

## Phase 1 演示

启动后在本机单独打开 PowerShell 执行 `.\scripts\show-demo.ps1` 查看随机教学密码。请勿截图或提交密码。账户 advisor 为投顾，trader 为交易员。打开两个浏览器标签分别登录，切换到另一标签后点刷新。页面刷新会清除登录令牌。

1. 使用投顾进入组合调仓，查看四户匹配和金额预览，生成计划。初始数据中 101 和 104 匹配。
2. 交易员进入交易单管理，选“首笔成功，其余失败”，对 104 模拟下单。查看逐笔交割。
3. 投顾进入差错处理，选择另一只混合类基金并重发。交易员选择全部成功并处理新单。投顾刷新追踪结果。
4. 账户调仓可选择 103 体验现金建仓。操作会持久化，第二次演示应按当前持仓选择账户。

[初始设计](docs/architecture/PHASE1_DESIGN.md) · [接口说明](docs/api/API_CONTRACT.md) · [阶段记录](docs/development/logs/2026-12-18-phase1.md)。本机全套后端测试运行 `.\scripts\test-backend.ps1`。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 团队开发

查看 [分工及分支操作](docs/development/COLLABORATION.md)、[模块索引](docs/architecture/MODULES.md) 和 [当前任务](docs/development/TASKS.md)。四条功能分支汇入 develop，main 保存稳定版本。各模块设计位于 docs/modules，阶段记录按模块存入 docs/development/logs。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00
