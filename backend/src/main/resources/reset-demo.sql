-- 仅用于教学环境。按外键依赖顺序清空业务数据，订单快照随订单级联删除。
DELETE FROM correction_record;
DELETE FROM settlement;
DELETE FROM operation_log;
DELETE FROM trade_item;
DELETE FROM trade_order;
DELETE FROM rebalance_plan_account;
DELETE FROM custom_account_plan;
DELETE FROM manual_portfolio_plan;
DELETE FROM rebalance_plan;
DELETE FROM holding;
DELETE FROM wealth_account;
DELETE FROM portfolio_component;
DELETE FROM portfolio;
DELETE FROM fund;
