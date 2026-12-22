-- 仅用于隔离测试库：按外键顺序清理教学交易数据，不改动 V1 身份表。
DELETE FROM correction_record;
DELETE FROM settlement;
DELETE FROM operation_log;
DELETE FROM trade_item;
DELETE FROM trade_order;
DELETE FROM rebalance_plan_account;
DELETE FROM rebalance_plan;
DELETE FROM holding;
DELETE FROM wealth_account;
DELETE FROM portfolio_component;
DELETE FROM portfolio;
DELETE FROM fund;
