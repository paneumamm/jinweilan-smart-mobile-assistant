package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;

/**
 * 交易单只读查询服务（A 提供），支持按 ID、业务编号、来源、账户、状态、时间查询。
 * 列表按 createdAt 降序、id 降序稳定排序；详情明细按 id 升序。
 */
public interface TradeOrderQueryService {
    TradeOrderDetailVO getOrderById(Long orderId);

    TradeOrderDetailVO getOrderByNo(String orderNo);

    PageResult<TradeOrderListVO> queryOrders(TradeOrderQueryRequest request);
}
