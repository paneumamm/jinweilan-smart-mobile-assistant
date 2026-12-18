# 教学开发库

MySQL 8.x 管理员在本机执行以下 SQL。先替换密码占位符，使用新的空库。如果已有同名库或账号，先确认用途，避免复用他人数据库。

```sql
CREATE DATABASE jinweilan CHARACTER SET utf8mb4;
CREATE USER 'jinweilan'@'127.0.0.1' IDENTIFIED BY '<替换为随机密码>';
GRANT ALL ON jinweilan.* TO 'jinweilan'@'127.0.0.1';
```

开发库授权仅限该 schema，以便 Flyway 建表。生产环境需独立迁移用户、限制运行账号权限并启用证书校验。启动后检查 SELECT version, success FROM flyway_schema_history。V2 结构无内置密码。开发环境仅在指定教学凭据且用户、基金为空时由 DemoData 写入模拟数据。其他机器见 [环境说明](../docs/development/ENVIRONMENT.md)。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00
