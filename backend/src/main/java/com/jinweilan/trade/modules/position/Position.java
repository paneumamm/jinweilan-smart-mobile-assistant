package com.jinweilan.trade.modules.position;

import java.math.BigDecimal;

/** 账户持仓明细，仅表示正余额持仓。 */
public record Position(String fundCode, String fundName, String category, BigDecimal amount) {}
