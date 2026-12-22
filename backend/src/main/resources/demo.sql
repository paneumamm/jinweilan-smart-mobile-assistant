INSERT INTO fund(code,name,category,risk_level,net_value,net_value_date,subscription_status,redemption_status,status) VALUES
('F01','教学成长','权益','R4',1.2356,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F02','教学稳健','固收','R2',1.0812,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F03','教学精选','权益','R5',1.4680,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F04','教学短债','固收','R1',1.0125,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F05','教学均衡','混合','R3',1.1520,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F06','教学配置','混合','R3',1.0875,'2026-12-18','OPEN','OPEN','ACTIVE'),
('F07','教学指数','指数','R5',2.3456,'2026-12-18','OPEN','SUSPENDED','ACTIVE'),
('F08','教学货币','货币','R1',1.0000,'2026-12-18','SUSPENDED','OPEN','ACTIVE'),
('F09','教学封闭','另类','R5',0.9876,'2026-12-18','CLOSED','CLOSED','INACTIVE');
INSERT INTO portfolio VALUES (1,'均衡组合');
INSERT INTO portfolio_component VALUES (1,'F01',0.45),(1,'F02',0.35),(1,'F05',0.20);
INSERT INTO wealth_account VALUES (101,'模拟账户 A',1,0),(102,'模拟账户 B',1,0),(103,'模拟账户 C',1,10000),(104,'模拟账户 D',1,0);
INSERT INTO holding VALUES (101,'F01',2000),(101,'F02',6000),(101,'F05',2000),
(102,'F03',5000),(102,'F02',5000),(104,'F01',1000),(104,'F02',8000),(104,'F05',1000);
