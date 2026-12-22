package com.jinweilan.trade.modules.order.dto;

import com.jinweilan.trade.modules.order.enums.OrderKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 计划模块已经完成匹配/选户后提交给订单模块的单户草案。
 * kind 仅允许 OPEN（计划发起的现金建仓）或 REBALANCE；具体基金/金额仍由订单模块统一校验和落库。
 */
public record PlanAccountOrderRequest(
        @NotNull @Positive Integer accountId,
        @NotNull OrderKind kind,
        @NotEmpty @Size(max = 200) List<@NotNull @Valid CreateTradeOrderItemRequest> items) {
}
