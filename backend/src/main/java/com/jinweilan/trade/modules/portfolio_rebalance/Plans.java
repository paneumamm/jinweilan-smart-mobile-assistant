package com.jinweilan.trade.modules.portfolio_rebalance;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.RebalanceSnapshots;
import java.util.TreeMap;
import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.dto.PlanAccountOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.PlanScope;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.portfolio.Portfolios;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * B/C 共用的调仓计划入口。本类只负责原有的账户锁定、标准组合匹配与 Allocation 选户/明细计算；
 * 计划/范围/订单主表/明细/日志统一委托订单模块 TradeOrderCommandService.createPlanOrders 原子落库。
 */
@Service
public class Plans {
    private final Accounts accounts;
    private final Portfolios portfolios;
    private final TradeOrderCommandService commands;
    private final RebalanceSnapshots snapshots;

    public Plans(Accounts accounts, Portfolios portfolios, TradeOrderCommandService commands,
                 RebalanceSnapshots snapshots) {
        this.snapshots = snapshots;
        this.accounts = accounts;
        this.portfolios = portfolios;
        this.commands = commands;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Long> create(String scope, int subject, UUID key, String actor) {
        PlanScope planScope;
        try {
            planScope = PlanScope.valueOf(scope);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "计划范围无效");
        }
        // 先按账户 ID 升序取得范围账户行锁，再进行快照/差额计算；重放时仍锁原范围、由订单服务返回原单。
        var ids = accounts.lock(planScope.name(), subject);
        List<PlanAccountOrderRequest> proposals = new ArrayList<>();
        var allocations = new TreeMap<Integer, Allocation>();
        for (int account : ids) {
            var snapshot = portfolios.snapshot(account);
            if (planScope == PlanScope.PORTFOLIO && !snapshot.matches()) continue;
            var legs = snapshot.trades();
            if (legs.isEmpty()) continue;
            OrderKind kind = snapshot.holdings().isEmpty() ? OrderKind.OPEN : OrderKind.REBALANCE;
            List<CreateTradeOrderItemRequest> items = legs.stream()
                    .map(leg -> new CreateTradeOrderItemRequest(leg.target(), leg.source(),
                            leg.source() == null ? TradeDirection.SUBSCRIBE : TradeDirection.CONVERT, leg.amount()))
                    .toList();
            proposals.add(new PlanAccountOrderRequest(account, kind, items));
            allocations.put(account, snapshot);
        }
        var result = commands.createPlanOrders(new CreatePlanOrdersRequest(planScope, subject, actor, key, proposals));
        if (!result.duplicate()) {
            // 订单服务按账户编号升序制单，返回结果与该顺序一致。
            var orders = result.orders().iterator();
            for (var allocation : allocations.values()) {
                snapshots.save(orders.next().orderId(), allocation);
            }
        }
        return result.orderIds();
    }
}
