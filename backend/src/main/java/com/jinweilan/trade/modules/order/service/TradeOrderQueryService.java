package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderLogVO;

/**
 * 交易单只读查询服务（A 提供），支持按 ID、业务编号、来源、账户、状态、时间查询。
 * 列表按 createdAt 降序、id 降序稳定排序；详情明细按 id 升序。
 */
public interface TradeOrderQueryService {
    TradeOrderDetailVO getOrderById(Long orderId);

    TradeOrderDetailVO getOrderByNo(String orderNo);

    PageResult<TradeOrderListVO> queryOrders(TradeOrderQueryRequest request);

    /** 按订单 ID 分页查询 operation_log：时间升序、日志 ID 升序稳定排序；不存在 404，空历史返回空页。 */
    PageResult<TradeOrderLogVO> queryOrderLogs(Long orderId, Integer page, Integer size);
}
