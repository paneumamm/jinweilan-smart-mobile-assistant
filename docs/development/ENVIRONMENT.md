# 本地运行环境

开发环境使用 Windows、JDK 21、Node.js 24、npm 11 和 MySQL 8.x。首次启动需要联网下载 Maven Wrapper 与 npm 依赖。可在项目根目录执行 `scripts/check-env.ps1` 检查工具版本。

## 数据库配置

- 已按本机教学配置安装 MySQL 的用户，可以沿用当前 Windows 用户下的 `%LOCALAPPDATA%\Jinweilan\MySQL84\app.xml`。启动脚本会读取该用户的加密凭据并按需启用本地数据库。
- 使用自行安装的 MySQL 时，先按[初始化说明](../../database/README.md)建立教学库及应用账号，再配置 `DB_URL`、`DB_USER`、`DB_PASSWORD`。示例变量见 [环境变量模板](../../.env.example)，启动脚本从进程环境读取变量。Flyway 在启动时建立或迁移表结构。
- 自建空库如需演示登录，首次启动前通过环境变量 `DEMO_ADVISOR` 和 `DEMO_TRADER` 设置独立教学口令。数据库账号和网页账号分别配置。

## 启动与检查

双击根目录的 [Start-Jinweilan.bat](../../Start-Jinweilan.bat)，或在两个 PowerShell 窗口中分别运行 `scripts/start-backend.ps1` 与 `scripts/start-frontend.ps1`。数据库、后端和前端默认端口依次为 3306、8080 和 5173。

启动后打开[登录页](http://127.0.0.1:5173/login)，通过[健康检查](http://127.0.0.1:8080/api/health)确认数据库可用。默认本机教学配置下，快捷账号 `tg`、`jy` 分别对应投顾、交易员，快捷口令为 `123456`。设置 `JWL_DISABLE_SHORTCUTS=1` 可关闭快捷登录。

本地验收可使用 `scripts/test-backend.ps1` 验证后端，集成测试使用独立测试库。在 `frontend` 目录运行 `npm run build` 可检查前端构建。
