package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 交易单状态转换与明细汇总的唯一规则。无状态机框架；只允许 PENDING 因一次有效决策进入终态，
 * 任一终态不可再转换。SUCCESS/FAIL/PARTIAL 必须由数据库原始明细集合的逐笔结果汇总，
 * 不能按收到的回报条数直接推定。REJECTED 仅由交易员整单驳回产生且无交割。
 */
public final class OrderStatePolicy {
    private OrderStatePolicy() {
    }

    public static boolean isTerminal(OrderStatus status) {
        return status != null && status != OrderStatus.PENDING;
    }

    public static OrderStatus requireTransition(OrderStatus from, OrderStatus to) {
        if (from == null || to == null) {
            throw bad("交易单状态无效");
        }
        if (from != OrderStatus.PENDING) {
            throw conflict("交易单已处理: " + from);
        }
        if (to == OrderStatus.PENDING) {
            throw conflict("不允许转换到待处理状态");
        }
        return to;
    }

    /** 在调用模拟网关前校验场景与数据库明细数量；单明细禁止 PARTIAL。 */
    public static void requireScenarioForItems(TradingGateway.Scenario scenario, int itemCount) {
        if (scenario == null) {
            throw bad("请选择模拟场景");
        }
        if (itemCount <= 0) {
            throw conflict("交易单无交易明细");
        }
        if (scenario == TradingGateway.Scenario.PARTIAL && itemCount < 2) {
            throw conflict("部分成功需要多笔明细");
        }
    }

    /** 按数据库全部明细的数量与成功笔数汇总：0成功FAIL；全成功SUCCESS；其余至少一成一败PARTIAL。 */
    public static OrderStatus summarize(int totalItems, int successCount) {
        if (totalItems <= 0) {
            throw conflict("交易单无交易明细");
        }
        if (successCount < 0 || successCount > totalItems) {
            throw conflict("交割结果与交易单明细数量不一致");
        }
        if (successCount == 0) {
            return OrderStatus.FAIL;
        }
        return successCount == totalItems ? OrderStatus.SUCCESS : OrderStatus.PARTIAL;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
