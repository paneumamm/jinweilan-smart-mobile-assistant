package com.jinweilan.trade.modules.order;

import java.math.BigDecimal;

/** 一笔不可拆分的模拟转换。空来源表示建仓现金。 */
public record Leg(String source, String target, BigDecimal amount) {}
