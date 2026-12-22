package com.jinweilan.trade.modules.order.enums;

/** 交易来源：建仓、组合调仓、账户调仓、差错处理。 */
public enum OrderSourceType {
    OPEN, PORTFOLIO_REBALANCE, ACCOUNT_REBALANCE, CORRECTION
}
