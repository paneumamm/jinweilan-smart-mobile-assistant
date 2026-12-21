package com.jinweilan.trade.modules.order.service.impl;

import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.mapper.TradeOrderMapper;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TradeOrderCommandServiceImpl implements TradeOrderCommandService {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999.99");
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("9999999999999999.9999");
    private static final int QUANTITY_SCALE = 4;
    private final TradeOrderMapper orderMapper;
    private final TradeOrderWriter writer;
    private final FundQueryService fundQueryService;

    public TradeOrderCommandServiceImpl(TradeOrderMapper orderMapper, TradeOrderWriter writer,
                                        FundQueryService fundQueryService) {
        this.orderMapper = orderMapper;
        this.writer = writer;
        this.fundQueryService = fundQueryService;
    }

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
        List<NormalizedItem> items = normalizeItems(request.items());
        BigDecimal total = items.stream().map(NormalizedItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.UNNECESSARY);
        if (total.compareTo(MAX_AMOUNT) > 0) {
            throw bad("交易单总金额超出允许范围");
        }

        // 账户行锁覆盖幂等检查、待处理冲突检查和插入，保证同一账户并发提交串行化。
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

        String hash = fingerprint(request.sourceType(), sourceId, accountId, portfolioId, actor, remark, items);
        TradeOrder existing = orderMapper.findByIdempotencyKey(key, accountId);
        if (existing != null) {
            if (hash.equals(existing.getIdempotencyHash())) {
                return TradeOrderCreatedResult.from(existing, true);
            }
            throw conflict("幂等标识已用于不同的创建请求");
        }

        SourceResolution source = resolveSource(request.sourceType(), sourceId, accountId, portfolioId);
        Map<String, FundVO> funds = loadAndValidateFunds(items);

        if (orderMapper.countPendingByAccount(accountId) > 0) {
            throw conflict("账户 " + accountId + " 有待处理交易单");
        }

        TradeOrder order = new TradeOrder();
        order.setOrderNo(TradeOrderWriter.nextOrderNo());
        order.setAccountId(accountId);
        order.setPortfolioId(portfolioId);
        order.setPlanId(source.planId());
        order.setSourceType(request.sourceType());
        order.setSourceId(sourceId);
        order.setKind(source.kind());
        order.setStatus(OrderStatus.PENDING);
        order.setTotalAmount(total);
        order.setCreatedBy(actor);
        order.setRemark(remark);
        order.setIdempotencyKey(key);
        order.setIdempotencyHash(hash);
        order.setRejection(null);

        List<TradeOrderItem> entities = new ArrayList<>();
        for (NormalizedItem item : items) {
            FundVO target = funds.get(item.targetCode());
            BigDecimal quantity = item.amount().divide(target.netValue(), QUANTITY_SCALE, RoundingMode.HALF_UP);
            if (quantity.signum() <= 0) {
                throw conflict("按参考净值折算的份额低于最小精度: " + target.code());
            }
            if (quantity.compareTo(MAX_QUANTITY) > 0) {
                throw bad("按参考净值折算的份额超出允许范围: " + target.code());
            }
            TradeOrderItem entity = new TradeOrderItem();
            entity.setSourceCode(item.sourceCode());
            entity.setTargetCode(item.targetCode());
            entity.setTradeDirection(item.direction());
            entity.setTradeAmount(item.amount());
            entity.setReferenceNetValue(target.netValue());
            entity.setTradeQuantity(quantity);
            entity.setItemStatus(OrderItemStatus.PENDING);
            entities.add(entity);
        }
        TradeOrder saved = writer.persist(order, entities);
        return TradeOrderCreatedResult.from(saved, false);
    }

    private SourceResolution resolveSource(OrderSourceType type, String sourceId, int accountId, int portfolioId) {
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
                Integer subject = orderMapper.findPlanSubject(sourceId);
                if (subject == null || subject != portfolioId) {
                    throw bad("财富账户不属于来源组合调仓计划的范围");
                }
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
                Integer subject = orderMapper.findPlanSubject(sourceId);
                if (subject == null || subject != accountId) {
                    throw bad("来源账户调仓计划与财富账户不匹配");
                }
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

    private Map<String, FundVO> loadAndValidateFunds(List<NormalizedItem> items) {
        Set<String> codes = new LinkedHashSet<>();
        for (NormalizedItem item : items) {
            codes.add(item.targetCode());
            if (item.sourceCode() != null) {
                codes.add(item.sourceCode());
            }
        }
        Map<String, FundVO> loaded = new LinkedHashMap<>();
        for (FundVO fund : fundQueryService.listByCodes(codes)) {
            loaded.put(fund.code(), fund);
        }
        for (String code : codes) {
            if (!loaded.containsKey(code)) {
                throw notFound("基金不存在: " + code);
            }
        }
        for (NormalizedItem item : items) {
            FundVO target = loaded.get(item.targetCode());
            if (target.status() != FundStatus.ACTIVE) {
                throw conflict("基金已停用: " + target.code());
            }
            if (target.subscriptionStatus() != FundTradeStatus.OPEN) {
                throw conflict("基金当前不可申购: " + target.code() + " (" + target.subscriptionStatus() + ")");
            }
            if (item.direction() == TradeDirection.CONVERT) {
                FundVO source = loaded.get(item.sourceCode());
                if (source.status() != FundStatus.ACTIVE) {
                    throw conflict("来源基金已停用: " + source.code());
                }
                if (source.redemptionStatus() != FundTradeStatus.OPEN) {
                    throw conflict("来源基金当前不可赎回: " + source.code() + " (" + source.redemptionStatus() + ")");
                }
            }
        }
        return loaded;
    }

    private static List<NormalizedItem> normalizeItems(List<CreateTradeOrderItemRequest> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            throw bad("交易明细不能为空");
        }
        if (inputs.size() > 200) {
            throw bad("交易明细不能超过 200 条");
        }
        List<NormalizedItem> result = new ArrayList<>();
        for (CreateTradeOrderItemRequest input : inputs) {
            if (input == null) {
                throw bad("交易明细不能为空");
            }
            if (input.tradeDirection() == null) {
                throw bad("交易方向不能为空");
            }
            String target = requiredText(input.fundCode(), "目标基金代码不能为空", 16);
            String source = input.sourceFundCode() == null ? null : input.sourceFundCode().trim();
            BigDecimal amount = input.tradeAmount();
            if (amount == null) {
                throw bad("交易金额不能为空");
            }
            if (amount.scale() > 2) {
                throw bad("交易金额最多保留两位小数");
            }
            BigDecimal normalized = amount.setScale(2, RoundingMode.UNNECESSARY);
            if (normalized.signum() <= 0) {
                throw bad("交易金额必须大于 0");
            }
            if (normalized.compareTo(MAX_AMOUNT) > 0) {
                throw bad("交易金额超出允许范围");
            }
            if (input.tradeDirection() == TradeDirection.SUBSCRIBE) {
                if (source != null && !source.isEmpty()) {
                    throw bad("现金申购不能填写来源基金");
                }
                source = null;
            } else {
                if (source == null || source.isEmpty()) {
                    throw bad("基金转换必须填写来源基金");
                }
                if (source.length() > 16) {
                    throw bad("来源基金代码长度不能超过 16");
                }
                if (source.equals(target)) {
                    throw bad("来源基金与目标基金不能相同");
                }
            }
            result.add(new NormalizedItem(input.tradeDirection(), source, target, normalized));
        }
        return result;
    }

    private static String fingerprint(OrderSourceType type, String sourceId, int accountId, int portfolioId,
                                      String actor, String remark, List<NormalizedItem> items) {
        StringBuilder canonical = new StringBuilder();
        field(canonical, type.name());
        field(canonical, sourceId);
        field(canonical, Integer.toString(accountId));
        field(canonical, Integer.toString(portfolioId));
        field(canonical, actor);
        field(canonical, remark == null ? "" : remark);
        field(canonical, Integer.toString(items.size()));
        for (NormalizedItem item : items) {
            field(canonical, item.direction().name());
            field(canonical, item.sourceCode() == null ? "" : item.sourceCode());
            field(canonical, item.targetCode());
            field(canonical, item.amount().toPlainString());
        }
        return TradeOrderWriter.sha256(canonical.toString());
    }

    private static void field(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value).append('|');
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

    private record NormalizedItem(TradeDirection direction, String sourceCode, String targetCode, BigDecimal amount) {
    }

    private record SourceResolution(String planId, OrderKind kind) {
    }
}
