package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.position.Positions;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

/**
 * 模拟交易后台回执的接收适配：整单原子入账、相同回执幂等、相同执行号内容冲突和重复明细拦截。
 * 对外交易状态接口仍由 {@link Decisions} 调用 {@link TradingGateway}；本服务只处理查询到的回执。
 */
@Service
public class SettlementReceipts {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Accounts accounts;
    private final Positions positions;
    private final SettlementRepository settlements;

    public SettlementReceipts(TradingGateway gateway, Orders orders, Accounts accounts,
                              Positions positions, SettlementRepository settlements) {
        this.gateway = gateway;
        this.orders = orders;
        this.accounts = accounts;
        this.positions = positions;
        this.settlements = settlements;
    }

    /** 与教学后台确认的执行回执契约：提交返回回执引用，再按引用查询逐笔明细。 */
    public List<TradingGateway.Execution> query(TradingGateway.Receipt reference) {
        return gateway.queryExecutionResult(reference);
    }

    @Transactional
    public String ingest(long orderId, List<TradingGateway.Execution> results, String actor) {
        require(results != null && !results.isEmpty(), "无交割结果");
        // Phase 5 / PR #4 统一锁序：先无锁定位所属账户，再账户行锁、最后订单锁定读；与制单并发不再反向等待。
        Integer locatedAccount = orders.findAccountId(orderId);
        require(locatedAccount != null, "交易单不存在或已处理");
        accounts.lock("ACCOUNT", locatedAccount);
        Orders.OrderState order = orders.lockForResult(orderId);
        require(order.accountId() == locatedAccount, "交易单账户与锁定账户不一致");
        require(!"REJECTED".equals(order.status()), "交易单已驳回，不能接收交割回执");

        List<SettlementItem> items = settlements.findItems(orderId);
        require(!items.isEmpty(), "交易单无交割明细");
        Map<Long, SettlementItem> itemById = new HashMap<>();
        for (SettlementItem item : items) itemById.put(item.itemId(), item);

        LinkedHashMap<String, TradingGateway.Execution> incoming = normalize(results, itemById);
        List<Settlement> existing = settlements.findByOrderId(orderId);
        Map<String, Settlement> existingByExecution = new HashMap<>();
        Map<Long, Settlement> existingByItem = new HashMap<>();
        for (Settlement settlement : existing) {
            existingByExecution.put(settlement.executionId(), settlement);
            existingByItem.put(settlement.itemId(), settlement);
        }

        Set<Long> claimedItems = new HashSet<>(existingByItem.keySet());
        for (TradingGateway.Execution execution : incoming.values()) {
            Settlement recorded = existingByExecution.get(execution.executionId());
            if (recorded != null) {
                require(sameReceipt(recorded, execution), "同一执行编号的回执内容冲突");
                continue;
            }
            require(!existingByItem.containsKey(execution.itemId()),
                    "交易明细已有交割记录，拒绝重复入账");
            require(claimedItems.add(execution.itemId()), "同一交割明细存在多条执行回执");

            SettlementOutcome outcome = execution.success()
                    ? SettlementOutcome.SUCCESS : SettlementOutcome.FAIL;
            settlements.insert(execution.executionId(), execution.itemId(), outcome,
                    execution.amount(), normalizeReason(execution.reason()));
            orders.recordItemResult(orderId, execution.itemId(), outcome.name());
            if (execution.success()) {
                SettlementItem item = itemById.get(execution.itemId());
                positions.transfer(order.accountId(), new Leg(item.sourceCode(), item.targetCode(), item.amount()));
            }
        }

        List<Settlement> completed = settlements.findByOrderId(orderId);
        require(completed.size() == items.size()
                        && completed.stream().allMatch(s -> itemById.containsKey(s.itemId())),
                "交割回执不完整");
        int successes = (int) completed.stream()
                .filter(s -> s.outcome() == SettlementOutcome.SUCCESS).count();
        String status = successes == 0 ? "FAIL"
                : successes == completed.size() ? "SUCCESS" : "PARTIAL";
        if ("PENDING".equals(order.status())) {
            require(actor != null && !actor.isBlank(), "缺少操作人");
            orders.finish(orderId, actor, status, null);
        } else {
            require(order.status().equals(status), "交易单状态与交割记录不一致");
        }
        return status;
    }

    private static LinkedHashMap<String, TradingGateway.Execution> normalize(
            List<TradingGateway.Execution> results, Map<Long, SettlementItem> items) {
        LinkedHashMap<String, TradingGateway.Execution> unique = new LinkedHashMap<>();
        for (TradingGateway.Execution raw : results) {
            require(raw != null, "交割回执为空");
            String executionId = raw.executionId() == null ? null : raw.executionId().trim();
            require(executionId != null && !executionId.isEmpty() && executionId.length() <= 80,
                    "执行编号无效");
            SettlementItem item = items.get(raw.itemId());
            require(item != null, "回执明细不属于该交易单");
            require(raw.amount() != null && raw.amount().signum() >= 0, "执行金额无效");
            String reason = normalizeReason(raw.reason());
            require(reason == null || reason.length() <= 200, "失败原因过长");
            if (raw.success()) {
                require(raw.amount().compareTo(item.amount()) == 0, "执行金额不符");
            } else {
                require(raw.amount().compareTo(BigDecimal.ZERO) == 0, "失败回执执行金额应为零");
                require(reason != null, "失败回执需提供原因");
            }
            TradingGateway.Execution normalized = new TradingGateway.Execution(
                    executionId, raw.itemId(), raw.success(), raw.amount(), reason);
            TradingGateway.Execution prior = unique.putIfAbsent(executionId, normalized);
            if (prior != null) {
                require(sameReceipt(prior, normalized), "同一执行编号的回执内容冲突");
            }
        }
        return unique;
    }

    private static boolean sameReceipt(Settlement settlement, TradingGateway.Execution execution) {
        return settlement.itemId() == execution.itemId()
                && settlement.outcome() == (execution.success()
                        ? SettlementOutcome.SUCCESS : SettlementOutcome.FAIL)
                && settlement.executed().compareTo(execution.amount()) == 0
                && Objects.equals(normalizeReason(settlement.reason()), normalizeReason(execution.reason()));
    }

    private static boolean sameReceipt(TradingGateway.Execution first,
                                       TradingGateway.Execution second) {
        return first.itemId() == second.itemId()
                && first.success() == second.success()
                && first.amount().compareTo(second.amount()) == 0
                && Objects.equals(normalizeReason(first.reason()), normalizeReason(second.reason()));
    }

    private static String normalizeReason(String reason) {
        if (reason == null) return null;
        String trimmed = reason.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
