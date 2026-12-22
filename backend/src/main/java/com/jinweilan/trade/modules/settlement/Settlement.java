package com.jinweilan.trade.modules.settlement;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record Settlement(long id, String executionId, long itemId, SettlementOutcome outcome,
                         BigDecimal executed, String reason, OffsetDateTime createdAt) {
}
