package com.jinweilan.trade.modules.order.vo;

import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * 创建结果。duplicate=true 表示本次使用相同幂等标识和相同请求内容重放，
 * 返回的是已经存在的原交易单，未新增记录。
 */
public record TradeOrderCreatedResult(
        Long orderId,
        String orderNo,
        OrderStatus status,
        BigDecimal totalAmount,
        Instant createdAt,
        boolean duplicate) {

    public static TradeOrderCreatedResult from(TradeOrder order, boolean duplicate) {
        return new TradeOrderCreatedResult(order.getId(), order.getOrderNo(), order.getStatus(),
                order.getTotalAmount(), order.getCreatedAt(), duplicate);
    }
}
