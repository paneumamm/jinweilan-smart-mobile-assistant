package com.jinweilan.trade.modules.fund.vo;

import com.jinweilan.trade.modules.fund.enums.FundRiskLevel;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** 基金对外只读模型，不直接暴露 Mapper 实体。 */
public record FundVO(
        String code,
        String name,
        String category,
        FundRiskLevel riskLevel,
        BigDecimal netValue,
        LocalDate netValueDate,
        FundTradeStatus subscriptionStatus,
        FundTradeStatus redemptionStatus,
        FundStatus status,
        Instant createdAt,
        Instant updatedAt) {
}
