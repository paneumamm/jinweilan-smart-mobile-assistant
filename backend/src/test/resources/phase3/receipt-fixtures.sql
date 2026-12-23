-- 成员 D · Phase 3 模拟回执与失败交易测试数据
-- 仅用于隔离测试库：先由 Flyway 建表并加载 demo.sql，再加载本文件。
-- 不要加载到开发库或生产库。Phase3RebalanceContractTest 在测试事务内加载并回滚。

INSERT INTO portfolio VALUES (9, 'Phase3 尾差组合'), (10, 'Phase3 权重异常组合');
INSERT INTO portfolio_component VALUES
(9, 'F01', 0.5000000000), (9, 'F02', 0.5000000000),
(10, 'F01', 0.5000000000), (10, 'F02', 0.4000000000);

INSERT INTO wealth_account VALUES
(901, 'Phase3 尾差空仓', 9, 1.01),
(902, 'Phase3 尾差持仓', 9, 1.01),
(903, 'Phase3 部分成功', 1, 0.00),
(904, 'Phase3 权重异常', 10, 100.00),
(905, 'Phase3 全部失败', 1, 0.00);

INSERT INTO holding VALUES
(902, 'F01', 100.00), (902, 'F02', 100.00),
(903, 'F01', 1000.00), (903, 'F02', 8000.00), (903, 'F05', 1000.00),
(905, 'F01', 1000.00), (905, 'F02', 8000.00), (905, 'F05', 1000.00);
