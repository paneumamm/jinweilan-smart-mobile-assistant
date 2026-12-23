CREATE TABLE IF NOT EXISTS manual_portfolio_plan (
    plan_id CHAR(36) PRIMARY KEY,
    preview_hash CHAR(64) NOT NULL,
    previous_weights JSON NOT NULL,
    target_weights JSON NOT NULL,
    FOREIGN KEY (plan_id) REFERENCES rebalance_plan(id)
);
