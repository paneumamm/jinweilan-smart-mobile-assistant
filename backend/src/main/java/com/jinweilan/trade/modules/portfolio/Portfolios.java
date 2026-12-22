package com.jinweilan.trade.modules.portfolio;

import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import java.util.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class Portfolios {
    private final JdbcTemplate db;
    public Portfolios(JdbcTemplate db) { this.db=db; }

    public void replaceWeights(int portfolio, Map<String, BigDecimal> weights) {
        db.update("DELETE FROM portfolio_component WHERE portfolio_id=?", portfolio);
        weights.forEach((code, weight) -> db.update(
                "INSERT INTO portfolio_component(portfolio_id,fund_code,weight) VALUES (?,?,?)",
                portfolio, code, weight));
    }

    public Allocation snapshot(int account) {
        var holdings = new TreeMap<String,BigDecimal>();
        var weights = new TreeMap<String,BigDecimal>();
        db.query("SELECT fund_code,amount FROM holding WHERE account_id=? AND amount>0",
                rs -> { holdings.put(rs.getString(1),rs.getBigDecimal(2)); },account);
        db.query("""
            SELECT fund_code,weight FROM portfolio_component p JOIN wealth_account a
            ON p.portfolio_id=a.portfolio_id WHERE a.id=?
            """,rs -> { weights.put(rs.getString(1),rs.getBigDecimal(2)); },account);
        return new Allocation(account,db.queryForObject("SELECT cash FROM wealth_account WHERE id=?",
                BigDecimal.class,account),holdings,weights);
    }
}
