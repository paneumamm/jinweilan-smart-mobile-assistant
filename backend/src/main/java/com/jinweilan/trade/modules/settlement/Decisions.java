package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Decisions {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Accounts accounts;
    private final SettlementReceipts receipts;

    private final FundTradeValidator fundTradeValidator;
    private final SettlementRepository settlements;

    public Decisions(TradingGateway gateway, Orders orders, Accounts accounts, SettlementReceipts receipts,
                     FundTradeValidator fundTradeValidator, SettlementRepository settlements) {
        this.gateway = gateway;
        this.orders = orders;
        this.accounts = accounts;
        this.receipts = receipts;
        this.fundTradeValidator = fundTradeValidator;
        this.settlements = settlements;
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
        // 在提交网关前按当前基金状态复核，驳回不受申赎限制。
        var legs = settlements.findItems(id).stream()
                .map(item -> new Leg(item.sourceCode(), item.targetCode(), item.amount())).toList();
        fundTradeValidator.requireTradable(legs);
        var receipt = gateway.submitOrder(new TradingGateway.Instruction(id, scenario));
        var results = receipts.query(receipt);
        require(!results.isEmpty(), "无交割结果");
        require(results.size() > 1 || scenario != TradingGateway.Scenario.PARTIAL,
                "部分成功需要多笔明细");
        return receipts.ingest(id, results, actor);
    }
}
