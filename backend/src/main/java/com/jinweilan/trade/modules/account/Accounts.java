package com.jinweilan.trade.modules.account;

import java.util.List;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Accounts {
    private final JdbcTemplate db;
    public Accounts(JdbcTemplate db) { this.db = db; }

    public List<Account> list() {
        return db.query("SELECT id,name,portfolio_id,cash FROM wealth_account ORDER BY id",
                (rs, i) -> new Account(rs.getInt("id"), rs.getString("name"),
                        rs.getInt("portfolio_id"), rs.getBigDecimal("cash")));
    }

    public Account find(int id) {
        var rows = db.query("SELECT id,name,portfolio_id,cash FROM wealth_account WHERE id=?",
                (rs, i) -> new Account(rs.getInt("id"), rs.getString("name"),
                        rs.getInt("portfolio_id"), rs.getBigDecimal("cash")), id);
        require(!rows.isEmpty(), "财富账户不存在");
        return rows.getFirst();
    }

    public List<Integer> lock(String scope, int id) {
        String criterion = scope.equals("ACCOUNT") ? "id" : "portfolio_id";
        return db.queryForList("SELECT id FROM wealth_account WHERE " + criterion + "=? ORDER BY id FOR UPDATE",
                Integer.class, id);
    }

    public void debit(int account, BigDecimal amount) {
        require(db.update("UPDATE wealth_account SET cash=cash-? WHERE id=? AND cash>=?",
                amount, account, amount)==1, "可用现金不足");
    }
}
