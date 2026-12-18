package com.jinweilan.trade.modules.position;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Leg;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Positions {
    private final JdbcTemplate db;
    private final Accounts accounts;
    public Positions(JdbcTemplate db, Accounts accounts) {
        this.db=db;
        this.accounts=accounts;
    }

    public void transfer(int account, Leg leg) {
        if (leg.source()==null) {
            accounts.debit(account, leg.amount());
        } else {
            require(db.update("""
                UPDATE holding SET amount=amount-? WHERE account_id=? AND fund_code=? AND amount>=?
                """, leg.amount(),account,leg.source(),leg.amount())==1, "持仓已变化，无法划出");
        }
        db.update("""
            INSERT INTO holding(account_id,fund_code,amount) VALUES (?,?,?)
            ON DUPLICATE KEY UPDATE amount=amount+?
            """, account,leg.target(),leg.amount(),leg.amount());
    }
}
