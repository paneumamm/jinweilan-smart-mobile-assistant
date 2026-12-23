package com.jinweilan.trade.modules.position;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.Leg;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Positions {
    private final JdbcTemplate db;
    private final Accounts accounts;
    private final FundQueryService funds;
    public Positions(JdbcTemplate db, Accounts accounts, FundQueryService funds) {
        this.db=db;
        this.accounts=accounts;
        this.funds=funds;
    }

    public List<Position> list(int account) {
        List<Holding> rows = db.query("""
            SELECT fund_code,amount FROM holding
            WHERE account_id=? AND amount>0 ORDER BY fund_code
            """, (rs, i) -> new Holding(rs.getString("fund_code"), rs.getBigDecimal("amount")), account);
        Map<String, FundVO> fundsByCode = new HashMap<>();
        for (FundVO fund : funds.listByCodes(rows.stream().map(Holding::fundCode).toList())) {
            fundsByCode.put(fund.code(), fund);
        }
        List<Position> positions = new ArrayList<>();
        for (Holding row : rows) {
            FundVO fund = fundsByCode.get(row.fundCode());
            require(fund != null, "基金数据缺失: " + row.fundCode());
            positions.add(new Position(row.fundCode(), fund.name(), fund.category(), row.amount()));
        }
        return positions;
    }

    private record Holding(String fundCode, BigDecimal amount) {}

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
