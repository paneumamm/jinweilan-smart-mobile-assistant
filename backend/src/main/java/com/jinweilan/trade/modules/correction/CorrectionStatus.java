package com.jinweilan.trade.modules.correction;

public enum CorrectionStatus {
    PENDING,
    SUCCESS,
    PARTIAL,
    FAIL,
    REJECTED;

    public static CorrectionStatus fromOrderStatus(String status) {
        if (status == null) return null;
        try {
            return valueOf(status);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("未知交易单状态: " + status, exception);
        }
    }
}
