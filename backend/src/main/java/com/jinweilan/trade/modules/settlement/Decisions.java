package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.*;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.position.Positions;
import com.jinweilan.trade.modules.account.Accounts;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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

    /**
     * 最外层执行事务固定 READ_COMMITTED：先用普通读定位订单所属账户（不持有订单锁），随后严格按
     * 财富账户行锁 → 交易单锁定读 的顺序复核。READ_COMMITTED 保证等待账户锁后，订单状态、持仓与基金
     * 复核都是最新已提交数据，不依赖 Spring 内层注解覆盖外层事务；HTTP/决策直接调用均由此方法开启最外层。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String decide(long id,String actor,TradingGateway.Scenario scenario,String rejection) {
        Integer locatedAccount=orders.findAccountId(id);
        require(locatedAccount!=null,"交易单不存在或已处理");
        // 与制单/计划批次相同：先锁账户，再锁订单；避免账户→订单 与 订单→账户 的环路等待。
        accounts.lock("ACCOUNT",locatedAccount);
        int account=orders.lock(id);
        require(account==locatedAccount,"交易单账户与锁定账户不一致");
        if (scenario==null) {
            require(rejection!=null && !rejection.isBlank(),"请填写驳回原因");
            orders.finish(id,actor,"REJECTED",rejection);
            return "REJECTED";
        }
        require(rejection==null,"下单不能同时驳回");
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
