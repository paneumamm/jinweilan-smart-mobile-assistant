-- 开发/教学环境的基金目录增量同步，可重复执行且不产生重复记录。
-- 仅在 dev 且非 prod 的 DemoData 中加载；不进入 Flyway 迁移，不会自动写入生产环境。
INSERT INTO fund(code,name,category,risk_level,net_value,net_value_date,subscription_status,redemption_status,status) VALUES
('F01','教学成长','权益','R4',1.2356,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F02','教学稳健','固收','R2',1.0812,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F03','教学精选','权益','R5',1.4680,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F04','教学短债','固收','R1',1.0125,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F05','教学均衡','混合','R3',1.1520,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F06','教学配置','混合','R3',1.0875,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F07','教学指数','指数','R5',2.3456,'2026-12-18','OPEN','SUSPENDED','ACTIVE'),
('F08','教学货币','货币','R1',1.0000,'2026-12-18','SUSPENDED','OPEN','ACTIVE'),
('F09','教学封闭','另类','R5',0.9876,'2026-12-18','CLOSED','CLOSED','INACTIVE')
ON DUPLICATE KEY UPDATE
name=VALUES(name),category=VALUES(category),risk_level=VALUES(risk_level),
net_value=IF(fund.net_value_date IS NULL,VALUES(net_value),fund.net_value),
net_value_date=COALESCE(fund.net_value_date,VALUES(net_value_date)),subscription_status=VALUES(subscription_status),
redemption_status=VALUES(redemption_status),status=VALUES(status);
