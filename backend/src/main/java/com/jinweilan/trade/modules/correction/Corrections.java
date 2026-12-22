package com.jinweilan.trade.modules.correction;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Corrections {
    private final JdbcTemplate db;
    private final Orders orders;
    private final Accounts accounts;
    private final CorrectionRepository records;
    public Corrections(JdbcTemplate db,Orders orders,Accounts accounts,CorrectionRepository records) {
        this.db=db;
        this.orders=orders;
        this.accounts=accounts;
        this.records=records;
    }

    @Transactional
    public long resend(long settlement, String target, String actor) {
        var rows=db.queryForList("""
            SELECT o.account_id,i.id FROM settlement s JOIN trade_item i ON s.item_id=i.id
            JOIN trade_order o ON i.order_id=o.id JOIN fund f ON f.code=i.target_code
            JOIN fund alt ON alt.category=f.category AND alt.code<>f.code
            WHERE s.id=? AND s.outcome='FAIL' AND alt.code=?
            AND NOT EXISTS (SELECT 1 FROM correction_record c WHERE c.settlement_id=s.id)
            AND (i.source_code IS NULL OR i.source_code<>alt.code)
            FOR UPDATE
            """,settlement,target);
        require(!rows.isEmpty(),"请检查是否已重发，替代标的须为同类且不同于原目标与来源");
        int account=((Number)rows.getFirst().get("account_id")).intValue();
        accounts.lock("ACCOUNT",account);
        long item=((Number)rows.getFirst().get("id")).longValue();
        require(db.queryForObject("""
            SELECT COUNT(*) FROM trade_order o JOIN trade_item i ON i.order_id=o.id
            WHERE i.id=? AND NOT EXISTS (SELECT 1 FROM trade_order n
                WHERE n.account_id=o.account_id AND n.id>o.id AND n.status IN ('SUCCESS','PARTIAL')
                AND n.kind<>'CORRECTION')
            """,Integer.class,item)==1,"已有更新的调仓交割，请重新评估");
        Leg leg=db.queryForObject("SELECT source_code,amount FROM trade_item WHERE id=?",
                (rs,i)->new Leg(rs.getString(1),target,rs.getBigDecimal(2)),item);
        long order=orders.create(account,null,"CORRECTION",List.of(leg),actor);
        records.insert(settlement,order,actor);
        return order;
    }
}

