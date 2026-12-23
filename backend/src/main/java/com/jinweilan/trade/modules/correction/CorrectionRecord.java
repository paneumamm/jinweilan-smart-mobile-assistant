package com.jinweilan.trade.modules.correction;

public record CorrectionRecord(long settlementId, long newOrderId, String advisor) {
}
