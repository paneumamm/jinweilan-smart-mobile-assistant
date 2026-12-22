-- 并发验收发现：uk(idempotency_key, account_id) 在同一幂等键、不同账户并发插入时可能产生间隙锁死锁。
-- 幂等语义始终按账户隔离，将 account_id 放在唯一索引首列；同一账户的写入已由 wealth_account 行锁串行化。
DROP INDEX uk_trade_order_idempotency ON trade_order;
CREATE UNIQUE INDEX uk_trade_order_idempotency ON trade_order (account_id, idempotency_key);
