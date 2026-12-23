package com.jinweilan.trade.modules.settlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record SettlementView(long settlementId, String executionId, long itemId, long orderId,
                             String orderKind, int accountId, String accountName,
                             String sourceCode, String sourceName, String targetCode, String targetName,
                             String category, BigDecimal amount, SettlementOutcome outcome,
                             BigDecimal executed, String reason, OffsetDateTime settledAt,
                             Long newOrderId, String retryStatus, String retryAdvisor,
                             OffsetDateTime retriedAt) {
}
