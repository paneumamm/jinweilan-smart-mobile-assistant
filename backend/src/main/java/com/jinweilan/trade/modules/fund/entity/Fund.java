package com.jinweilan.trade.modules.fund.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.jinweilan.trade.modules.fund.enums.FundRiskLevel;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 基金基础数据。沿用 Phase 1 的基金代码自然主键 code，不另建重复的基金表。
 * netValue 为模拟单位净值，比例/净值精度由数据库 DECIMAL 与 BigDecimal 共同约束。
 */
@TableName("fund")
public class Fund {
    @TableId(value = "code", type = IdType.INPUT)
    private String code;
    private String name;
    private String category;
    private FundRiskLevel riskLevel;
    private BigDecimal netValue;
    private LocalDate netValueDate;
    private FundTradeStatus subscriptionStatus;
    private FundTradeStatus redemptionStatus;
    private FundStatus status;
    private Instant createdAt;
    private Instant updatedAt;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public FundRiskLevel getRiskLevel() { return riskLevel; }
    public void setRiskLevel(FundRiskLevel riskLevel) { this.riskLevel = riskLevel; }
    public BigDecimal getNetValue() { return netValue; }
    public void setNetValue(BigDecimal netValue) { this.netValue = netValue; }
    public LocalDate getNetValueDate() { return netValueDate; }
    public void setNetValueDate(LocalDate netValueDate) { this.netValueDate = netValueDate; }
    public FundTradeStatus getSubscriptionStatus() { return subscriptionStatus; }
    public void setSubscriptionStatus(FundTradeStatus subscriptionStatus) { this.subscriptionStatus = subscriptionStatus; }
    public FundTradeStatus getRedemptionStatus() { return redemptionStatus; }
    public void setRedemptionStatus(FundTradeStatus redemptionStatus) { this.redemptionStatus = redemptionStatus; }
    public FundStatus getStatus() { return status; }
    public void setStatus(FundStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
