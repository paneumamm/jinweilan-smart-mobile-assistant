package com.jinweilan.trade.modules.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 交易单明细，对应既有 trade_item 表。
 * target_code 即目标/调入基金，source_code 为空表示现金申购。
 */
@TableName("trade_item")
public class TradeOrderItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private String sourceCode;
    private String targetCode;
    @TableField("amount")
    private BigDecimal tradeAmount;
    private TradeDirection tradeDirection;
    private BigDecimal tradeQuantity;
    private BigDecimal referenceNetValue;
    private LocalDate referenceNetValueDate;
    private OrderItemStatus itemStatus;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getSourceCode() { return sourceCode; }
    public void setSourceCode(String sourceCode) { this.sourceCode = sourceCode; }
    public String getTargetCode() { return targetCode; }
    public void setTargetCode(String targetCode) { this.targetCode = targetCode; }
    public BigDecimal getTradeAmount() { return tradeAmount; }
    public void setTradeAmount(BigDecimal tradeAmount) { this.tradeAmount = tradeAmount; }
    public TradeDirection getTradeDirection() { return tradeDirection; }
    public void setTradeDirection(TradeDirection tradeDirection) { this.tradeDirection = tradeDirection; }
    public BigDecimal getTradeQuantity() { return tradeQuantity; }
    public void setTradeQuantity(BigDecimal tradeQuantity) { this.tradeQuantity = tradeQuantity; }
    public BigDecimal getReferenceNetValue() { return referenceNetValue; }
    public void setReferenceNetValue(BigDecimal referenceNetValue) { this.referenceNetValue = referenceNetValue; }
    public LocalDate getReferenceNetValueDate() { return referenceNetValueDate; }
    public void setReferenceNetValueDate(LocalDate referenceNetValueDate) { this.referenceNetValueDate = referenceNetValueDate; }
    public OrderItemStatus getItemStatus() { return itemStatus; }
    public void setItemStatus(OrderItemStatus itemStatus) { this.itemStatus = itemStatus; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
