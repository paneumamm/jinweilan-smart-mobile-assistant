package com.jinweilan.trade.modules.order;

import com.jinweilan.trade.modules.order.RebalanceSnapshots.Snapshot;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RebalanceResults {
    public record Result(long rootOrderId, int accountId, String status, BigDecimal planned,
                         BigDecimal executed, BigDecimal remaining, boolean hasSnapshot,
                         List<Row> rows, List<Row> categories, List<Attempt> attempts) {}

    public record Row(String code, String name, String category, BigDecimal before,
                      BigDecimal target, BigDecimal targetWeight, BigDecimal actual,
                      BigDecimal actualWeight, BigDecimal difference) {}

    public record Attempt(long orderId, long itemId, Long settlementId, Long parentSettlementId,
                          String source, String target, BigDecimal requested, BigDecimal executed,
                          String status, String reason, Long nextOrderId) {}

    private record Order(long id, int account, String status, BigDecimal total, Long parent) {}
    private record Fund(String name, String category) {}
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private final JdbcTemplate db;
    private final RebalanceSnapshots snapshots;

    public RebalanceResults(JdbcTemplate db, RebalanceSnapshots snapshots) {
        this.db = db;
        this.snapshots = snapshots;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result get(long id) {
        Order root = rootOrder(id);
        List<Attempt> attempts = trace(root);
        BigDecimal executed = attempts.stream().map(Attempt::executed).reduce(ZERO, BigDecimal::add);
        Snapshot snapshot = snapshots.find(root.id());
        if (snapshot == null) {
            return new Result(root.id(), root.account(), root.status(), root.total(), executed,
                    null, false, List.of(), List.of(), attempts);
        }

        // 仅回放本次调仓及其重发。空代码表示现金，基金代码在制单时已校验非空。
        var before = new TreeMap<>(snapshot.before());
        before.put("", snapshot.cash());
        var actual = new TreeMap<>(before);
        for (Attempt attempt : attempts) {
            if (!"SUCCESS".equals(attempt.status())) continue;
            String source = attempt.source() == null ? "" : attempt.source();
            actual.merge(source, attempt.executed().negate(), BigDecimal::add);
            actual.merge(attempt.target(), attempt.executed(), BigDecimal::add);
        }
        BigDecimal total = before.values().stream().reduce(ZERO, BigDecimal::add);
        var codes = new TreeSet<>(actual.keySet());
        codes.addAll(snapshot.targets().keySet());
        var funds = new TreeMap<String, Fund>();
        db.query("SELECT code,name,category FROM fund", rs -> {
            funds.put(rs.getString("code"), new Fund(rs.getString("name"), rs.getString("category")));
        });
        List<Row> rows = new ArrayList<>();
        for (String code : codes) {
            Fund fund = code.isEmpty() ? new Fund("现金", "现金") : funds.getOrDefault(code, new Fund(code, "未知"));
            if (code.isEmpty() && snapshot.cash().signum() == 0) continue;
            rows.add(row(code, fund.name(), fund.category(), before.getOrDefault(code, ZERO),
                    snapshot.targets().getOrDefault(code, ZERO), snapshot.weights().getOrDefault(code, ZERO),
                    actual.getOrDefault(code, ZERO), total));
        }
        BigDecimal remaining = rows.stream().map(r -> r.difference().negate().max(ZERO))
                .reduce(ZERO, BigDecimal::add);
        return new Result(root.id(), root.account(), root.status(), root.total(), executed,
                remaining, true, rows, categories(rows, total), attempts);
    }

    private Order rootOrder(long id) {
        var visited = new HashSet<Long>();
        while (visited.add(id)) {
            var orders = db.query("""
                    SELECT o.id,o.account_id,o.status,o.total_amount,i.order_id AS parent
                    FROM trade_order o
                    LEFT JOIN correction_record c ON c.new_order_id=o.id
                    LEFT JOIN settlement s ON s.id=c.settlement_id
                    LEFT JOIN trade_item i ON i.id=s.item_id
                    WHERE o.id=?
                    """, (rs, index) -> new Order(rs.getLong("id"), rs.getInt("account_id"),
                    rs.getString("status"), rs.getBigDecimal("total_amount"), rs.getObject("parent", Long.class)), id);
            if (orders.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交易单不存在");
            Order order = orders.getFirst();
            if (order.parent() == null) return order;
            id = order.parent();
        }
        throw new IllegalStateException("差错重发关系存在循环");
    }

    private List<Attempt> trace(Order root) {
        var pending = new ArrayDeque<Long>();
        var visited = new HashSet<Long>();
        var attempts = new ArrayList<Attempt>();
        pending.add(root.id());
        while (!pending.isEmpty()) {
            long id = pending.removeFirst();
            if (!visited.add(id)) throw new IllegalStateException("差错重发关系重复");
            var items = db.query("""
                    SELECT i.id,i.source_code,i.target_code,i.amount,i.item_status,
                           s.id AS settlement_id,s.executed,s.reason,c.new_order_id,p.settlement_id AS parent_id,
                           o.rejection
                    FROM trade_item i JOIN trade_order o ON o.id=i.order_id
                    LEFT JOIN settlement s ON s.item_id=i.id
                    LEFT JOIN correction_record c ON c.settlement_id=s.id
                    LEFT JOIN correction_record p ON p.new_order_id=o.id
                    WHERE i.order_id=? AND o.account_id=? ORDER BY i.id
                    """, (rs, index) -> new Attempt(id, rs.getLong("id"), rs.getObject("settlement_id", Long.class),
                    rs.getObject("parent_id", Long.class), rs.getString("source_code"), rs.getString("target_code"),
                    rs.getBigDecimal("amount"), rs.getBigDecimal("executed") == null ? ZERO : rs.getBigDecimal("executed"),
                    rs.getString("item_status"), rs.getString("reason") == null ? rs.getString("rejection") : rs.getString("reason"),
                    rs.getObject("new_order_id", Long.class)), id, root.account());
            for (Attempt item : items) {
                attempts.add(item);
                if (item.nextOrderId() != null) pending.add(item.nextOrderId());
            }
        }
        return attempts;
    }

    private Row row(String code, String name, String category, BigDecimal before, BigDecimal target,
                    BigDecimal weight, BigDecimal actual, BigDecimal total) {
        BigDecimal actualWeight = total.signum() == 0 ? ZERO : actual.divide(total, 10, RoundingMode.HALF_UP);
        return new Row(code, name, category, before, target, weight, actual, actualWeight, actual.subtract(target));
    }

    private List<Row> categories(List<Row> rows, BigDecimal total) {
        Map<String, Row> grouped = new TreeMap<>();
        for (Row r : rows) {
            grouped.merge(r.category(), r, (a, b) -> row("", a.category(), a.category(),
                    a.before().add(b.before()), a.target().add(b.target()), a.targetWeight().add(b.targetWeight()),
                    a.actual().add(b.actual()), total));
        }
        return List.copyOf(grouped.values());
    }
}
