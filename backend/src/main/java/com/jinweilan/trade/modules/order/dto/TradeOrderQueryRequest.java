package com.jinweilan.trade.modules.order.dto;

import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;

/** 交易单列表查询条件；orderNo 为包含匹配，其余为等值或闭区间条件。 */
public class TradeOrderQueryRequest {
    @Size(max = 32)
    private String orderNo;
    private OrderSourceType sourceType;
    @Size(max = 64)
    private String sourceId;
    @Positive
    private Integer accountId;
    @Positive
    private Integer portfolioId;
    private OrderStatus status;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant createdFrom;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant createdTo;
    @Min(1)
    private Integer page;
    @Min(1) @Max(100)
    private Integer size;

    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public OrderSourceType getSourceType() { return sourceType; }
    public void setSourceType(OrderSourceType sourceType) { this.sourceType = sourceType; }
    public String getSourceId() { return sourceId; }
    public void setSourceId(String sourceId) { this.sourceId = sourceId; }
    public Integer getAccountId() { return accountId; }
    public void setAccountId(Integer accountId) { this.accountId = accountId; }
    public Integer getPortfolioId() { return portfolioId; }
    public void setPortfolioId(Integer portfolioId) { this.portfolioId = portfolioId; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public Instant getCreatedFrom() { return createdFrom; }
    public void setCreatedFrom(Instant createdFrom) { this.createdFrom = createdFrom; }
    public Instant getCreatedTo() { return createdTo; }
    public void setCreatedTo(Instant createdTo) { this.createdTo = createdTo; }
    public Integer getPage() { return page; }
    public void setPage(Integer page) { this.page = page; }
    public Integer getSize() { return size; }
    public void setSize(Integer size) { this.size = size; }
}
