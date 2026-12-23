package com.jinweilan.trade.modules.correction;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CorrectionView(long settlementId, long originalOrderId, int accountId,
                             String accountName, String sourceCode, String sourceName,
                             String originalTargetCode, String originalTargetName, String category,
                             BigDecimal amount, BigDecimal executed, String reason,
                             OffsetDateTime settledAt, long newOrderId, String targetCode,
                             String targetName, String advisor, OffsetDateTime retryCreatedAt,
                             CorrectionStatus status) {
}
