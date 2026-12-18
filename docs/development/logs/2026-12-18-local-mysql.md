# 开发记录 · 2026-12-18

P0-05 本机开发环境，DONE。未进入业务阶段。

## 完成内容与文件

安装 Oracle 签名有效的 MySQL 8.4.10。当前用户无管理员权限，配置登录自启快捷方式和用户 PATH。修改 scripts/start-backend.ps1、check-env.ps1，新增 start-mysql.ps1 和 mysql.ps1。更新 README、环境指南、进度、任务、问题与测试记录。

## 数据与验证

仅开发库 jinweilan，应用授权限定该库，管理员和应用凭据分别使用 DPAPI 保存。沿用 V1 和既有 API。后端脚本从停库状态启动数据库并迁移，前端脚本启动 5173。管理员初次 TCP 连接受 skip-name-resolve 影响，取消该项并重启后 root@localhost 可正常关库。首次快速重启因旧进程未退出失败，待退出后通过登录快捷方式启动成功。

Chrome 联调、代理和直连、OpenAPI、数据库命令行 SHOW TABLES 及重启后迁移记录均通过。停止本次前后端后确认仅 127.0.0.1:3306 保持监听，初始化明文脚本已清理。详见 testing/TEST_REPORT.md。

## 遗留与下一步

未注销或重启 Windows 验证登录触发，启动快捷方式已手动验证。保留 I06。后续按环境指南直接启动，等待下一阶段指令。
