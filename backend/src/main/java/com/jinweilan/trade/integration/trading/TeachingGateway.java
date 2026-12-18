package com.jinweilan.trade.integration.trading;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static com.jinweilan.trade.common.Conflict.require;

@Component
public record TeachingGateway(JdbcTemplate db) implements TradingGateway {
    public Receipt submitOrder(Instruction instruction) {
        require(instruction.scenario()!=Scenario.TIMEOUT,"模拟超时，未执行。交易单保留待处理状态");
        return new Receipt(instruction.orderId(),instruction.scenario());
    }

    public List<Execution> queryExecutionResult(Receipt receipt) {
        return db.query("SELECT id,amount FROM trade_item WHERE order_id=? ORDER BY id",(rs,index)->{
            boolean success = receipt.scenario()==Scenario.SUCCESS ||
                    (receipt.scenario()==Scenario.PARTIAL && index==0);
            long id=rs.getLong("id");
            return new Execution("SIM-"+id,id,success,success?rs.getBigDecimal("amount"):BigDecimal.ZERO,
                    success?null:"模拟目标基金暂停申购");
        },receipt.orderId());
    }
}
