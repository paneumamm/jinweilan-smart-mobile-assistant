package com.jinweilan.trade.modules.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public record Audit(JdbcTemplate db) {
    public void log(long order, String actor, String action) {
        db.update("INSERT INTO operation_log(order_id,actor,action) VALUES (?,?,?)",order,actor,action);
    }
}
