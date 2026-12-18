package com.jinweilan.trade;

import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AllocationTest {
    @Test void residueIsConserved() {
        var plan = new Allocation(1,new BigDecimal("1.01"),Map.of(),
                Map.of("A",new BigDecimal(".5"),"B",new BigDecimal(".5")));
        assertFalse(plan.matches());
        assertEquals(new BigDecimal("0.50"),plan.trades().getFirst().amount());
        assertEquals(new BigDecimal("0.51"),plan.trades().getLast().amount());
    }

    @Test void balancedNeedsNoTrade() {
        var plan = new Allocation(2,BigDecimal.ZERO,Map.of("A",BigDecimal.TEN),Map.of("A",BigDecimal.ONE));
        assertTrue(plan.matches());
        assertTrue(plan.trades().isEmpty());
    }
}
