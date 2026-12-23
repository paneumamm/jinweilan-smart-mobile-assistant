package com.jinweilan.trade.modules.settlement;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SettlementRepository {
    private static final String FROM = """
            FROM settlement s
            JOIN trade_item i ON i.id=s.item_id
            JOIN trade_order o ON o.id=i.order_id
            JOIN fund tf ON tf.code=i.target_code
            LEFT JOIN correction_record c ON c.settlement_id=s.id
            """;

    private static final String VIEW = """
            SELECT s.id settlement_id,s.execution_id,s.item_id,i.order_id,o.kind order_kind,
                   o.account_id,a.name account_name,i.source_code,sf.name source_name,
                   i.target_code,tf.name target_name,tf.category,i.amount,
                   s.outcome,s.executed,s.reason,s.created_at settled_at,
                   c.new_order_id,no.status retry_status,c.advisor retry_advisor,no.created_at retried_at
            """ + FROM + """
            JOIN wealth_account a ON a.id=o.account_id
            LEFT JOIN trade_order no ON no.id=c.new_order_id
            LEFT JOIN fund sf ON sf.code=i.source_code
            """;

    private final JdbcTemplate db;

    public SettlementRepository(JdbcTemplate db) {
        this.db = db;
    }

    public void insert(String executionId, long itemId, SettlementOutcome outcome,
                       BigDecimal executed, String reason) {
        db.update("""
                INSERT INTO settlement(execution_id,item_id,outcome,executed,reason) VALUES (?,?,?,?,?)
                """, executionId, itemId, outcome.name(), executed, reason);
    }

    public Optional<Settlement> findById(long id) {
        return db.query("""
                SELECT id,execution_id,item_id,outcome,executed,reason,created_at
                FROM settlement WHERE id=?
                """, this::mapSettlement, id).stream().findFirst();
    }

    public List<Settlement> findByOrderId(long orderId) {
        return db.query("""
                SELECT s.id,s.execution_id,s.item_id,s.outcome,s.executed,s.reason,s.created_at
                FROM settlement s JOIN trade_item i ON i.id=s.item_id
                WHERE i.order_id=? ORDER BY s.item_id
                """, this::mapSettlement, orderId);
    }

    public List<SettlementItem> findItems(long orderId) {
        return db.query("""
                SELECT id,source_code,target_code,amount FROM trade_item
                WHERE order_id=? ORDER BY id FOR UPDATE
                """, (rs, row) -> new SettlementItem(rs.getLong("id"), rs.getString("source_code"),
                rs.getString("target_code"), rs.getBigDecimal("amount")), orderId);
    }

    public List<SettlementView> findViews(SettlementFilter filter) {
        var args = new ArrayList<>();
        String sql = VIEW + where(filter, args) + " ORDER BY s.created_at DESC,s.id DESC LIMIT ? OFFSET ?";
        args.add(filter.size());
        args.add((long) (filter.page() - 1) * filter.size());
        return db.query(sql, this::mapView, args.toArray());
    }

    public long count(SettlementFilter filter) {
        var args = new ArrayList<>();
        String sql = "SELECT COUNT(*) " + FROM + where(filter, args);
        Long total = db.queryForObject(sql, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    public Optional<SettlementView> findViewById(long id) {
        return db.query(VIEW + " WHERE s.id=?", this::mapView, id).stream().findFirst();
    }

    private static String where(SettlementFilter filter, List<Object> args) {
        var sql = new StringBuilder(" WHERE 1=1");
        if (filter.account() != null) {
            sql.append(" AND o.account_id=?");
            args.add(filter.account());
        }
        if (hasText(filter.outcome())) {
            sql.append(" AND s.outcome=?");
            args.add(filter.outcome());
        }
        if (hasText(filter.kind())) {
            sql.append(" AND o.kind=?");
            args.add(filter.kind());
        }
        if (hasText(filter.fundCode())) {
            sql.append(" AND (i.source_code=? OR i.target_code=?)");
            String fund = filter.fundCode().trim();
            args.add(fund);
            args.add(fund);
        }
        if (hasText(filter.category())) {
            sql.append(" AND tf.category=?");
            args.add(filter.category().trim());
        }
        if (filter.retried() != null) {
            sql.append(filter.retried()
                    ? " AND c.settlement_id IS NOT NULL"
                    : " AND c.settlement_id IS NULL");
        }
        return sql.toString();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Settlement mapSettlement(ResultSet rs, int row) throws SQLException {
        return new Settlement(rs.getLong("id"), rs.getString("execution_id"), rs.getLong("item_id"),
                SettlementOutcome.valueOf(rs.getString("outcome")), rs.getBigDecimal("executed"),
                rs.getString("reason"), time(rs.getTimestamp("created_at")));
    }

    private SettlementView mapView(ResultSet rs, int row) throws SQLException {
        long newOrderId = rs.getLong("new_order_id");
        Long retryOrder = rs.wasNull() ? null : newOrderId;
        return new SettlementView(rs.getLong("settlement_id"), rs.getString("execution_id"),
                rs.getLong("item_id"), rs.getLong("order_id"), rs.getString("order_kind"),
                rs.getInt("account_id"), rs.getString("account_name"),
                rs.getString("source_code"), rs.getString("source_name"),
                rs.getString("target_code"), rs.getString("target_name"), rs.getString("category"),
                rs.getBigDecimal("amount"), SettlementOutcome.valueOf(rs.getString("outcome")),
                rs.getBigDecimal("executed"), rs.getString("reason"),
                time(rs.getTimestamp("settled_at")), retryOrder, rs.getString("retry_status"),
                rs.getString("retry_advisor"), time(rs.getTimestamp("retried_at")));
    }

    private static OffsetDateTime time(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }
}
