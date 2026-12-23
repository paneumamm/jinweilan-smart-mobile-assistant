package com.jinweilan.trade.modules.order.vo;

import java.time.Instant;

/**
 * 按订单查询的操作历史条目。直接来自 operation_log，不推断缺失的操作者、时间或中间状态；
 * 空字段保持 null，由调用方/页面显示为未知。occurredAt 对应 operation_log.created_at。
 */
public class TradeOrderLogVO {
    private Long id;
    private Long orderId;
    private String orderNo;
    private String actor;
    private String action;
    private Instant occurredAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public Instant getOccurredAt() { return occurredAt; }
    public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
}
