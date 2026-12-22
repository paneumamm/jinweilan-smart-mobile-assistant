package com.jinweilan.trade.modules.order.vo;

import java.util.ArrayList;
import java.util.List;

public class TradeOrderDetailVO extends TradeOrderListVO {
    private List<TradeOrderItemVO> items = new ArrayList<>();

    public List<TradeOrderItemVO> getItems() { return items; }
    public void setItems(List<TradeOrderItemVO> items) { this.items = items == null ? new ArrayList<>() : items; }
}
