package com.jinweilan.trade.modules.account_rebalance.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * 指定账户的调仓预览（只读、不落库）：持仓与目标配置逐基金对比、偏差、交易指令及校验结果。
 * 目标金额口径与 Allocation.trades() 一致；确认时仍由 Plans 重新锁定账户并计算，本预览只用于展示与前置校验。
 */
public record AccountRebalancePreview(
        int accountId,
        String accountName,
        int portfolioId,
        BigDecimal cash,
        BigDecimal cashWeight,
        BigDecimal targetCash,
        BigDecimal totalAssets,
        boolean matches,
        String kind,
        List<Row> rows,
        List<Trade> trades,
        boolean hasPendingOrder,
        boolean executable,
        List<String> issues) {

    /** 单个基金的持仓/目标对比；status 为 BALANCED/UNDER/OVER/MISSING/EXTRA。 */
    public record Row(
            String fundCode,
            String fundName,
            String category,
            BigDecimal actualAmount,
            BigDecimal actualWeight,
            BigDecimal targetWeight,
            BigDecimal targetAmount,
            BigDecimal deviationAmount,
            BigDecimal deviationWeight,
            String status) {
    }

    /** 交易指令预览：amount 为调整金额，quantity 为按目标基金参考净值估算的份额。 */
    public record Trade(
            String source,
            String target,
            BigDecimal amount,
            BigDecimal referenceNetValue,
            BigDecimal quantity) {
    }
}
