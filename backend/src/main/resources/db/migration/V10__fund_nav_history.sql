CREATE TABLE fund_nav_history (
    fund_code VARCHAR(16) NOT NULL,
    nav_date DATE NOT NULL,
    net_value DECIMAL(12,4) NOT NULL,
    PRIMARY KEY (fund_code, nav_date),
    FOREIGN KEY (fund_code) REFERENCES fund(code) ON DELETE CASCADE,
    CHECK (net_value > 0)
);
