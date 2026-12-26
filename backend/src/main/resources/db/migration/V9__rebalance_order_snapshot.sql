CREATE TABLE rebalance_order_snapshot (
    order_id BIGINT PRIMARY KEY,
    snapshot_data JSON NOT NULL,
    FOREIGN KEY (order_id) REFERENCES trade_order(id) ON DELETE CASCADE
);
