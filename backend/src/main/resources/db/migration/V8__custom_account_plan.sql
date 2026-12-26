CREATE TABLE custom_account_plan (
    plan_id CHAR(36) PRIMARY KEY,
    preview_hash CHAR(64) NOT NULL,
    target_weights JSON NOT NULL,
    FOREIGN KEY(plan_id) REFERENCES rebalance_plan(id) ON DELETE CASCADE
);
