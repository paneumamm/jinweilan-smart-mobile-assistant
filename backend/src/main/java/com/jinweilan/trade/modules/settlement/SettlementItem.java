package com.jinweilan.trade.modules.settlement;

import java.math.BigDecimal;

/** 交易单中的待交割指令，用于回执归属与金额核对。 */
public record SettlementItem(long itemId, String sourceCode, String targetCode, BigDecimal amount) {
}
