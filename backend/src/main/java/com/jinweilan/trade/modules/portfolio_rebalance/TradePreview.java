package com.jinweilan.trade.modules.portfolio_rebalance;

import com.jinweilan.trade.modules.order.Leg;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

public record TradePreview(String source, String target, BigDecimal amount,
                           BigDecimal referenceNetValue, BigDecimal quantity) {
    public static TradePreview from(Leg leg, Map<String, BigDecimal> prices) {
        BigDecimal price = prices.get(leg.target());
        BigDecimal quantity = price == null || price.signum() <= 0 ? null
                : leg.amount().divide(price, 4, RoundingMode.HALF_UP);
        return new TradePreview(leg.source(), leg.target(), leg.amount(), price, quantity);
    }

    public Leg toLeg() {
        return new Leg(source, target, amount);
    }
}
