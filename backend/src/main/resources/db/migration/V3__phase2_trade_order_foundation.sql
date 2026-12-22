-- Phase 2：在不修改 V1/V2 的前提下扩展基金基础数据与交易单/明细字段。
-- 既有 Phase 1 字段（kind、plan_id、status、source_code、target_code、amount）全部保留并继续使用。

ALTER TABLE fund
    ADD COLUMN risk_level VARCHAR(8) NOT NULL DEFAULT 'R3' AFTER category,
    ADD COLUMN net_value DECIMAL(12,4) NOT NULL DEFAULT 1.0000 AFTER risk_level,
    ADD COLUMN net_value_date DATE NULL AFTER net_value,
    ADD COLUMN subscription_status VARCHAR(16) NOT NULL DEFAULT 'OPEN' AFTER net_value_date,
    ADD COLUMN redemption_status VARCHAR(16) NOT NULL DEFAULT 'OPEN' AFTER subscription_status,
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' AFTER redemption_status,
    ADD COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) AFTER status,
    ADD COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) AFTER created_at,
    ADD CONSTRAINT ck_fund_risk_level CHECK (risk_level IN ('R1','R2','R3','R4','R5')),
    ADD CONSTRAINT ck_fund_net_value CHECK (net_value > 0),
    ADD CONSTRAINT ck_fund_subscription_status CHECK (subscription_status IN ('OPEN','SUSPENDED','CLOSED')),
    ADD CONSTRAINT ck_fund_redemption_status CHECK (redemption_status IN ('OPEN','SUSPENDED','CLOSED')),
    ADD CONSTRAINT ck_fund_status CHECK (status IN ('ACTIVE','INACTIVE'));

ALTER TABLE trade_order
    ADD COLUMN order_no VARCHAR(32) NULL AFTER id,
    ADD COLUMN portfolio_id INT NULL AFTER account_id,
    ADD COLUMN source_type VARCHAR(32) NULL AFTER plan_id,
    ADD COLUMN source_id VARCHAR(64) NULL AFTER source_type,
    ADD COLUMN total_amount DECIMAL(20,2) NOT NULL DEFAULT 0.00 AFTER status,
    ADD COLUMN created_by VARCHAR(64) NULL AFTER total_amount,
    ADD COLUMN updated_at TIMESTAMP(6) NULL AFTER created_at,
    ADD COLUMN remark VARCHAR(200) NULL AFTER rejection,
    ADD COLUMN idempotency_key VARCHAR(64) NULL AFTER remark,
    ADD COLUMN idempotency_hash CHAR(64) NULL AFTER idempotency_key;

-- 为可能存在的 Phase 1 交易单补齐新增的非空审计与幂等字段。
UPDATE trade_order o
LEFT JOIN rebalance_plan p ON p.id = o.plan_id
LEFT JOIN correction_record c ON c.new_order_id = o.id
SET o.order_no = CONCAT('LEGACY-', LPAD(o.id, 12, '0')),
    o.source_type = CASE
        WHEN o.kind = 'CORRECTION' THEN 'CORRECTION'
        WHEN o.kind = 'OPEN' THEN 'OPEN'
        WHEN p.scope = 'PORTFOLIO' THEN 'PORTFOLIO_REBALANCE'
        WHEN p.scope = 'ACCOUNT' THEN 'ACCOUNT_REBALANCE'
        ELSE 'OPEN' END,
    o.source_id = COALESCE(o.plan_id, CAST(c.settlement_id AS CHAR), CONCAT('LEGACY-', o.id)),
    o.portfolio_id = (SELECT a.portfolio_id FROM wealth_account a WHERE a.id = o.account_id),
    o.total_amount = COALESCE((SELECT SUM(i.amount) FROM trade_item i WHERE i.order_id = o.id), 0.00),
    o.created_by = COALESCE((SELECT l.actor FROM operation_log l WHERE l.order_id = o.id AND l.action = 'CREATE' ORDER BY l.id LIMIT 1), 'system'),
    o.updated_at = COALESCE((SELECT MAX(l.created_at) FROM operation_log l WHERE l.order_id = o.id), o.created_at, CURRENT_TIMESTAMP(6)),
    o.idempotency_key = CASE
        WHEN o.plan_id IS NOT NULL THEN o.plan_id
        WHEN c.settlement_id IS NOT NULL THEN CONCAT('CORRECTION:', c.settlement_id)
        ELSE CONCAT('LEGACY:', o.id) END;

