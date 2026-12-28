package com.jinweilan.trade.modules.system.controller;

import java.util.*;
import java.math.BigDecimal;
import com.jinweilan.trade.modules.fund.service.FundNavHistory;
import com.jinweilan.trade.modules.portfolio_rebalance.TradePreview;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.portfolio.Portfolios;

@RestController
public class Workspace {
    private final JdbcTemplate db;
    private final Portfolios portfolios;
    private final boolean demoResetAvailable;
    private final FundNavHistory navHistory;
    public Workspace(JdbcTemplate db, Portfolios portfolios, Environment env, FundNavHistory navHistory) {
        this.navHistory = navHistory;
        this.db = db;
        this.portfolios = portfolios;
        this.demoResetAvailable = env.acceptsProfiles(Profiles.of("dev & !prod"));
    }

    @GetMapping("/api/workspace")
    @Transactional(readOnly=true)
    public ApiResponse<Map<String,Object>> load() {
        var data=new LinkedHashMap<String,Object>();
        data.put("demoResetAvailable", demoResetAvailable);
        var funds = navHistory.catalog();
        data.put("funds", funds);
        var prices = new HashMap<String, BigDecimal>();
        for (var fund : funds) {
            prices.put((String) fund.get("code"), (BigDecimal) fund.get("net_value"));
        }
        data.put("portfolios",db.queryForList("SELECT * FROM portfolio ORDER BY id"));
        var accounts=db.queryForList("SELECT id,name,portfolio_id FROM wealth_account ORDER BY id");
        for (var account:accounts) {
            var snapshot=portfolios.snapshot((Integer)account.get("id"));
            account.put("snapshot",snapshot);
            account.put("matches",snapshot.matches());
            account.put("preview", snapshot.trades().stream().map(leg -> TradePreview.from(leg, prices)).toList());
        }
        data.put("accounts",accounts);
        data.put("orders",db.queryForList("""
            SELECT o.*,p.scope FROM trade_order o LEFT JOIN rebalance_plan p ON p.id=o.plan_id ORDER BY o.id DESC
            """));
        data.put("items",db.queryForList("""
            SELECT i.*,s.id settlement_id,s.reason,s.outcome,s.executed,s.created_at settled_at,c.new_order_id
            FROM trade_item i LEFT JOIN settlement s ON i.id=s.item_id
            LEFT JOIN correction_record c ON s.id=c.settlement_id ORDER BY i.id DESC
            """));
        data.put("logs",db.queryForList("SELECT * FROM operation_log ORDER BY id DESC"));
        return ApiResponse.ok(data);
    }
}
