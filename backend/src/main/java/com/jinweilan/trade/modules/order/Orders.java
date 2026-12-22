package com.jinweilan.trade.modules.order;

import com.jinweilan.trade.modules.audit.Audit;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.mapper.TradeOrderMapper;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

/**
 * Phase 1 既有制单入口的适配层，签名保持不变，内部复用 Phase 2 的实体、Mapper 与写入组件。
 * 新代码请优先调用 TradeOrderCommandService；本类继续服务 Plans/Corrections/Decisions 既有链路。
 */
@Service
public class Orders {
    private final JdbcTemplate db;
    private final Audit audit;
    private final TradeOrderMapper orderMapper;
    private final TradeOrderWriter writer;
    private final FundTradeValidator fundTradeValidator;

    public Orders(JdbcTemplate db, Audit audit, TradeOrderMapper orderMapper,
                  TradeOrderWriter writer, FundTradeValidator fundTradeValidator) {
        this.db = db;
        this.audit = audit;
        this.orderMapper = orderMapper;
        this.writer = writer;
        this.fundTradeValidator = fundTradeValidator;
    }

    /** Phase 1 计划制单入口。同一计划 UUID 作为幂等标识，按账户维度唯一。 */
    @Transactional
    public long create(int account, String plan, String kind, List<Leg> trades, String actor) {
        return createInternal(account, plan, kind, trades, actor, null, null).getId();
    }

    /** 差错重发入口：来源为失败交割单，幂等标识为 CORRECTION:交割单ID。 */
    @Transactional
    public long createCorrection(int account, long settlementId, Leg leg, String actor) {
        return createInternal(account, null, "CORRECTION", List.of(leg), actor,
                String.valueOf(settlementId), "CORRECTION:" + settlementId).getId();
    }

    private TradeOrder createInternal(int account, String plan, String kind, List<Leg> trades,
                                      String actor, String explicitSourceId, String explicitKey) {
        require(trades != null && !trades.isEmpty(), "交易明细不能为空");
        require(orderMapper.countPendingByAccount(account) == 0, "账户 " + account + " 有待处理交易单");
        OrderKind legacyKind = OrderKind.valueOf(kind);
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
        String sourceId = explicitSourceId != null ? explicitSourceId
                : plan != null ? plan : "LEGACY-" + UUID.randomUUID();
        String idempotencyKey = explicitKey != null ? explicitKey
                : plan != null ? plan : "LEGACY-" + UUID.randomUUID();

        // 所有制单入口共用同一基金限制：任一明细目标不可申购或转换来源不可赎回，整笔回滚。
        for (Leg leg : trades) {
            require(leg != null && leg.amount() != null && leg.amount().signum() > 0, "交易金额必须大于 0");
        }
        Map<String, FundVO> funds = fundTradeValidator.requireTradable(trades);

        BigDecimal total = BigDecimal.ZERO;
        List<TradeOrderItem> items = new ArrayList<>();
        for (Leg leg : trades) {
            BigDecimal amount = leg.amount().setScale(2, RoundingMode.UNNECESSARY);
            FundVO target = funds.get(leg.target().trim());
            BigDecimal quantity = amount.divide(target.netValue(), 4, RoundingMode.HALF_UP);
            require(quantity.signum() > 0, "按参考净值折算的份额低于最小精度: " + target.code());
            TradeOrderItem item = new TradeOrderItem();
            item.setSourceCode(leg.source());
            item.setTargetCode(leg.target());
            item.setTradeDirection(leg.source() == null ? TradeDirection.SUBSCRIBE : TradeDirection.CONVERT);
            item.setTradeAmount(amount);
            item.setReferenceNetValue(target.netValue());
            item.setReferenceNetValueDate(target.netValueDate());
            item.setTradeQuantity(quantity);
            item.setItemStatus(OrderItemStatus.PENDING);
            items.add(item);
            total = total.add(amount);
        }

        TradeOrder order = new TradeOrder();
        order.setOrderNo(TradeOrderWriter.nextOrderNo());
        order.setAccountId(account);
        order.setPortfolioId(portfolioId);
        order.setPlanId(plan);
        order.setSourceType(sourceType);
        order.setSourceId(sourceId);
        order.setKind(legacyKind);
        order.setStatus(OrderStatus.PENDING);
        order.setTotalAmount(total.setScale(2, RoundingMode.UNNECESSARY));
        order.setCreatedBy(actor);
        order.setIdempotencyKey(idempotencyKey);
        TradeOrder saved = writer.persist(order, items);
        if (plan != null) {
            // 计划创建时确定的账户范围快照，与主表/明细同一事务写入；公共入口不得据此之外追加。
            orderMapper.registerPlanAccount(plan, account);
        }
        return saved;
    }

    public int lock(long order) {
        var ids = db.queryForList("SELECT account_id FROM trade_order WHERE id=? AND status='PENDING' FOR UPDATE",
                Integer.class, order);
        require(!ids.isEmpty(), "交易单不存在或已处理");
        return ids.getFirst();
    }

    public record OrderState(int accountId, String status) {}

    /** 锁定任意状态的交易单，供回执幂等接收核对当前结果。 */
    public OrderState lockForResult(long order) {
        var states = db.query("SELECT account_id,status FROM trade_order WHERE id=? FOR UPDATE",
                (rs, row) -> new OrderState(rs.getInt("account_id"), rs.getString("status")), order);
        require(!states.isEmpty(), "交易单不存在");
        return states.getFirst();
    }

    public void recordItemResult(long orderId, long itemId, String outcome) {
        require(db.update("UPDATE trade_item SET item_status=? WHERE id=? AND order_id=? AND item_status='PENDING'",
                outcome, itemId, orderId) == 1, "交易明细状态冲突");
    }

    public void finish(long order, String actor, String status, String reason) {
        require(db.update("UPDATE trade_order SET status=?,rejection=? WHERE id=? AND status='PENDING'",
                status, reason, order) == 1, "交易单状态冲突");
        if (OrderStatus.REJECTED.name().equals(status)) {
            db.update("UPDATE trade_item SET item_status='REJECTED' WHERE order_id=? AND item_status='PENDING'", order);
        }
        audit.log(order, actor, status);
    }
}
