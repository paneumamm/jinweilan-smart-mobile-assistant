package com.jinweilan.trade.modules.order.vo;

import com.jinweilan.trade.modules.order.enums.PlanScope;
import java.util.List;

/** 计划批次制单结果：duplicate=true 表示按相同计划请求编号重放，订单为原单。 */
public record PlanOrderBatchResult(
        String planId,
        PlanScope scope,
        int subjectId,
        String createdBy,
        boolean duplicate,
        List<TradeOrderCreatedResult> orders) {

    public List<Long> orderIds() {
        return orders.stream().map(TradeOrderCreatedResult::orderId).toList();
    }
}
