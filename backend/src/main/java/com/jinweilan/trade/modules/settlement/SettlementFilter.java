package com.jinweilan.trade.modules.settlement;

public record SettlementFilter(Integer account, String outcome, String kind, String fundCode,
                               String category, Boolean retried, int page, int size) {
}
