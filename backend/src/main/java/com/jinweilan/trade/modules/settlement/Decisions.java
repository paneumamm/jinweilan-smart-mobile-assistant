package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.*;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.position.Positions;
import com.jinweilan.trade.modules.account.Accounts;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Decisions {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Positions positions;
    private final Accounts accounts;
    private final JdbcTemplate db;
    private final FundTradeValidator fundTradeValidator;
    public Decisions(TradingGateway gateway,Orders orders,Positions positions,Accounts accounts,JdbcTemplate db,
                     FundTradeValidator fundTradeValidator) {
        this.gateway=gateway;
        this.orders=orders;
        this.positions=positions;
        this.accounts=accounts;
        this.db=db;
        this.fundTradeValidator=fundTradeValidator;
    }

    @Transactional
    public String decide(long id,String actor,TradingGateway.Scenario scenario,String rejection) {
        int account=orders.lock(id);
        if (scenario==null) {
            require(rejection!=null && !rejection.isBlank(),"请填写驳回原因");
            orders.finish(id,actor,"REJECTED",rejection);
            return "REJECTED";
        }
        require(rejection==null,"下单不能同时驳回");
        accounts.lock("ACCOUNT",account);
        // 执行前按当前基金状态复核；任一明细已停用/暂停申赎则事务回滚，订单仍待处理，禁止持仓变动。
        var legs=db.query("SELECT source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id",
                (rs,i)->new Leg(rs.getString("source_code"),rs.getString("target_code"),rs.getBigDecimal("amount")),id);
        fundTradeValidator.requireTradable(legs);
        var receipt=gateway.submitOrder(new TradingGateway.Instruction(id,scenario));
        var results=gateway.queryExecutionResult(receipt);
        require(!results.isEmpty(),"无交割结果");
        require(results.size()>1 || scenario!=TradingGateway.Scenario.PARTIAL,"部分成功需要多笔明细");
        int successes=0;
        for (var execution:results) {
            Leg leg=db.queryForObject("SELECT * FROM trade_item WHERE id=? AND order_id=?",
                    (rs,i)->new Leg(rs.getString("source_code"),rs.getString("target_code"),
                            rs.getBigDecimal("amount")),execution.itemId(),id);
            String outcome=execution.success()?"SUCCESS":"FAIL";
            db.update("""
                INSERT INTO settlement(execution_id,item_id,outcome,executed,reason) VALUES (?,?,?,?,?)
                """,execution.executionId(),execution.itemId(),outcome,execution.amount(),execution.reason());
            db.update("UPDATE trade_item SET item_status=? WHERE id=?",outcome,execution.itemId());
            if (execution.success()) {
                require(leg.amount().compareTo(execution.amount())==0,"执行金额不符");
                positions.transfer(account,leg);
                successes++;
            }
        }
        String status=successes==0?"FAIL":successes==results.size()?"SUCCESS":"PARTIAL";
        orders.finish(id,actor,status,null);
        return status;
    }
}
