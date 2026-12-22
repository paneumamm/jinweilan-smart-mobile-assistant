package com.jinweilan.trade.modules.order.dto;

import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 公共服务与 HTTP 共用的创建请求。
 * createdBy 由受信任的调用方/服务端 Principal 写入，HTTP 入口会覆盖客户端提交的值。
 */
public record CreateTradeOrderRequest(
        @NotNull OrderSourceType sourceType,
        @NotBlank @Size(max = 64) String sourceId,
        @NotNull @Positive Integer accountId,
        @Positive Integer portfolioId,
        @Size(max = 200) String remark,
        @NotBlank @Size(max = 64) String idempotencyKey,
        @NotEmpty @Size(max = 200) List<@NotNull @Valid CreateTradeOrderItemRequest> items,
        String createdBy) {

    public CreateTradeOrderRequest withCreatedBy(String actor) {
        return new CreateTradeOrderRequest(sourceType, sourceId, accountId, portfolioId, remark, idempotencyKey, items, actor);
    }
}
