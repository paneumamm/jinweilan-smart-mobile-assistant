CREATE TABLE fund (
    code VARCHAR(16) PRIMARY KEY, name VARCHAR(64) NOT NULL, category VARCHAR(32) NOT NULL
);
CREATE TABLE portfolio (
    id INT PRIMARY KEY, name VARCHAR(64) NOT NULL
);
CREATE TABLE portfolio_component (
    portfolio_id INT NOT NULL, fund_code VARCHAR(16) NOT NULL,
    weight DECIMAL(12,10) NOT NULL CHECK(weight > 0 AND weight <= 1),
    PRIMARY KEY(portfolio_id, fund_code),
    FOREIGN KEY(portfolio_id) REFERENCES portfolio(id), FOREIGN KEY(fund_code) REFERENCES fund(code)
);
CREATE TABLE wealth_account (
    id INT PRIMARY KEY, name VARCHAR(64) NOT NULL, portfolio_id INT NOT NULL,
    cash DECIMAL(20,2) NOT NULL CHECK(cash >= 0),
    FOREIGN KEY(portfolio_id) REFERENCES portfolio(id)
);
CREATE TABLE holding (
    account_id INT NOT NULL, fund_code VARCHAR(16) NOT NULL,
    amount DECIMAL(20,2) NOT NULL CHECK(amount >= 0),
    PRIMARY KEY(account_id, fund_code),
    FOREIGN KEY(account_id) REFERENCES wealth_account(id), FOREIGN KEY(fund_code) REFERENCES fund(code)
);
CREATE TABLE rebalance_plan (
    id CHAR(36) PRIMARY KEY, scope VARCHAR(16) NOT NULL, subject_id INT NOT NULL,
    advisor VARCHAR(64) NOT NULL, created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE TABLE trade_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, account_id INT NOT NULL,
    plan_id CHAR(36), kind VARCHAR(16) NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    rejection VARCHAR(200), created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE(plan_id, account_id), FOREIGN KEY(account_id) REFERENCES wealth_account(id),
    FOREIGN KEY(plan_id) REFERENCES rebalance_plan(id)
);
CREATE TABLE trade_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT NOT NULL,
    source_code VARCHAR(16), target_code VARCHAR(16) NOT NULL,
    amount DECIMAL(20,2) NOT NULL CHECK(amount > 0),
    FOREIGN KEY(order_id) REFERENCES trade_order(id),
    FOREIGN KEY(source_code) REFERENCES fund(code), FOREIGN KEY(target_code) REFERENCES fund(code)
);
CREATE TABLE settlement (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, execution_id VARCHAR(80) NOT NULL UNIQUE,
    item_id BIGINT NOT NULL UNIQUE, outcome VARCHAR(16) NOT NULL,
    executed DECIMAL(20,2) NOT NULL, reason VARCHAR(200),
    created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY(item_id) REFERENCES trade_item(id)
);
CREATE TABLE correction_record (
    settlement_id BIGINT PRIMARY KEY, new_order_id BIGINT NOT NULL UNIQUE,
    advisor VARCHAR(64) NOT NULL, FOREIGN KEY(settlement_id) REFERENCES settlement(id),
    FOREIGN KEY(new_order_id) REFERENCES trade_order(id)
);
CREATE TABLE operation_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT NOT NULL, actor VARCHAR(64) NOT NULL,
    action VARCHAR(32) NOT NULL, created_at TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY(order_id) REFERENCES trade_order(id)
);
