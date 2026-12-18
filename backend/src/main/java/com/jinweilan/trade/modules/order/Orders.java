package com.jinweilan.trade.modules.order;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.jinweilan.trade.modules.audit.Audit;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class Orders {
    private final JdbcTemplate db;
    private final Audit audit;
    public Orders(JdbcTemplate db, Audit audit) { this.db=db; this.audit=audit; }

    public long create(int account, String plan, String kind, List<Leg> trades, String actor) {
        require(db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=? AND status='PENDING'",
                Integer.class,account)==0, "账户 "+account+" 有待处理交易单");
        db.update("INSERT INTO trade_order(account_id,plan_id,kind) VALUES (?,?,?)",account,plan,kind);
        long order = db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        for (Leg leg:trades) {
            db.update("INSERT INTO trade_item(order_id,source_code,target_code,amount) VALUES (?,?,?,?)",
                    order,leg.source(),leg.target(),leg.amount());
        }
        audit.log(order,actor,"CREATE");
        return order;
    }

    public int lock(long order) {
        var ids=db.queryForList("SELECT account_id FROM trade_order WHERE id=? AND status='PENDING' FOR UPDATE",
                Integer.class,order);
        require(!ids.isEmpty(),"交易单不存在或已处理");
        return ids.getFirst();
    }

    public void finish(long order, String actor, String status, String reason) {
        require(db.update("UPDATE trade_order SET status=?,rejection=? WHERE id=? AND status='PENDING'",
                status,reason,order)==1,"交易单状态冲突");
        audit.log(order,actor,status);
    }
}
