package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Orders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Decisions {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Accounts accounts;
    private final SettlementReceipts receipts;

    public Decisions(TradingGateway gateway, Orders orders, Accounts accounts, SettlementReceipts receipts) {
        this.gateway = gateway;
        this.orders = orders;
        this.accounts = accounts;
        this.receipts = receipts;
    }

    @Transactional
    public String decide(long id, String actor, TradingGateway.Scenario scenario, String rejection) {
        int account = orders.lock(id);
        if (scenario == null) {
            require(rejection != null && !rejection.isBlank(), "请填写驳回原因");
            orders.finish(id, actor, "REJECTED", rejection);
            return "REJECTED";
        }
        require(rejection == null, "下单不能同时驳回");
        accounts.lock("ACCOUNT", account);
        var receipt = gateway.submitOrder(new TradingGateway.Instruction(id, scenario));
        var results = receipts.query(receipt);
        require(!results.isEmpty(), "无交割结果");
        require(results.size() > 1 || scenario != TradingGateway.Scenario.PARTIAL,
                "部分成功需要多笔明细");
        return receipts.ingest(id, results, actor);
    }
}
