package com.jinweilan.trade.modules.order.dto;

import com.jinweilan.trade.modules.order.enums.PlanScope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * 受限的原子计划制单请求，由可信计划流程（A 的 Plans、B 的组合匹配/手动确认、C 的单户计划）调用。
 * orders 是计划模块已确定的实际制单账户及明细；重放时允许为空/与当前持仓不同，服务以原计划范围返回原单。
 */
public record CreatePlanOrdersRequest(
        @NotNull PlanScope scope,
        @NotNull @Positive Integer subjectId,
        @NotBlank @Size(max = 64) String createdBy,
        @NotNull UUID requestId,
        @NotNull @Size(max = 500) List<@NotNull @Valid PlanAccountOrderRequest> orders) {
}
