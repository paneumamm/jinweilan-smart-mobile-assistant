package com.jinweilan.trade.modules.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TradeOrderItemMapper extends BaseMapper<TradeOrderItem> {
    @Select("""
        SELECT id, order_id, source_code, target_code, amount AS trade_amount, trade_direction,
               trade_quantity, reference_net_value, reference_net_value_date, item_status, created_at, updated_at
        FROM trade_item WHERE order_id = #{orderId} ORDER BY id
        """)
    List<TradeOrderItem> findByOrderId(@Param("orderId") long orderId);
}
