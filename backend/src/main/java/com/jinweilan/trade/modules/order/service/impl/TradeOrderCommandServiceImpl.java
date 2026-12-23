package com.jinweilan.trade.modules.order.service.impl;

import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.dto.PlanAccountOrderRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.PlanScope;
import com.jinweilan.trade.modules.order.mapper.TradeOrderItemMapper;
import com.jinweilan.trade.modules.order.mapper.TradeOrderMapper;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.NormalizedItem;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.OrderAttributes;
import com.jinweilan.trade.modules.order.service.TradeOrderAssembler.PreparedOrder;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import com.jinweilan.trade.modules.order.vo.PlanOrderBatchResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TradeOrderCommandServiceImpl implements TradeOrderCommandService {
    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper itemMapper;
    private final TradeOrderWriter writer;
    private final TradeOrderAssembler assembler;

    public TradeOrderCommandServiceImpl(TradeOrderMapper orderMapper, TradeOrderItemMapper itemMapper,
                                        TradeOrderWriter writer, TradeOrderAssembler assembler) {
        this.orderMapper = orderMapper;
        this.itemMapper = itemMapper;
        this.writer = writer;
        this.assembler = assembler;
    }

    /**
     * 通用单笔创建。最外层事务显式 READ_COMMITTED；若被外部事务包裹，幂等/待处理读取也使用锁定读，
     * 不依赖内层隔离设置覆盖外层。账户行锁始终是第一条写路径锁。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TradeOrderCreatedResult createOrder(CreateTradeOrderRequest request) {
        if (request == null) {
            throw bad("创建请求不能为空");
        }
        if (request.sourceType() == null) {
            throw bad("交易来源不能为空");
        }
        String sourceId = requiredText(request.sourceId(), "来源标识不能为空", 64);
        if (request.accountId() == null || request.accountId() <= 0) {
            throw bad("财富账户编号必须为正整数");
        }
        if (request.portfolioId() != null && request.portfolioId() <= 0) {
            throw bad("组合编号必须为正整数");
        }
        String actor = requiredText(request.createdBy(), "操作身份不能为空", 64);
        String key = requiredText(request.idempotencyKey(), "幂等标识不能为空", 64);
        String remark = normalizeRemark(request.remark());
        int accountId = request.accountId();
        List<NormalizedItem> items = assembler.normalizeRequests(request.items());
        assembler.totalAmount(items);

        Integer locked = orderMapper.lockAccount(accountId);
        if (locked == null) {
            throw notFound("财富账户不存在: " + accountId);
        }
        Integer portfolioId = orderMapper.findAccountPortfolio(accountId);
        if (portfolioId == null) {
            throw notFound("财富账户未关联组合: " + accountId);
        }
        if (request.portfolioId() != null && !request.portfolioId().equals(portfolioId)) {
            throw bad("组合与财富账户不匹配");
        }

        String hash = assembler.fingerprint(request.sourceType(), sourceId, accountId, portfolioId, actor, remark, items);
        TradeOrder existing = orderMapper.findByIdempotencyKey(key, accountId);
        if (existing != null) {
            String storedHash = existing.getIdempotencyHash();
            if (storedHash == null) {
                // 兼容 Phase 2 早期无请求指纹的历史计划订单：按已持久化的字段/明细重建指纹，同样区分同内容与异内容。
                List<NormalizedItem> storedItems = itemMapper.findByOrderId(existing.getId()).stream()
                        .map(item -> new NormalizedItem(item.getTradeDirection(), item.getSourceCode(),
                                item.getTargetCode(), item.getTradeAmount())).toList();
                storedHash = assembler.fingerprint(existing.getSourceType(), existing.getSourceId(),
                        existing.getAccountId(), existing.getPortfolioId(), existing.getCreatedBy(), existing.getRemark(),
                        storedItems);
            }
            if (hash.equals(storedHash)) {
                return TradeOrderCreatedResult.from(existing, true);
            }
            throw conflict("幂等标识已用于不同的创建请求");
        }

        SourceResolution source = resolveSource(request.sourceType(), sourceId, accountId, portfolioId, actor);
        if (source.planId() != null && orderMapper.countPlanOrders(source.planId(), accountId) > 0) {
            throw conflict("来源计划已为该账户制单，不能重复追加");
        }
        if (!orderMapper.lockPendingOrderIds(accountId).isEmpty()) {
            throw conflict("账户 " + accountId + " 有待处理交易单");
        }

        PreparedOrder prepared = assembler.prepare(new OrderAttributes(accountId, portfolioId, source.planId(),
                request.sourceType(), sourceId, source.kind(), actor, remark, key, hash), items);
        TradeOrder saved = writer.persist(prepared.order(), prepared.items());
        return TradeOrderCreatedResult.from(saved, false);
    }

    /**
     * 受限的原计划批次制单：计划模块已完成匹配/选户，订单模块在同一事务原子写入
     * rebalance_plan、实际账户范围、订单主表/明细与 CREATE 日志。
     * 重放在锁计划后直接返回原单，不按最新持仓重新选户、不重新校验基金或追加；首次制单先登记范围，
     * 不存在“先有范围还是先有订单”的循环。普通 HTTP 创建命令没有登记/扩展范围的能力。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanOrderBatchResult createPlanOrders(CreatePlanOrdersRequest request) {
        if (request == null) {
            throw bad("计划制单请求不能为空");
        }
        if (request.scope() == null) {
            throw bad("计划范围不能为空");
        }
        if (request.subjectId() == null || request.subjectId() <= 0) {
            throw bad("计划主体编号必须为正整数");
        }
        String actor = requiredText(request.createdBy(), "操作身份不能为空", 64);
        if (request.requestId() == null) {
            throw bad("计划请求编号不能为空");
        }
        if (request.orders() == null) {
            throw bad("计划制单明细不能为空");
        }
        if (request.orders().size() > 500) {
            throw bad("同一计划最多包含 500 个账户");
        }
        String planId = request.requestId().toString();
        PlanScope scope = request.scope();
        int subject = request.subjectId();

        List<PlanAccountOrderRequest> proposals = new ArrayList<>();
        Set<Integer> seenAccounts = new HashSet<>();
        for (PlanAccountOrderRequest proposal : request.orders()) {
            if (proposal == null) {
                throw bad("计划制单明细不能为空");
            }
            if (proposal.accountId() == null || proposal.accountId() <= 0) {
                throw bad("财富账户编号必须为正整数");
            }
            if (!seenAccounts.add(proposal.accountId())) {
                throw bad("同一计划不能重复包含账户: " + proposal.accountId());
            }
            if (proposal.kind() == null) {
                throw bad("交易类型不能为空");
            }
            if (proposal.kind() == OrderKind.CORRECTION) {
                throw bad("计划制单只能创建建仓或调仓交易单");
            }
            proposals.add(proposal);
        }
        proposals.sort(Comparator.comparingInt(PlanAccountOrderRequest::accountId));

        // 所有写路径统一按账户 ID 升序取得账户行锁，再做锁定读与普通读。
        Map<Integer, Integer> portfolios = new LinkedHashMap<>();
        for (PlanAccountOrderRequest proposal : proposals) {
            int account = proposal.accountId();
            Integer locked = orderMapper.lockAccount(account);
            if (locked == null) {
                throw notFound("财富账户不存在: " + account);
            }
            Integer portfolioId = orderMapper.findAccountPortfolio(account);
            if (portfolioId == null) {
                throw notFound("财富账户未关联组合: " + account);
            }
            portfolios.put(account, portfolioId);
        }

        String existingPlan = orderMapper.lockPlan(planId);
        if (existingPlan != null) {
            String planScope = orderMapper.findPlanScope(planId);
            Integer planSubject = orderMapper.findPlanSubject(planId);
            String planAdvisor = orderMapper.findPlanAdvisor(planId);
            if (!scope.name().equals(planScope) || !Objects.equals(subject, planSubject) || !actor.equals(planAdvisor)) {
                throw conflict("计划请求编号已用于其他调仓计划");
            }
            List<TradeOrder> existingOrders = orderMapper.findByPlanId(planId);
            List<TradeOrderCreatedResult> results = existingOrders.stream()
                    .map(order -> TradeOrderCreatedResult.from(order, true)).toList();
            return new PlanOrderBatchResult(planId, scope, subject, actor, true, results);
        }

        if (proposals.isEmpty()) {
            throw conflict("没有匹配且需要调整的账户");
        }
        List<PreparedOrder> preparedOrders = new ArrayList<>();
        for (PlanAccountOrderRequest proposal : proposals) {
            int account = proposal.accountId();
            int portfolioId = portfolios.get(account);
            OrderSourceType sourceType;
            if (scope == PlanScope.PORTFOLIO) {
                if (subject != portfolioId) {
                    throw bad("财富账户不属于来源组合调仓计划的范围");
                }
                if (proposal.kind() != OrderKind.REBALANCE) {
                    throw bad("组合调仓计划只能创建调仓交易单");
                }
                sourceType = OrderSourceType.PORTFOLIO_REBALANCE;
            } else {
                if (subject != account) {
                    throw bad("来源账户调仓计划与财富账户不匹配");
                }
                if (proposal.kind() == OrderKind.OPEN) {
                    sourceType = OrderSourceType.OPEN;
                } else if (proposal.kind() == OrderKind.REBALANCE) {
                    sourceType = OrderSourceType.ACCOUNT_REBALANCE;
                } else {
                    throw bad("单户计划只支持建仓或调仓交易单");
                }
            }
            List<NormalizedItem> items = assembler.normalizeRequests(proposal.items());
            String hash = assembler.fingerprint(sourceType, planId, account, portfolioId, actor, null, items);
            preparedOrders.add(assembler.prepare(new OrderAttributes(account, portfolioId, planId, sourceType,
                    planId, proposal.kind(), actor, null, planId, hash), items));
        }
        for (PlanAccountOrderRequest proposal : proposals) {
            if (!orderMapper.lockPendingOrderIds(proposal.accountId()).isEmpty()) {
                throw conflict("账户 " + proposal.accountId() + " 有待处理交易单");
            }
        }

        if (orderMapper.insertPlan(planId, scope.name(), subject, actor) != 1) {
            throw conflict("调仓计划写入失败");
        }
        List<TradeOrderCreatedResult> results = new ArrayList<>();
        for (PreparedOrder prepared : preparedOrders) {
            int account = prepared.order().getAccountId();
            orderMapper.registerPlanAccount(planId, account);
            TradeOrder saved = writer.persist(prepared.order(), prepared.items());
            results.add(TradeOrderCreatedResult.from(saved, false));
        }
        return new PlanOrderBatchResult(planId, scope, subject, actor, false, List.copyOf(results));
    }

    private SourceResolution resolveSource(OrderSourceType type, String sourceId, int accountId, int portfolioId,
                                           String actor) {
        return switch (type) {
            case OPEN -> new SourceResolution(null, OrderKind.OPEN);
            case PORTFOLIO_REBALANCE -> {
                String scope = orderMapper.findPlanScope(sourceId);
                if (scope == null) {
                    throw notFound("调仓计划不存在: " + sourceId);
                }
                if (!"PORTFOLIO".equals(scope)) {
                    throw conflict("来源计划不是组合调仓计划");
                }
                if (!actor.equals(orderMapper.findPlanAdvisor(sourceId))) {
                    throw conflict("来源调仓计划不属于当前操作人");
                }
                Integer subject = orderMapper.findPlanSubject(sourceId);
                if (subject == null || subject != portfolioId) {
                    throw bad("财富账户不属于来源组合调仓计划的范围");
                }
                requirePlanAccount(sourceId, accountId);
                yield new SourceResolution(sourceId, OrderKind.REBALANCE);
            }
            case ACCOUNT_REBALANCE -> {
                String scope = orderMapper.findPlanScope(sourceId);
                if (scope == null) {
                    throw notFound("调仓计划不存在: " + sourceId);
                }
                if (!"ACCOUNT".equals(scope)) {
                    throw conflict("来源计划不是账户调仓计划");
                }
                if (!actor.equals(orderMapper.findPlanAdvisor(sourceId))) {
                    throw conflict("来源调仓计划不属于当前操作人");
                }
                Integer subject = orderMapper.findPlanSubject(sourceId);
                if (subject == null || subject != accountId) {
                    throw bad("来源账户调仓计划与财富账户不匹配");
                }
                requirePlanAccount(sourceId, accountId);
                yield new SourceResolution(sourceId, OrderKind.REBALANCE);
            }
            case CORRECTION -> {
                long settlementId;
                try {
                    settlementId = Long.parseLong(sourceId);
                } catch (NumberFormatException e) {
                    throw bad("差错处理来源标识必须为失败交割单 ID");
                }
                if (settlementId <= 0) {
                    throw bad("差错处理来源标识必须为正整数");
                }
                String outcome = orderMapper.findSettlementOutcome(settlementId);
                if (outcome == null) {
                    throw notFound("来源交割单不存在: " + settlementId);
                }
                if (!"FAIL".equals(outcome)) {
                    throw conflict("只有失败交割单才能作为差错处理来源");
                }
                if (orderMapper.countCorrectionsBySettlement(settlementId) > 0) {
                    throw conflict("该失败交割已关联重发交易单");
                }
                yield new SourceResolution(null, OrderKind.CORRECTION);
            }
        };
    }

    /** 计划范围以创建计划时实际登记的账户为准；历史计划/已制单账户由迁移回填或订单兜底确认。 */
    private void requirePlanAccount(String planId, int accountId) {
        if (orderMapper.countPlanAccounts(planId, accountId) == 0
                && orderMapper.countPlanOrders(planId, accountId) == 0) {
            throw conflict("财富账户不在来源调仓计划确定的范围内");
        }
    }

    private static String normalizeRemark(String remark) {
        if (remark == null) {
            return null;
        }
        if (remark.length() > 200) {
            throw bad("备注长度不能超过 200");
        }
        String trimmed = remark.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String requiredText(String value, String emptyMessage, int maxLength) {
        if (value == null || value.isBlank()) {
            throw bad(emptyMessage);
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw bad("字段长度不能超过 " + maxLength);
        }
        return trimmed;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record SourceResolution(String planId, OrderKind kind) {
    }
}
