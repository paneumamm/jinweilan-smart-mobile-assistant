package com.jinweilan.trade.modules.portfolio_rebalance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.order.RebalanceSnapshots;
import com.jinweilan.trade.modules.portfolio.Portfolios;
import com.jinweilan.trade.modules.portfolio_rebalance.ManualPlanController.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class ManualPlans {
    public record Row(int account, BigDecimal cash, Map<String,BigDecimal> before,
                      Map<String,BigDecimal> after, List<TradePreview> trades) {}
    public record Preview(List<Row> rows, List<Integer> excluded, String previewHash) {}

    private final Accounts accounts;
    private final Portfolios portfolios;
    private final Orders orders;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final RebalanceSnapshots snapshots;

    public ManualPlans(Accounts accounts, Portfolios portfolios, Orders orders,
                       JdbcTemplate db, ObjectMapper json, RebalanceSnapshots snapshots) {
        this.snapshots = snapshots;
        this.accounts = accounts;
        this.portfolios = portfolios;
        this.orders = orders;
        this.db = db;
        this.json = json;
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private String fingerprint(Object value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(encode(value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Map<String,BigDecimal> normalized(Map<String,BigDecimal> weights) {
        Map<String,BigDecimal> result = new TreeMap<>();
        weights.forEach((code, weight) -> result.put(code, weight.stripTrailingZeros()));
        return result;
    }

    @Transactional(readOnly=true)
    public Preview preview(Draft draft) {
        var ids = db.queryForList("SELECT id FROM wealth_account WHERE portfolio_id=? ORDER BY id",
                Integer.class, draft.portfolio());
        return calculate(draft, ids);
    }

    private Preview calculate(Draft draft, List<Integer> ids) {
        require(!ids.isEmpty(), "组合不存在或没有关联账户");
        var target = normalized(draft.weights());
        var original = normalized(draft.original());
        require(target.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .compareTo(BigDecimal.ONE) == 0, "目标权重合计必须为 100%");
        var prices = new HashMap<String, BigDecimal>();
        db.query("SELECT code, net_value FROM fund", rs -> {
            prices.put(rs.getString("code"), rs.getBigDecimal("net_value"));
        });
        require(prices.keySet().containsAll(target.keySet()), "目标中含有基金池以外的基金");
        List<Row> rows = new ArrayList<>();
        List<Integer> excluded = new ArrayList<>();
        for (int id : ids) {
            var current = portfolios.snapshot(id);
            require(normalized(current.weights()).equals(original), "标准组合已变更，请返回并刷新");
            // Match against the existing composition before applying additions or removals.
            if (!current.matches()) {
                excluded.add(id);
                continue;
            }
            var proposed = new Allocation(id, current.cash(), current.holdings(), target);
            rows.add(new Row(id, current.cash(), current.holdings(),
                    proposed.targetAmounts(), proposed.trades().stream()
                            .map(leg -> TradePreview.from(leg, prices)).toList()));
        }
        var hash = fingerprint(List.of(draft.portfolio(), original, target, rows, excluded));
        return new Preview(rows, excluded, hash);
    }

    @Transactional
    public List<Long> confirm(Confirmation input, String actor) {
        Draft draft = input.draft();
        var ids = accounts.lock("PORTFOLIO", draft.portfolio());
        String plan = input.requestId().toString();
        String original = encode(normalized(draft.original()));
        String target = encode(normalized(draft.weights()));
        var previous = db.queryForList("""
                SELECT m.preview_hash FROM manual_portfolio_plan m JOIN rebalance_plan p ON p.id=m.plan_id
                WHERE p.id=? AND p.advisor=? AND p.subject_id=?
                  AND m.previous_weights=CAST(? AS JSON) AND m.target_weights=CAST(? AS JSON)
                """, String.class, plan, actor, draft.portfolio(), original, target);
        if (!previous.isEmpty()) {
            require(previous.getFirst().equals(input.previewHash()), "请求编号已使用，请重新预览");
            return db.queryForList("SELECT id FROM trade_order WHERE plan_id=? ORDER BY id", Long.class, plan);
        }
        var preview = calculate(draft, ids);
        require(preview.previewHash().equals(input.previewHash()), "账户或目标已变化，请重新预览");
        var pending = db.queryForList("""
                SELECT o.account_id FROM trade_order o JOIN wealth_account a ON a.id=o.account_id
                WHERE a.portfolio_id=? AND o.status='PENDING'
                """, Integer.class, draft.portfolio());
        require(pending.isEmpty(), "以下账户有待处理交易单，请先处理：" + pending);
        var candidates = preview.rows().stream().filter(row -> !row.trades().isEmpty()).toList();
        require(!candidates.isEmpty(), "没有匹配且需要调整的账户");
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,'PORTFOLIO',?,?)",
                plan, draft.portfolio(), actor);
        db.update("""
                INSERT INTO manual_portfolio_plan(plan_id,preview_hash,previous_weights,target_weights)
                VALUES (?,?,?,?)
                """, plan, preview.previewHash(), original, target);
        List<Long> result = new ArrayList<>();
        for (Row row : candidates) {
            var legs = row.trades().stream().map(TradePreview::toLeg).toList();
            long order = orders.create(row.account(), plan, "REBALANCE", legs, actor);
            snapshots.save(order, new Allocation(row.account(), row.cash(), row.before(), draft.weights()));
            result.add(order);
        }
        portfolios.replaceWeights(draft.portfolio(), draft.weights());
        return result;
    }
}
