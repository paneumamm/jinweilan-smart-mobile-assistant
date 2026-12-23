package com.jinweilan.trade.modules.correction;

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
public class CorrectionRepository {
    private static final String FROM = """
            FROM correction_record c
            JOIN settlement s ON s.id=c.settlement_id
            JOIN trade_item i ON i.id=s.item_id
            JOIN trade_order o ON o.id=i.order_id
            JOIN wealth_account a ON a.id=o.account_id
            JOIN fund tf ON tf.code=i.target_code
            LEFT JOIN fund sf ON sf.code=i.source_code
            JOIN trade_order no ON no.id=c.new_order_id
            LEFT JOIN trade_item ni ON ni.id=(SELECT MIN(id) FROM trade_item WHERE order_id=no.id)
            LEFT JOIN fund nf ON nf.code=ni.target_code
            """;

    private static final String VIEW = """
            SELECT c.settlement_id,i.order_id original_order_id,o.account_id,a.name account_name,
                   i.source_code,sf.name source_name,i.target_code original_target_code,
                   tf.name original_target_name,tf.category,i.amount,s.executed,s.reason,
                   s.created_at settled_at,c.new_order_id,ni.target_code,nf.name target_name,
                   c.advisor,no.created_at retry_created_at,no.status retry_status
            """ + FROM;

    private final JdbcTemplate db;

    public CorrectionRepository(JdbcTemplate db) {
        this.db = db;
    }

    public void insert(long settlementId, long newOrderId, String advisor) {
        db.update("""
                INSERT INTO correction_record(settlement_id,new_order_id,advisor) VALUES (?,?,?)
                """, settlementId, newOrderId, advisor);
    }

    public Optional<CorrectionRecord> findById(long settlementId) {
        return db.query("""
                SELECT settlement_id,new_order_id,advisor FROM correction_record WHERE settlement_id=?
                """, (rs, row) -> new CorrectionRecord(rs.getLong("settlement_id"),
                rs.getLong("new_order_id"), rs.getString("advisor")), settlementId).stream().findFirst();
    }

    public List<CorrectionView> findViews(Integer account, String status, int page, int size) {
        var args = new ArrayList<>();
        String sql = VIEW + where(account, status, args)
                + " ORDER BY no.created_at DESC,c.settlement_id DESC LIMIT ? OFFSET ?";
        args.add(size);
        args.add((long) (page - 1) * size);
        return db.query(sql, this::mapView, args.toArray());
    }

    public long count(Integer account, String status) {
        var args = new ArrayList<>();
        String sql = "SELECT COUNT(*) " + FROM + where(account, status, args);
        Long total = db.queryForObject(sql, Long.class, args.toArray());
        return total == null ? 0 : total;
    }

    public Optional<CorrectionView> findBySettlementId(long settlementId) {
        return db.query(VIEW + " WHERE c.settlement_id=?", this::mapView, settlementId).stream().findFirst();
    }

    public List<AlternativeFund> findAlternatives(String category, String targetCode, String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            return db.query("""
                    SELECT code,name,category FROM fund WHERE category=? AND code<>? ORDER BY code
                    """, this::mapFund, category, targetCode);
        }
        return db.query("""
                SELECT code,name,category FROM fund
                WHERE category=? AND code<>? AND code<>? ORDER BY code
                """, this::mapFund, category, targetCode, sourceCode);
    }

    private static String where(Integer account, String status, List<Object> args) {
        var sql = new StringBuilder(" WHERE 1=1");
        if (account != null) {
            sql.append(" AND o.account_id=?");
            args.add(account);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND no.status=?");
            args.add(status);
        }
        return sql.toString();
    }

    private CorrectionView mapView(ResultSet rs, int row) throws SQLException {
        return new CorrectionView(rs.getLong("settlement_id"), rs.getLong("original_order_id"),
                rs.getInt("account_id"), rs.getString("account_name"),
                rs.getString("source_code"), rs.getString("source_name"),
                rs.getString("original_target_code"), rs.getString("original_target_name"),
                rs.getString("category"), rs.getBigDecimal("amount"), rs.getBigDecimal("executed"),
                rs.getString("reason"), time(rs.getTimestamp("settled_at")),
                rs.getLong("new_order_id"), rs.getString("target_code"), rs.getString("target_name"),
                rs.getString("advisor"), time(rs.getTimestamp("retry_created_at")),
                CorrectionStatus.fromOrderStatus(rs.getString("retry_status")));
    }

    private AlternativeFund mapFund(ResultSet rs, int row) throws SQLException {
        return new AlternativeFund(rs.getString("code"), rs.getString("name"),
                rs.getString("category"));
    }

    private static OffsetDateTime time(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }
}
