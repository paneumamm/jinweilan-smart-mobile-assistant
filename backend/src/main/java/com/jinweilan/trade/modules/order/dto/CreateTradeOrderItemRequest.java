package com.jinweilan.trade.modules.order.dto;

import com.jinweilan.trade.modules.order.enums.TradeDirection;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * 创建交易单明细请求。
 * fundCode 是目标/调入基金；SUBSCRIBE 的 sourceFundCode 必须为空，
 * CONVERT 必须提供与目标不同的 sourceFundCode。tradeAmount 以元为单位，最多两位小数。
 */
public record CreateTradeOrderItemRequest(
        @NotBlank @Size(max = 16) String fundCode,
        @Size(max = 16) String sourceFundCode,
        @NotNull TradeDirection tradeDirection,
        @NotNull @DecimalMin("0.01") @Digits(integer = 18, fraction = 2) BigDecimal tradeAmount) {
}
