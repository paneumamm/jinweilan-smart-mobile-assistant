package com.jinweilan.trade.modules.account_rebalance;

import com.jinweilan.trade.modules.account.Account;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview.Row;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview.Trade;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 单户调仓预览与前置校验：对比实际持仓和关联组合目标配置，计算目标金额/占比偏差及交易指令，
 * 校验组合权重、基金可交易状态、参考净值与估算份额、可用现金/持仓和待处理交易单，全程只读不留痕。
 */
@Service
public class AccountRebalancePreviewService {
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int WEIGHT_SCALE = 6;
    private static final int QUANTITY_SCALE = 4;
    private static final int MAX_LEGS = 200;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999.99");
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("9999999999999999.9999");

    private final AccountQueries queries;
    private final TradeOrderQueryService orderQueries;
    private final FundQueryService funds;
    private final FundTradeValidator validator;

    public AccountRebalancePreviewService(AccountQueries queries, TradeOrderQueryService orderQueries,
                                          FundQueryService funds, FundTradeValidator validator) {
        this.queries = queries;
        this.orderQueries = orderQueries;
        this.funds = funds;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public AccountRebalancePreview preview(int accountId) {
        Account account = queries.account(accountId);
        Allocation snapshot = queries.snapshot(accountId);
        return calculate(account, snapshot, snapshot.matches());
    }

    @Transactional(readOnly = true)
    public AccountRebalancePreview previewCustom(int accountId, Map<String, BigDecimal> weights) {
        Account account = queries.account(accountId);
        Allocation original = queries.snapshot(accountId);
        Allocation target = new Allocation(accountId, original.cash(), original.holdings(), weights);
        return calculate(account, target, original.matches());
    }

    private AccountRebalancePreview calculate(Account account, Allocation snapshot, boolean matchesStandard) {
        int accountId = account.id();
        Set<String> issues = new LinkedHashSet<>();

        Map<String, BigDecimal> holdings = new TreeMap<>(snapshot.holdings());
        Map<String, BigDecimal> weights = new TreeMap<>(snapshot.weights());
        BigDecimal totalAssets = snapshot.holdings().values().stream()
                .reduce(snapshot.cash(), BigDecimal::add);
        boolean weightsValid = weights.values().stream().reduce(ZERO, BigDecimal::add)
                .compareTo(ONE) == 0;
        if (!weightsValid) {
            issues.add("组合权重合计必须为 1");
        }

        List<Leg> legs = List.of();
        if (weightsValid) {
            try {
                legs = snapshot.trades();
            } catch (ResponseStatusException e) {
                issues.add(reason(e, "无法计算调仓指令"));
            }
        }
        if (legs.size() > MAX_LEGS) {
            issues.add("交易明细不能超过 200 条");
        }

        boolean pending = hasPendingOrder(accountId);
        if (pending) {
            issues.add("账户 " + accountId + " 有待处理交易单，请先处理后再调仓");
        }

        Set<String> codes = new TreeSet<>();
        codes.addAll(holdings.keySet());
        codes.addAll(weights.keySet());
        for (Leg leg : legs) {
            codes.add(leg.target());
            if (leg.source() != null) codes.add(leg.source());
        }
        Map<String, FundVO> fundMap = new LinkedHashMap<>();
        for (FundVO fund : funds.listByCodes(codes)) {
            fundMap.put(fund.code(), fund);
        }
        for (String code : codes) {
            FundVO fund = fundMap.get(code);
            if (fund == null) {
                issues.add("基金数据缺失: " + code);
                continue;
            }
            if (fund.netValue() == null || fund.netValue().signum() <= 0) {
                issues.add("基金缺少有效参考净值: " + code);
            }
        }

        // 目标金额由实际持仓叠加 Allocation 已算出的转换指令得到，复用同一套舍入口径，不另算一套目标金额。
        Map<String, BigDecimal> targetAmounts = new TreeMap<>(holdings);
        Map<String, BigDecimal> soldByFund = new TreeMap<>();
        BigDecimal cashOut = ZERO;
        BigDecimal tradeTotal = ZERO;
        BigDecimal targetCash = snapshot.cash();
        for (Leg leg : legs) {
            validateLeg(leg, fundMap, issues);
            tradeTotal = tradeTotal.add(leg.amount());
            if (leg.source() == null) {
                cashOut = cashOut.add(leg.amount());
                targetCash = targetCash.subtract(leg.amount());
            } else {
                soldByFund.merge(leg.source(), leg.amount(), BigDecimal::add);
                targetAmounts.merge(leg.source(), leg.amount().negate(), BigDecimal::add);
            }
            targetAmounts.merge(leg.target(), leg.amount(), BigDecimal::add);
        }
        if (tradeTotal.compareTo(MAX_AMOUNT) > 0) {
            issues.add("交易单总金额超出允许范围");
        }
        if (cashOut.compareTo(snapshot.cash()) > 0) {
            issues.add("可用现金不足");
        }
        for (var sold : soldByFund.entrySet()) {
            if (sold.getValue().compareTo(holdings.getOrDefault(sold.getKey(), ZERO)) > 0) {
                issues.add("可用持仓不足，无法调出: " + sold.getKey());
            }
        }
        if (legs.isEmpty() && weightsValid) {
            issues.add(totalAssets.signum() == 0
                    ? "账户资产为 0，无需调仓"
                    : "当前持仓与目标配置无差异，无需调仓");
        }
        if (!legs.isEmpty()) {
            try {
                validator.requireTradable(legs);
            } catch (ResponseStatusException e) {
                issues.add(reason(e, "基金交易限制校验失败"));
            }
        }

        List<Row> rows = new ArrayList<>();
        for (String code : codes) {
            BigDecimal actual = holdings.getOrDefault(code, ZERO);
            BigDecimal target = targetAmounts.getOrDefault(code, actual);
            BigDecimal targetWeight = weights.getOrDefault(code, ZERO);
            BigDecimal actualWeight = weight(actual, totalAssets);
            FundVO fund = fundMap.get(code);
            rows.add(new Row(
                    code,
                    fund == null ? code : fund.name(),
                    fund == null ? "—" : fund.category(),
                    money(actual),
                    actualWeight,
                    targetWeight,
                    money(target),
                    money(target.subtract(actual)),
                    targetWeight.subtract(actualWeight).setScale(WEIGHT_SCALE, RoundingMode.HALF_UP),
                    status(actual, target, targetWeight)));
        }

        List<Trade> trades = new ArrayList<>();
        for (Leg leg : legs) {
            FundVO target = fundMap.get(leg.target());
            BigDecimal netValue = target == null ? null : target.netValue();
            BigDecimal quantity = netValue == null || netValue.signum() <= 0
                    ? null
                    : leg.amount().divide(netValue, QUANTITY_SCALE, RoundingMode.HALF_UP);
            trades.add(new Trade(leg.source(), leg.target(), money(leg.amount()), netValue, quantity));
        }

        String kind = weightsValid && !legs.isEmpty()
                ? (holdings.isEmpty() ? "OPEN" : "REBALANCE")
                : "NONE";
        boolean executable = issues.isEmpty() && !legs.isEmpty() && !pending;
        return new AccountRebalancePreview(account.id(), account.name(), account.portfolioId(),
                money(snapshot.cash()), weight(snapshot.cash(), totalAssets), money(targetCash),
                money(totalAssets), matchesStandard, kind, List.copyOf(rows), List.copyOf(trades),
                pending, executable, List.copyOf(issues));
    }

    private void validateLeg(Leg leg, Map<String, FundVO> fundMap, Set<String> issues) {
        BigDecimal amount = leg.amount();
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            issues.add("调整金额必须大于 0 且最多保留两位小数: " + leg.target());
            return;
        }
        if (amount.compareTo(MAX_AMOUNT) > 0) {
            issues.add("调整金额超出允许范围: " + leg.target());
            return;
        }
        FundVO target = fundMap.get(leg.target());
        if (target != null && target.netValue() != null && target.netValue().signum() > 0) {
            BigDecimal quantity = amount.divide(target.netValue(), QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (quantity.signum() <= 0) {
                issues.add("按参考净值折算的份额低于最小精度: " + leg.target());
            } else if (quantity.compareTo(MAX_QUANTITY) > 0) {
                issues.add("按参考净值折算的份额超出允许范围: " + leg.target());
            }
        }
    }

    private boolean hasPendingOrder(int accountId) {
        TradeOrderQueryRequest request = new TradeOrderQueryRequest();
        request.setAccountId(accountId);
        request.setStatus(OrderStatus.PENDING);
        request.setPage(1);
        request.setSize(1);
        return orderQueries.queryOrders(request).total() > 0;
    }

    private static String status(BigDecimal actual, BigDecimal target, BigDecimal targetWeight) {
        if (targetWeight.signum() == 0) return actual.signum() == 0 ? "BALANCED" : "EXTRA";
        if (actual.signum() == 0) return "MISSING";
        if (actual.compareTo(target) == 0) return "BALANCED";
        return target.compareTo(actual) > 0 ? "UNDER" : "OVER";
    }

    private static BigDecimal weight(BigDecimal amount, BigDecimal total) {
        if (total.signum() == 0) return ZERO.setScale(WEIGHT_SCALE, RoundingMode.HALF_UP);
        return amount.divide(total, WEIGHT_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String reason(ResponseStatusException e, String fallback) {
        return e.getReason() == null || e.getReason().isBlank() ? fallback : e.getReason();
    }
}