ALTER TABLE trade_order
    MODIFY COLUMN order_no VARCHAR(32) NOT NULL,
    MODIFY COLUMN portfolio_id INT NOT NULL,
    MODIFY COLUMN source_type VARCHAR(32) NOT NULL,
    MODIFY COLUMN source_id VARCHAR(64) NOT NULL,
    MODIFY COLUMN total_amount DECIMAL(20,2) NOT NULL,
    MODIFY COLUMN created_by VARCHAR(64) NOT NULL,
    MODIFY COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    MODIFY COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    MODIFY COLUMN idempotency_key VARCHAR(64) NOT NULL,
    ADD UNIQUE KEY uk_trade_order_no (order_no),
    ADD UNIQUE KEY uk_trade_order_idempotency (idempotency_key, account_id),
    ADD KEY idx_trade_order_source (source_type, source_id),
    ADD KEY idx_trade_order_account_status (account_id, status),
    ADD KEY idx_trade_order_created (created_at, id),
    ADD CONSTRAINT fk_trade_order_portfolio FOREIGN KEY (portfolio_id) REFERENCES portfolio(id),
    ADD CONSTRAINT ck_trade_order_kind CHECK (kind IN ('OPEN','REBALANCE','CORRECTION')),
    ADD CONSTRAINT ck_trade_order_status CHECK (status IN ('PENDING','SUCCESS','PARTIAL','FAIL','REJECTED')),
    ADD CONSTRAINT ck_trade_order_source CHECK (source_type IN ('OPEN','PORTFOLIO_REBALANCE','ACCOUNT_REBALANCE','CORRECTION')),
    ADD CONSTRAINT ck_trade_order_total CHECK (total_amount >= 0);

ALTER TABLE trade_item
    ADD COLUMN trade_direction VARCHAR(16) NULL AFTER amount,
    ADD COLUMN trade_quantity DECIMAL(20,4) NULL AFTER trade_direction,
    ADD COLUMN reference_net_value DECIMAL(12,4) NULL AFTER trade_quantity,
    ADD COLUMN item_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' AFTER reference_net_value,
    ADD COLUMN created_at TIMESTAMP(6) NULL AFTER item_status,
    ADD COLUMN updated_at TIMESTAMP(6) NULL AFTER created_at;

-- 既有明细的金额口径保持不变：一份明细即一笔等额转换，amount 只计一次。
UPDATE trade_item i
JOIN trade_order o ON o.id = i.order_id
JOIN fund f ON f.code = i.target_code
LEFT JOIN settlement s ON s.item_id = i.id
SET i.trade_direction = IF(i.source_code IS NULL, 'SUBSCRIBE', 'CONVERT'),
    i.reference_net_value = f.net_value,
    i.trade_quantity = ROUND(i.amount / f.net_value, 4),
    i.item_status = CASE WHEN s.outcome IS NOT NULL THEN s.outcome
                         WHEN o.status = 'REJECTED' THEN 'REJECTED' ELSE 'PENDING' END,
    i.created_at = COALESCE(o.created_at, CURRENT_TIMESTAMP(6)),
    i.updated_at = COALESCE(s.created_at, o.created_at, CURRENT_TIMESTAMP(6));

ALTER TABLE trade_item
    MODIFY COLUMN trade_direction VARCHAR(16) NOT NULL,
    MODIFY COLUMN trade_quantity DECIMAL(20,4) NOT NULL,
    MODIFY COLUMN reference_net_value DECIMAL(12,4) NOT NULL,
    MODIFY COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    MODIFY COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    ADD KEY idx_trade_item_order_status (order_id, item_status),
    ADD KEY idx_trade_item_target_status (target_code, item_status),
    ADD CONSTRAINT ck_trade_item_direction CHECK (trade_direction IN ('SUBSCRIBE','CONVERT')),
    ADD CONSTRAINT ck_trade_item_direction_source CHECK (
        (trade_direction = 'SUBSCRIBE' AND source_code IS NULL) OR
        (trade_direction = 'CONVERT' AND source_code IS NOT NULL AND source_code <> target_code)),
    ADD CONSTRAINT ck_trade_item_quantity CHECK (trade_quantity > 0),
    ADD CONSTRAINT ck_trade_item_ref_nav CHECK (reference_net_value > 0),
    ADD CONSTRAINT ck_trade_item_status CHECK (item_status IN ('PENDING','SUCCESS','FAIL','REJECTED'));
