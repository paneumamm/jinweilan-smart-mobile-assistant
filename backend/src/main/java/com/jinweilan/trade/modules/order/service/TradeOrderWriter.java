package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.modules.audit.Audit;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.mapper.TradeOrderItemMapper;
import com.jinweilan.trade.modules.order.mapper.TradeOrderMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 交易单主表、明细和 CREATE 操作记录的统一持久化组件。
 * 本身不开启新事务，由调用方（公共服务或既有 Phase 1 Orders 适配层）的 Spring 事务统一提交/回滚。
 */
@Component
public class TradeOrderWriter {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final TradeOrderMapper orderMapper;
    private final TradeOrderItemMapper itemMapper;
    private final Audit audit;

    public TradeOrderWriter(TradeOrderMapper orderMapper, TradeOrderItemMapper itemMapper, Audit audit) {
        this.orderMapper = orderMapper;
        this.itemMapper = itemMapper;
        this.audit = audit;
    }

    public TradeOrder persist(TradeOrder order, List<TradeOrderItem> items) {
        if (order.getOrderNo() == null || order.getOrderNo().isBlank()) {
            order.setOrderNo(nextOrderNo());
        }
        if (orderMapper.insert(order) != 1 || order.getId() == null) {
            throw new IllegalStateException("交易单主表写入失败");
        }
        for (TradeOrderItem item : items) {
            item.setOrderId(order.getId());
            if (itemMapper.insert(item) != 1 || item.getId() == null) {
                throw new IllegalStateException("交易单明细写入失败");
            }
        }
        audit.log(order.getId(), order.getCreatedBy(), "CREATE");
        TradeOrder saved = orderMapper.selectById(order.getId());
        return saved == null ? order : saved;
    }

    public static String nextOrderNo() {
        String date = LocalDate.now(BUSINESS_ZONE).format(DateTimeFormatter.BASIC_ISO_DATE);
        String random = UUID.randomUUID().toString().replace("-", "")
                .substring(0, 12).toUpperCase(Locale.ROOT);
        return "TO-" + date + "-" + random;
    }

    public static String sha256(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
