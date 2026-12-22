package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 订单创建的唯一装配规则：请求/旧 Leg 规范化、金额精度与上限、基金限制、参考净值/日期/四位估算份额、
 * 金额总计与幂等指纹。公共命令、计划批次服务与旧 Orders 适配层都调用本组件，不各自保留一套规则。
 */
@Component
public class TradeOrderAssembler {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999.99");
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("9999999999999999.9999");
    private static final int QUANTITY_SCALE = 4;
    private final FundTradeValidator fundTradeValidator;

    public TradeOrderAssembler(FundTradeValidator fundTradeValidator) {
        this.fundTradeValidator = fundTradeValidator;
    }

    public record NormalizedItem(TradeDirection direction, String sourceCode, String targetCode, BigDecimal amount) {
        public Leg asLeg() {
            return new Leg(sourceCode, targetCode, amount);
        }
    }

    public record OrderAttributes(
            int accountId,
            int portfolioId,
            String planId,
            OrderSourceType sourceType,
            String sourceId,
            OrderKind kind,
            String createdBy,
            String remark,
            String idempotencyKey,
            String idempotencyHash) {
    }

    public record PreparedOrder(TradeOrder order, List<TradeOrderItem> items) {
    }

    /** 新公共服务请求的统一规范化与参数规则。 */
    public List<NormalizedItem> normalizeRequests(List<CreateTradeOrderItemRequest> inputs) {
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
            BigDecimal normalized = normalizeAmount(input.tradeAmount());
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

    /** 旧计划/差错适配层的 List&lt;Leg&gt; 转为同一规范模型，仍只支持金额驱动的 SUBSCRIBE/CONVERT。 */
    public List<NormalizedItem> normalizeLegs(List<Leg> legs) {
        if (legs == null || legs.isEmpty()) {
            throw bad("交易明细不能为空");
        }
        if (legs.size() > 200) {
            throw bad("交易明细不能超过 200 条");
        }
        List<CreateTradeOrderItemRequest> inputs = new ArrayList<>();
        for (Leg leg : legs) {
            if (leg == null) {
                throw bad("交易明细不能为空");
            }
            TradeDirection direction = leg.source() == null ? TradeDirection.SUBSCRIBE : TradeDirection.CONVERT;
            inputs.add(new CreateTradeOrderItemRequest(leg.target(), leg.source(), direction, leg.amount()));
        }
        return normalizeRequests(inputs);
    }

    public BigDecimal totalAmount(List<NormalizedItem> items) {
        BaseCheck.requireItems(items);
        BigDecimal total = items.stream().map(NormalizedItem::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.UNNECESSARY);
        if (total.compareTo(MAX_AMOUNT) > 0) {
            throw bad("交易单总金额超出允许范围");
        }
        return total;
    }

    /** 与 Phase 2 公共命令保持完全一致的规范化请求指纹，已有幂等键/哈希继续兼容。 */
    public String fingerprint(OrderSourceType type, String sourceId, int accountId, int portfolioId,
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

    public PreparedOrder prepare(OrderAttributes attributes, List<NormalizedItem> items) {
        BigDecimal total = totalAmount(items);
        Map<String, FundVO> funds = fundTradeValidator.requireTradable(
                items.stream().map(NormalizedItem::asLeg).toList());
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
            entity.setReferenceNetValueDate(target.netValueDate());
            entity.setTradeQuantity(quantity);
            entity.setItemStatus(OrderItemStatus.PENDING);
            entities.add(entity);
        }
        TradeOrder order = new TradeOrder();
        order.setOrderNo(TradeOrderWriter.nextOrderNo());
        order.setAccountId(attributes.accountId());
        order.setPortfolioId(attributes.portfolioId());
        order.setPlanId(attributes.planId());
        order.setSourceType(attributes.sourceType());
        order.setSourceId(attributes.sourceId());
        order.setKind(attributes.kind());
        order.setStatus(OrderStatus.PENDING);
        order.setTotalAmount(total);
        order.setCreatedBy(attributes.createdBy());
        order.setRemark(attributes.remark());
        order.setIdempotencyKey(attributes.idempotencyKey());
        order.setIdempotencyHash(attributes.idempotencyHash());
        order.setRejection(null);
        return new PreparedOrder(order, entities);
    }

    private static BigDecimal normalizeAmount(BigDecimal amount) {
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
        return normalized;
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

    private static void field(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value).append('|');
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static final class BaseCheck {
        private static void requireItems(List<NormalizedItem> items) {
            if (items == null || items.isEmpty()) {
                throw bad("交易明细不能为空");
            }
        }
    }
}
