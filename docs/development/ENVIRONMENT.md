# Windows 开发环境

2026-12-18 初检目录为空，无 Wrapper、系统 mvn 或 mysql 命令，未发现 MySQL 服务。默认 Oracle JDK 25.0.1，另有 8、17。Node 24.19.0，npm 11.17.0，Git 2.55.0.windows.3。验证使用项目忽略目录 .local 的 Corretto 21.0.13.1 和 Maven 3.9.11，生成 Wrapper 3.3.4。便携 MySQL 8.4.10 仅临时测试，未注册系统服务。未更改全局 PATH。

## 当前开发机（2026-12-18 后续配置）

已在 %LOCALAPPDATA%\Jinweilan\MySQL84 安装 MySQL Community 8.4.10。当前用户登录时由启动文件夹里的 Jinweilan MySQL 8.4.lnk 加载 my.ini，数据在 data，日志为 mysql.err。只监听 127.0.0.1:3306，关闭 X Protocol。未注册系统服务，登录前不启动。用户 PATH 已加入客户端目录，新开终端生效。

在两个新的 PowerShell 终端进入项目根目录，分别执行 .\scripts\start-backend.ps1 与 .\scripts\start-frontend.ps1。后端先检查 MySQL，缺失时自动启动，使用 TLS 连接 jinweilan。可单独运行 .\scripts\start-mysql.ps1，或 .\scripts\mysql.ps1 打开开发库命令行，SHOW TABLES; 查看表，exit 退出。

凭据 app.xml 和 admin.xml 存在安装目录，使用 Windows 当前用户 DPAPI 加密，禁止提交或共享。应用只使用 app.xml。若设置了 DB_URL、DB_USER、DB_PASSWORD 中任一项，或明确指定非 dev 环境，则走手动配置。请勿在本机默认流程中执行下方自定义连接命令。

如需维护，先停止前后端，执行以下命令正常关闭数据库。等待两个 mysqld 进程退出后才可重启，避免文件占用。

```powershell
$dir = "$env:LOCALAPPDATA\Jinweilan\MySQL84"
$bin = "$dir\mysql-8.4.10-winx64\bin"
$old = $env:MYSQL_PWD
try {
  $env:MYSQL_PWD = (Import-Clixml "$dir\admin.xml").GetNetworkCredential().Password
  & "$bin\mysqladmin.exe" --no-defaults --host=127.0.0.1 --user=root shutdown
  if ($LASTEXITCODE) { throw 'Shutdown failed' }
} finally { $env:MYSQL_PWD = $old }
Get-Process mysqld -ErrorAction SilentlyContinue | Where-Object Path -eq "$bin\mysqld.exe" | Wait-Process -Timeout 30
```

## 其他机器准备环境

按缺失情况选用下列命令。已有本地 JDK 时跳过安装。PowerShell 当前会话示例

```powershell
winget install --id Microsoft.OpenJDK.21 -e
winget install --id OpenJS.NodeJS.LTS -e
winget install --id Git.Git -e
winget install --id Oracle.MySQL -e
# 安装后另开终端，按实际路径设置
$env:JAVA_HOME = (Resolve-Path .\.local\jdk21.0.13_1).Path
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\scripts\check-env.ps1
Get-Service *mysql*
Test-NetConnection 127.0.0.1 -Port 3306
```

其他机器将 JAVA_HOME 改为安装的 JDK 21 根目录。安装 MySQL 时选择 8.x 并配置实例，若命令不可用，从官方安装器选择 8.4 LTS。把实际 MySQL bin 加入会话 Path，执行 mysql.exe -u root -p，按 [数据库说明](../../database/README.md) 建库。检查脚本会提示独立 Maven 缺失，Wrapper 正常即可。winget 安装路径未实测。

## 其他机器手动配置与测试

从仓库根目录执行，.env.example 仅作变量清单，程序不自动载入 .env。dev 默认本机 3306，以下 URL 仅限回环测试。生产 prod 须提供全部 DB 变量和带证书校验的连接，禁用文档。test 使用独立 TEST_DB_URL、TEST_DB_USER、TEST_DB_PASSWORD，当前切片测试模拟 JDBC。

```powershell
$env:SPRING_PROFILES_ACTIVE='dev'
$env:DB_URL='jdbc:mysql://127.0.0.1:3306/jinweilan?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC'
$env:DB_USER='jinweilan'
$env:DB_PASSWORD=[System.Net.NetworkCredential]::new('',(Read-Host 'DB password' -AsSecureString)).Password
.\scripts\start-backend.ps1
# 第二个终端
.\scripts\start-frontend.ps1
# 第三个终端
Invoke-RestMethod http://127.0.0.1:5173/api/health
# 停止服务后构建
Push-Location backend
.\mvnw.cmd clean verify
Pop-Location
Push-Location frontend
npm.cmd ci
npm.cmd run build
Pop-Location
```

## 排错

- 下载失败先 Resolve-DnsName repo.maven.apache.org，检查代理、npm.cmd config get registry 和 Maven settings.xml。锁文件沿用本机 npmmirror。npm 提示 electron_mirror 为无关配置警告。
- MySQL 便携版在本机截断中文路径。安装位置、datadir 和 init-file 全部用纯英文绝对路径。启动报连接失败先查监听端口、账号 host 与库名，避免跨隔离环境启动。
- Get-NetTCPConnection -LocalPort 8080,5173 可定位占用。后端换端口需同步 vite.config.ts。Windows 清理 JAR 前先停止本项目 Java。若脚本策略受限，直接在 backend 运行 .\mvnw.cmd spring-boot:run，在 frontend 运行 npm.cmd ci 和 npm.cmd run dev。
- Flyway 校验失败应核对迁移版本和历史，勿清空库。日志未找到 Mapper 属当前无业务 Mapper 的预期现象。

## Phase 1 教学账号及测试

本机默认脚本在首次运行时生成 %LOCALAPPDATA%\Jinweilan\MySQL84\demo.xml，以当前用户 DPAPI 保护。启动完成后运行 .\scripts\show-demo.ps1 在终端查看登录凭据。重启不会重置密码或持仓。不要删除凭据或把它加入仓库。其他机器手动连接空开发库时，首次启动前设置 DEMO_ADVISOR、DEMO_TRADER 两个不同的随机密码（建议 32 位 ASCII）。仅 dev 且非 prod 加载。数据库账号与网页账号不同。

本机 .\scripts\test-backend.ps1 使用独立 jinweilan_test 和 test.xml。其他机器使用隔离空库，设置 TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC、TEST_DB_USER 和 TEST_DB_PASSWORD，再在 backend 执行 .\mvnw.cmd verify。未提供匹配的 URL 时 WorkflowTest 自动跳过，不能据此宣称完成集成测试。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 本机教学登录

默认启动脚本在本机凭据模式设置 JWL_LOCAL_PIN。仅 dev、非 prod 且 server.address 为 127.0.0.1 时，tg 和 jy 配合测试口令 123456 分别使用本机原有 advisor 和 trader 凭据进行 BCrypt 验证。原密码继续有效。若要禁用简化入口，在新终端执行 $env:JWL_DISABLE_SHORTCUTS="1" 后重启后端，登录页改填原凭据。请勿将本机开发服务器暴露给其他网络用户。

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00
