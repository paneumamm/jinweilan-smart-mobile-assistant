package com.jinweilan.trade.modules.order;

import com.jinweilan.trade.modules.audit.Audit;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.mapper.TradeOrderMapper;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.NormalizedItem;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.OrderAttributes;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.PreparedOrder;
import com.jinweilan.trade.modules.order.service.OrderStatePolicy;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

/**
 * 旧调用方（B 手动作业等尚未迁移的代码、D 差错入口）的兼容适配层，签名和订单 ID 返回值保持不变。
 * 金额/基金/快照/幂等指纹/写单/日志全部委托 TradeOrderAssembler + TradeOrderWriter；不再是独立规则实现。
 * 新计划流程应调用 TradeOrderCommandService.createPlanOrders / createOrder。
 */
@Service
public class Orders {
    private final JdbcTemplate db;
    private final Audit audit;
    private final TradeOrderMapper orderMapper;
    private final TradeOrderWriter writer;
    private final TradeOrderAssembler assembler;

    public Orders(JdbcTemplate db, Audit audit, TradeOrderMapper orderMapper,
                  TradeOrderWriter writer, TradeOrderAssembler assembler) {
        this.db = db;
        this.audit = audit;
        this.orderMapper = orderMapper;
        this.writer = writer;
        this.assembler = assembler;
    }

    /** 旧计划/手动/单户入口：同一计划 UUID 作为幂等标识，按账户维度唯一，成功后仍登记计划实际范围。 */
    @Transactional
    public long create(int account, String plan, String kind, List<Leg> trades, String actor) {
        require(kind != null, "交易类型不能为空");
        OrderKind legacyKind;
        try {
            legacyKind = OrderKind.valueOf(kind);
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "交易类型无效");
        }
        return createInternal(account, plan, legacyKind, trades, actor, null, null).getId();
    }

    /** D 差错重发专用入口：来源为失败交割单，幂等标识为 CORRECTION:交割单ID。 */
    @Transactional
    public long createCorrection(int account, long settlementId, Leg leg, String actor) {
        return createInternal(account, null, OrderKind.CORRECTION, List.of(leg), actor,
                String.valueOf(settlementId), "CORRECTION:" + settlementId).getId();
    }

    private TradeOrder createInternal(int account, String plan, OrderKind legacyKind, List<Leg> trades,
                                      String actor, String explicitSourceId, String explicitKey) {
        // 先锁账户行再做任何普通读，兼容外层可重复读事务；与公共命令/计划批次锁顺序一致。
        Integer locked = orderMapper.lockAccount(account);
        require(locked != null, "财富账户不存在: " + account);
        Integer portfolioId = orderMapper.findAccountPortfolio(account);
        require(portfolioId != null, "财富账户不存在: " + account);

        OrderSourceType sourceType;
        if (legacyKind == OrderKind.CORRECTION) {
            sourceType = OrderSourceType.CORRECTION;
        } else if (legacyKind == OrderKind.OPEN) {
            sourceType = OrderSourceType.OPEN;
        } else {
            String scope = plan == null ? null : orderMapper.findPlanScope(plan);
            require(scope != null, "来源调仓计划不存在");
            sourceType = "PORTFOLIO".equals(scope)
                    ? OrderSourceType.PORTFOLIO_REBALANCE : OrderSourceType.ACCOUNT_REBALANCE;
        }
        if (plan != null) {
            require(actor != null && actor.equals(orderMapper.findPlanAdvisor(plan)), "来源调仓计划不属于当前操作人");
            require(orderMapper.countPlanOrders(plan, account) == 0, "来源计划已为该账户制单，不能重复追加");
        }
        require(orderMapper.lockPendingOrderIds(account).isEmpty(), "账户 " + account + " 有待处理交易单");

        String sourceId = explicitSourceId != null ? explicitSourceId
                : plan != null ? plan : "LEGACY-" + UUID.randomUUID();
        String idempotencyKey = explicitKey != null ? explicitKey
                : plan != null ? plan : "LEGACY-" + UUID.randomUUID();

        List<NormalizedItem> items = assembler.normalizeLegs(trades);
        String hash = assembler.fingerprint(sourceType, sourceId, account, portfolioId, actor, null, items);
        PreparedOrder prepared = assembler.prepare(new OrderAttributes(account, portfolioId, plan, sourceType,
                sourceId, legacyKind, actor, null, idempotencyKey, hash), items);
        TradeOrder saved = writer.persist(prepared.order(), prepared.items());
        if (plan != null) {
            orderMapper.registerPlanAccount(plan, account);
        }
        return saved;
    }

    /**
     * 仅用于在执行路径取得待处理单的归属账户定位信息，不加锁、不改变事务快照以外的状态。
     * 调用方必须先按该账户取得财富账户行锁，再用 {@link #lock(long)} 的锁定读复核 PENDING 与归属；订单不存在返回 null。
     */
    public Integer findAccountId(long order) {
        var ids = db.queryForList("SELECT account_id FROM trade_order WHERE id=?", Integer.class, order);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    public record OrderState(int accountId, String status) {}

    /** 锁定任意状态的交易单，供回执幂等接收核对/终态保护；不存在按既有冲突语义返回。 */
    public OrderState lockForResult(long order) {
        var states = db.query("SELECT account_id,status FROM trade_order WHERE id=? FOR UPDATE",
                (rs, row) -> new OrderState(rs.getInt("account_id"), rs.getString("status")), order);
        require(!states.isEmpty(), "交易单不存在或已处理");
        return states.getFirst();
    }
    /**
     * D 回执归属服务（SettlementReceipts）逐笔确认结果时的共享衔接：只允许把本单 PENDING 明细更新为终态，
     * 不修改主单/资产/交割；主单由 finish 更新。A 的 Decisions 直接写入时使用相同状态值，不重复调用此方法。
     */
    public void recordItemResult(long orderId, long itemId, String outcome) {
        require(db.update("UPDATE trade_item SET item_status=? WHERE id=? AND order_id=? AND item_status='PENDING'",
                outcome, itemId, orderId) == 1, "交易明细状态冲突");
    }

    /** 锁定待处理单；终态/不存在都在网关前以 409 拒绝。调用方须先按统一锁顺序持有账户行锁。 */
    public int lock(long order) {
        OrderState state = lockForResult(order);
        require(OrderStatus.PENDING.name().equals(state.status()), "交易单已处理: " + state.status());
        return state.accountId();
    }

    public void finish(long order, String actor, String status, String reason) {
        OrderStatus target;
        try {
            target = OrderStatus.valueOf(status);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "交易单目标状态无效");
        }
        OrderState state = lockForResult(order);
        OrderStatePolicy.requireTransition(OrderStatus.valueOf(state.status()), target);
        require(db.update("UPDATE trade_order SET status=?,rejection=? WHERE id=? AND status='PENDING'",
                target.name(), reason, order) == 1, "交易单状态冲突");
        if (target == OrderStatus.REJECTED) {
            db.update("UPDATE trade_item SET item_status='REJECTED' WHERE order_id=? AND item_status='PENDING'", order);
        }
        audit.log(order, actor, target.name());
    }
}
