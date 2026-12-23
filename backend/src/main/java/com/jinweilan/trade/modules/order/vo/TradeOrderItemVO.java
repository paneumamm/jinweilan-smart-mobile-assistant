package com.jinweilan.trade.modules.order.vo;

import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import java.math.BigDecimal;
import java.time.LocalDate;

public class TradeOrderItemVO {
    private Long id;
    private Long orderId;
    private String sourceFundCode;
    private String sourceFundName;
    private String fundCode;
    private String fundName;
    private String fundCategory;
    private TradeDirection tradeDirection;
    private BigDecimal tradeAmount;
    private BigDecimal tradeQuantity;
    private BigDecimal referenceNetValue;
    private LocalDate referenceNetValueDate;
    private OrderItemStatus status;
    /** 可靠交割记录中的失败原因；仅失败明细可能有值，无交割/历史缺失为 null，不推断。 */
    private String failureReason;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getSourceFundCode() { return sourceFundCode; }
    public void setSourceFundCode(String sourceFundCode) { this.sourceFundCode = sourceFundCode; }
    public String getSourceFundName() { return sourceFundName; }
    public void setSourceFundName(String sourceFundName) { this.sourceFundName = sourceFundName; }
    public String getFundCode() { return fundCode; }
    public void setFundCode(String fundCode) { this.fundCode = fundCode; }
    public String getFundName() { return fundName; }
    public void setFundName(String fundName) { this.fundName = fundName; }
    public String getFundCategory() { return fundCategory; }
    public void setFundCategory(String fundCategory) { this.fundCategory = fundCategory; }
    public TradeDirection getTradeDirection() { return tradeDirection; }
    public void setTradeDirection(TradeDirection tradeDirection) { this.tradeDirection = tradeDirection; }
    public BigDecimal getTradeAmount() { return tradeAmount; }
    public void setTradeAmount(BigDecimal tradeAmount) { this.tradeAmount = tradeAmount; }
    public BigDecimal getTradeQuantity() { return tradeQuantity; }
    public void setTradeQuantity(BigDecimal tradeQuantity) { this.tradeQuantity = tradeQuantity; }
    public BigDecimal getReferenceNetValue() { return referenceNetValue; }
    public void setReferenceNetValue(BigDecimal referenceNetValue) { this.referenceNetValue = referenceNetValue; }
    public LocalDate getReferenceNetValueDate() { return referenceNetValueDate; }
    public void setReferenceNetValueDate(LocalDate referenceNetValueDate) { this.referenceNetValueDate = referenceNetValueDate; }
    public OrderItemStatus getStatus() { return status; }
    public void setStatus(OrderItemStatus status) { this.status = status; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
}
