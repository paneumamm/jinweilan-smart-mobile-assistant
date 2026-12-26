package com.jinweilan.trade.modules.account_rebalance;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.account_rebalance.controller.AccountRebalanceController.CustomConfirmation;
import com.jinweilan.trade.modules.account_rebalance.controller.AccountRebalanceController.CustomDraft;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import com.jinweilan.trade.modules.order.RebalanceSnapshots;
import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.dto.PlanAccountOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.PlanScope;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

/** 自定义账户目标仅属于一次账户调仓计划，统一订单服务负责实际制单。 */
@Service
public class CustomAccountPlans {
    public record CustomPreview(AccountRebalancePreview preview, String previewHash) {}
    public record History(String planId, Map<String, BigDecimal> weights) {}
    private record Previous(int account, String advisor, String hash, boolean sameWeights) {}

    private final Accounts accounts;
    private final AccountRebalancePreviewService previews;
    private final TradeOrderCommandService commands;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final RebalanceSnapshots snapshots;

    public CustomAccountPlans(Accounts accounts, AccountRebalancePreviewService previews,
                              TradeOrderCommandService commands, JdbcTemplate db, ObjectMapper json,
                              RebalanceSnapshots snapshots) {
        this.snapshots = snapshots;
        this.accounts = accounts;
        this.previews = previews;
        this.commands = commands;
        this.db = db;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public CustomPreview preview(int account, CustomDraft draft) {
        return calculate(account, normalize(draft.weights()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Long> confirm(int account, CustomConfirmation input, String actor) {
        accounts.lock("ACCOUNT", account);
        accounts.find(account);
        Map<String, BigDecimal> weights = normalize(input.draft().weights());
        String planId = input.requestId().toString();
        String target = encode(weights);

        // 已创建的同一请求可安全重放，即使持仓已经通过交割发生变化。
        var previous = db.query("""
                SELECT p.subject_id, p.advisor, m.preview_hash,
                       m.target_weights=CAST(? AS JSON) AS same_weights
                FROM custom_account_plan m JOIN rebalance_plan p ON p.id=m.plan_id
                WHERE m.plan_id=?
                """, (rs, row) -> new Previous(rs.getInt("subject_id"), rs.getString("advisor"),
                rs.getString("preview_hash"), rs.getBoolean("same_weights")), target, planId);
        if (!previous.isEmpty()) {
            var saved = previous.getFirst();
            require(saved.account() == account && saved.advisor().equals(actor)
                    && saved.hash().equals(input.previewHash()) && saved.sameWeights(),
                    "请求编号已用于其他自定义调仓计划，请重新预览");
            return commands.createPlanOrders(request(account, input.requestId(), actor, List.of())).orderIds();
        }

        CustomPreview current = calculate(account, weights);
        require(current.previewHash().equals(input.previewHash()), "账户、基金或目标配置已变化，请重新预览");
        AccountRebalancePreview preview = current.preview();
        require(preview.executable(), String.join("；", preview.issues()));
        var items = preview.trades().stream()
                .map(trade -> new CreateTradeOrderItemRequest(trade.target(), trade.source(),
                        trade.source() == null ? TradeDirection.SUBSCRIBE : TradeDirection.CONVERT, trade.amount()))
                .toList();
        var proposal = new PlanAccountOrderRequest(account, OrderKind.valueOf(preview.kind()), items);
        var result = commands.createPlanOrders(request(account, input.requestId(), actor, List.of(proposal)));
        require(!result.duplicate(), "请求编号已用于其他调仓计划，请重新预览");
        var holdings = new TreeMap<String, BigDecimal>();
        for (var row : preview.rows()) {
            if (row.actualAmount().signum() > 0) holdings.put(row.fundCode(), row.actualAmount());
        }
        snapshots.save(result.orderIds().getFirst(), new Allocation(account, preview.cash(), holdings, weights));
        db.update("INSERT INTO custom_account_plan(plan_id,preview_hash,target_weights) VALUES (?,?,?)",
                planId, current.previewHash(), target);
        return result.orderIds();
    }

    @Transactional(readOnly = true)
    public List<History> history(int account) {
        accounts.find(account);
        return db.query("""
                SELECT m.plan_id, m.target_weights
                FROM custom_account_plan m JOIN rebalance_plan p ON p.id=m.plan_id
                WHERE p.scope='ACCOUNT' AND p.subject_id=?
                ORDER BY p.created_at DESC, m.plan_id DESC LIMIT 100
                """, (rs, row) -> new History(rs.getString("plan_id"), decodeWeights(rs.getString("target_weights"))),
                account);
    }

    public void requireStandardRequest(UUID requestId) {
        require(db.queryForObject("SELECT COUNT(*) FROM custom_account_plan WHERE plan_id=?",
                Integer.class, requestId.toString()) == 0, "请求编号已用于自定义账户调仓，请重新生成请求编号");
    }

    private CreatePlanOrdersRequest request(int account, UUID key, String actor, List<PlanAccountOrderRequest> orders) {
        return new CreatePlanOrdersRequest(PlanScope.ACCOUNT, account, actor, key, orders);
    }

    private CustomPreview calculate(int account, Map<String, BigDecimal> weights) {
        var result = previews.previewCustom(account, weights);
        return new CustomPreview(result, fingerprint(List.of(weights, result)));
    }

    private Map<String, BigDecimal> normalize(Map<String, BigDecimal> weights) {
        Map<String, BigDecimal> normalized = new TreeMap<>();
        weights.forEach((code, weight) -> {
            require(code.equals(code.trim()), "基金代码不能包含首尾空白");
            normalized.put(code, weight.stripTrailingZeros());
        });
        require(normalized.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .compareTo(BigDecimal.ONE) == 0, "目标权重合计必须为 100%");
        return normalized;
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法序列化账户调仓计划", ex);
        }
    }

    private Map<String, BigDecimal> decodeWeights(String value) {
        try {
            return json.readValue(value, new TypeReference<Map<String, BigDecimal>>() {});
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("无法读取账户调仓目标", ex);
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
}
