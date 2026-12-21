package com.jinweilan.trade.modules.account;

import java.math.BigDecimal;

/** 财富账户基础数据。 */
public record Account(int id, String name, int portfolioId, BigDecimal cash) {}
