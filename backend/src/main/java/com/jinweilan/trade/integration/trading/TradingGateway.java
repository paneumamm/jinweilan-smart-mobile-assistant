package com.jinweilan.trade.integration.trading;

import java.util.List;
import java.math.BigDecimal;

public interface TradingGateway {
    enum Scenario { SUCCESS, FAIL, PARTIAL, TIMEOUT }
    record Instruction(long orderId, Scenario scenario) {}
    record Receipt(long orderId, Scenario scenario) {}
    record Execution(String executionId, long itemId, boolean success, BigDecimal amount, String reason) {}
    Receipt submitOrder(Instruction instruction);
    List<Execution> queryExecutionResult(Receipt reference);
}
