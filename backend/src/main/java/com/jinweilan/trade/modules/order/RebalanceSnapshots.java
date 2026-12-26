package com.jinweilan.trade.modules.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RebalanceSnapshots {
    record Snapshot(BigDecimal cash, Map<String, BigDecimal> before,
                    Map<String, BigDecimal> weights, Map<String, BigDecimal> targets) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;

    public RebalanceSnapshots(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void save(long orderId, Allocation allocation) {
        var snapshot = new Snapshot(allocation.cash(), allocation.holdings(),
                allocation.weights(), allocation.targetAmounts());
        try {
            db.update("INSERT INTO rebalance_order_snapshot(order_id,snapshot_data) VALUES (?,?)",
                    orderId, json.writeValueAsString(snapshot));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("调仓快照保存失败", e);
        }
    }

    Snapshot find(long orderId) {
        var rows = db.queryForList("SELECT snapshot_data FROM rebalance_order_snapshot WHERE order_id=?",
                String.class, orderId);
        if (rows.isEmpty()) return null;
        try {
            return json.readValue(rows.getFirst(), Snapshot.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("调仓快照读取失败", e);
        }
    }
}
