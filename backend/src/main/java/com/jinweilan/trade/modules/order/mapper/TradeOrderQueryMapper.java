package com.jinweilan.trade.modules.order.mapper;

import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderItemVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderLogVO;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 列表/详情联表查询，SQL 位于 resources/mapper/order/TradeOrderQueryMapper.xml。 */
@Mapper
public interface TradeOrderQueryMapper {
    List<TradeOrderListVO> selectPage(@Param("q") TradeOrderQueryRequest query,
                                      @Param("offset") long offset, @Param("limit") int limit);

    long count(@Param("q") TradeOrderQueryRequest query);

    TradeOrderDetailVO selectDetailById(@Param("id") long id);

    TradeOrderDetailVO selectDetailByNo(@Param("orderNo") String orderNo);

    List<TradeOrderItemVO> selectItems(@Param("orderId") long orderId);

    String selectOrderNoById(@Param("id") long id);

    List<TradeOrderLogVO> selectLogs(@Param("orderId") long orderId,
                                     @Param("offset") long offset, @Param("limit") int limit);

    long countLogs(@Param("orderId") long orderId);
}
