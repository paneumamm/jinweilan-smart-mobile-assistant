package com.jinweilan.trade.modules.fund.dto;

import com.jinweilan.trade.modules.fund.enums.FundRiskLevel;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import java.time.LocalDate;

/** 基金查询条件，所有字段均可为空；category 即基金类型。 */
public record FundQueryRequest(
        String code,
        String category,
        FundRiskLevel riskLevel,
        FundStatus status,
        FundTradeStatus subscriptionStatus,
        FundTradeStatus redemptionStatus,
        LocalDate netValueDate) {
}
