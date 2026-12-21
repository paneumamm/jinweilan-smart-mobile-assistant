package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;

/**
 * 交易单创建公共服务（A 提供，B/C/D 使用）。
 * 仅校验并持久化待处理申请，不执行交易、不生成交割、不修改持仓。
 */
public interface TradeOrderCommandService {
    TradeOrderCreatedResult createOrder(CreateTradeOrderRequest request);
}
