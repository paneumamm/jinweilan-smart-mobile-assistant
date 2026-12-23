package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.vo.PlanOrderBatchResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;

/**
 * 交易单创建公共服务（A 提供，B/C/D 使用）。
 * 仅校验并持久化待处理申请，不执行交易、不生成交割、不修改持仓。
 */
public interface TradeOrderCommandService {
    TradeOrderCreatedResult createOrder(CreateTradeOrderRequest request);

    /**
     * 受限的原子计划制单：B/C 的计划流程完成匹配/选户后调用，A 统一落计划、范围、整批订单及日志。
     * 普通 HTTP /api/orders 不能调用此方法登记范围；重放同一 requestId 返回原单。
     */
    PlanOrderBatchResult createPlanOrders(CreatePlanOrdersRequest request);
}
