package com.jinweilan.trade.modules.portfolio_rebalance;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.portfolio.Portfolios;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Plans {
    private final Accounts accounts;
    private final Portfolios portfolios;
    private final Orders orders;
    private final JdbcTemplate db;

    public Plans(Accounts accounts, Portfolios portfolios, Orders orders, JdbcTemplate db) {
        this.accounts=accounts;
        this.portfolios=portfolios;
        this.orders=orders;
        this.db=db;
    }

    @Transactional
    public List<Long> create(String scope, int subject, UUID key, String actor) {
        var ids = accounts.lock(scope,subject);
        String plan=key.toString();
        var existing=db.queryForList("""
                SELECT o.id FROM trade_order o JOIN rebalance_plan p ON p.id=o.plan_id
                WHERE p.id=? AND p.scope=? AND p.subject_id=? AND p.advisor=? ORDER BY o.id
                """,Long.class,plan,scope,subject,actor);
        if (!existing.isEmpty()) return existing;
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                plan,scope,subject,actor);
        List<Long> result = new ArrayList<>();
        for (int account:ids) {
            var snapshot=portfolios.snapshot(account);
            if ("PORTFOLIO".equals(scope) && !snapshot.matches()) continue;
            var legs=snapshot.trades();
            if (!legs.isEmpty()) {
                result.add(orders.create(account,plan,snapshot.holdings().isEmpty()?"OPEN":"REBALANCE",legs,actor));
            }
        }
        require(!result.isEmpty(),"没有匹配且需要调整的账户");
        return result;
    }
}
