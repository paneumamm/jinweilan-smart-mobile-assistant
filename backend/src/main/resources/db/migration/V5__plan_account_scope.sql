-- 计划创建时确定的账户范围快照。由 Orders.create 在计划制单的同一事务登记；
-- 公共创建入口只能引用原计划已登记的账户，不能仅凭所属组合相同追加订单。
CREATE TABLE rebalance_plan_account (
    plan_id CHAR(36) NOT NULL,
    account_id INT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (plan_id, account_id),
    CONSTRAINT fk_rebalance_plan_account_plan FOREIGN KEY (plan_id) REFERENCES rebalance_plan(id),
    CONSTRAINT fk_rebalance_plan_account_account FOREIGN KEY (account_id) REFERENCES wealth_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 保留已存在计划的历史范围：这些账户已经实际归属于该计划下的交易单。
INSERT INTO rebalance_plan_account(plan_id, account_id)
SELECT DISTINCT plan_id, account_id FROM trade_order WHERE plan_id IS NOT NULL;
