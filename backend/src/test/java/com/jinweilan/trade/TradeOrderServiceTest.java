package com.jinweilan.trade;

import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.enums.OrderItemStatus;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.mapper.TradeOrderItemMapper;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class TradeOrderServiceTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired TradeOrderQueryService queries;
    @Autowired TradeOrderItemMapper itemMapper;
    @Autowired JdbcTemplate db;

    @Test
    void singleSubscribePersistsHeaderItemsAndAuditWithoutExecuting() {
        CreateTradeOrderRequest request = request(OrderSourceType.OPEN, "OPEN-SRC-001", 103, "idem-open-001",
                "教学建仓", List.of(subscribe("F01", "1000.00")));
        TradeOrderCreatedResult result = commands.createOrder(request);

        assertNotNull(result.orderId());
        assertTrue(result.orderNo().matches("TO-\\d{8}-[0-9A-F]{12}"), result.orderNo());
        assertEquals(OrderStatus.PENDING, result.status());
        assertEquals(new BigDecimal("1000.00"), result.totalAmount());
        assertNotNull(result.createdAt());
        assertFalse(result.duplicate());

        Map<String, Object> header = db.queryForMap("SELECT * FROM trade_order WHERE id = ?", result.orderId());
        assertEquals(result.orderNo(), header.get("order_no"));
        assertEquals(103, ((Number) header.get("account_id")).intValue());
        assertEquals(1, ((Number) header.get("portfolio_id")).intValue());
        assertNull(header.get("plan_id"));
        assertEquals("OPEN", header.get("source_type"));
        assertEquals("OPEN-SRC-001", header.get("source_id"));
        assertEquals("OPEN", header.get("kind"));
        assertEquals("PENDING", header.get("status"));
        assertEquals(new BigDecimal("1000.00"), header.get("total_amount"));
        assertEquals("advisor", header.get("created_by"));
        assertEquals("教学建仓", header.get("remark"));
        assertEquals("idem-open-001", header.get("idempotency_key"));
        assertEquals(64, header.get("idempotency_hash").toString().length());
        assertNotNull(header.get("created_at"));
        assertNotNull(header.get("updated_at"));

        List<TradeOrderItem> items = itemMapper.findByOrderId(result.orderId());
        assertEquals(1, items.size());
        TradeOrderItem item = items.getFirst();
        assertNull(item.getSourceCode());
        assertEquals("F01", item.getTargetCode());
        assertEquals(TradeDirection.SUBSCRIBE, item.getTradeDirection());
        assertEquals(new BigDecimal("1000.00"), item.getTradeAmount());
        assertEquals(new BigDecimal("1.2356"), item.getReferenceNetValue());
        assertEquals(new BigDecimal("1000.00").divide(new BigDecimal("1.2356"), 4, RoundingMode.HALF_UP),
                item.getTradeQuantity());
        assertEquals(OrderItemStatus.PENDING, item.getItemStatus());
        assertNotNull(item.getCreatedAt());

        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action='CREATE' AND actor='advisor'",
                Integer.class, result.orderId()));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM holding WHERE account_id=103", Integer.class));
        assertEquals(new BigDecimal("10000.00"),
                db.queryForObject("SELECT cash FROM wealth_account WHERE id=103", BigDecimal.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
    }

    @Test
    void multipleItemsWithAccountPlanSnapshotNavAndTotal() {
        String planId = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                planId, "ACCOUNT", 101, "advisor");
        db.update("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (?,?)", planId, 101);
        TradeOrderCreatedResult result = commands.createOrder(request(OrderSourceType.ACCOUNT_REBALANCE, planId,
                101, "idem-multi-001", "多明细", List.of(subscribe("F01", "100.00"), convert("F02", "F05", "250.50"))));

        assertEquals(new BigDecimal("350.50"), result.totalAmount());
        Map<String, Object> header = db.queryForMap("SELECT * FROM trade_order WHERE id=?", result.orderId());
        assertEquals(planId, header.get("plan_id"));
        assertEquals("ACCOUNT_REBALANCE", header.get("source_type"));
        assertEquals(planId, header.get("source_id"));
        assertEquals("REBALANCE", header.get("kind"));
        assertEquals(1, ((Number) header.get("portfolio_id")).intValue());

        List<TradeOrderItem> items = itemMapper.findByOrderId(result.orderId());
        assertEquals(2, items.size());
        TradeOrderItem first = items.getFirst();
        assertEquals(TradeDirection.SUBSCRIBE, first.getTradeDirection());
        assertEquals("F01", first.getTargetCode());
        assertNull(first.getSourceCode());
        assertEquals(new BigDecimal("1.2356"), first.getReferenceNetValue());
        assertEquals(new BigDecimal("100.00").divide(new BigDecimal("1.2356"), 4, RoundingMode.HALF_UP),
                first.getTradeQuantity());
        TradeOrderItem second = items.get(1);
        assertEquals(TradeDirection.CONVERT, second.getTradeDirection());
        assertEquals("F02", second.getSourceCode());
        assertEquals("F05", second.getTargetCode());
        assertEquals(new BigDecimal("250.50"), second.getTradeAmount());
        assertEquals(new BigDecimal("1.1520"), second.getReferenceNetValue());
        assertEquals(new BigDecimal("250.50").divide(new BigDecimal("1.1520"), 4, RoundingMode.HALF_UP),
                second.getTradeQuantity());
        assertTrue(second.getId() > first.getId());

        TradeOrderDetailVO detail = queries.getOrderById(result.orderId());
        assertEquals(result.orderNo(), detail.getOrderNo());
        assertEquals("模拟账户 A", detail.getAccountName());
        assertEquals("均衡组合", detail.getPortfolioName());
        assertEquals("advisor", detail.getCreatedBy());
        assertEquals("多明细", detail.getRemark());
        assertEquals(2, detail.getItems().size());
        assertEquals("SUBSCRIBE", detail.getItems().getFirst().getTradeDirection().name());
        assertEquals("F05", detail.getItems().get(1).getFundCode());
        assertEquals("教学均衡", detail.getItems().get(1).getFundName());
        assertEquals("F02", detail.getItems().get(1).getSourceFundCode());
        assertEquals("教学稳健", detail.getItems().get(1).getSourceFundName());
        assertEquals("PENDING", detail.getItems().get(1).getStatus().name());
    }

    @Test
    void portfolioPlanUsesSameIdempotencyKeyPerAccount() {
        String planId = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                planId, "PORTFOLIO", 1, "advisor");
        db.update("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (?,?)", planId, 104);
        db.update("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (?,?)", planId, 101);
        TradeOrderCreatedResult first = commands.createOrder(request(OrderSourceType.PORTFOLIO_REBALANCE, planId,
                104, planId, "组合一", List.of(subscribe("F01", "50.00"))));
        TradeOrderCreatedResult second = commands.createOrder(request(OrderSourceType.PORTFOLIO_REBALANCE, planId,
                101, planId, "组合二", List.of(subscribe("F02", "60.00"))));
        assertNotEquals(first.orderId(), second.orderId());
        assertFalse(first.duplicate());
        assertFalse(second.duplicate());
        assertEquals("PORTFOLIO_REBALANCE", db.queryForObject("SELECT source_type FROM trade_order WHERE id=?",
                String.class, first.orderId()));
        assertEquals("REBALANCE", db.queryForObject("SELECT kind FROM trade_order WHERE id=?",
                String.class, first.orderId()));
        assertEquals(planId, db.queryForObject("SELECT plan_id FROM trade_order WHERE id=?",
                String.class, second.orderId()));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE idempotency_key=?", Integer.class, planId));
    }

    @Test
    void sameRequestReplayReturnsOriginalAndChangedPayloadIsRejected() {
        CreateTradeOrderRequest request = request(OrderSourceType.OPEN, "OPEN-IDEM", 103, "idem-replay",
                "重放验证", List.of(subscribe("F01", "100.00")));
        TradeOrderCreatedResult created = commands.createOrder(request);
        TradeOrderCreatedResult replay = commands.createOrder(request);
        assertFalse(created.duplicate());
        assertTrue(replay.duplicate());
        assertEquals(created.orderId(), replay.orderId());
        assertEquals(created.orderNo(), replay.orderNo());
        assertEquals(created.createdAt(), replay.createdAt());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_item", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class));

        CreateTradeOrderRequest changed = request(OrderSourceType.OPEN, "OPEN-IDEM", 103, "idem-replay",
                "重放验证", List.of(subscribe("F01", "101.00")));
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class, () -> commands.createOrder(changed));
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertTrue(conflict.getReason().contains("幂等标识"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
    }

    @Test
    void idempotencyKeyIsScopedByAccountAndPendingOrderBlocksAnotherRequest() {
        CreateTradeOrderRequest first = request(OrderSourceType.OPEN, "OPEN-SAME", 103, "same-key-different-account",
                null, List.of(subscribe("F01", "100.00")));
        TradeOrderCreatedResult one = commands.createOrder(first);
        TradeOrderCreatedResult two = commands.createOrder(request(OrderSourceType.OPEN, "OPEN-SAME", 102,
                "same-key-different-account", null, List.of(subscribe("F02", "100.00"))));
        assertNotEquals(one.orderId(), two.orderId());
        assertFalse(two.duplicate());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));

        ResponseStatusException pending = assertThrows(ResponseStatusException.class,
                () -> commands.createOrder(request(OrderSourceType.OPEN, "OPEN-OTHER", 103,
                        "another-key", null, List.of(subscribe("F01", "10.00")))));
        assertEquals(HttpStatus.CONFLICT, pending.getStatusCode());
        assertTrue(pending.getReason().contains("有待处理交易单"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
    }

    static CreateTradeOrderRequest request(OrderSourceType type, String sourceId, int accountId, String key,
                                           String remark, List<CreateTradeOrderItemRequest> items) {
        return new CreateTradeOrderRequest(type, sourceId, accountId, null, remark, key, items, "advisor");
    }

    static CreateTradeOrderItemRequest subscribe(String fundCode, String amount) {
        return new CreateTradeOrderItemRequest(fundCode, null, TradeDirection.SUBSCRIBE, new BigDecimal(amount));
    }

    static CreateTradeOrderItemRequest convert(String sourceFundCode, String fundCode, String amount) {
        return new CreateTradeOrderItemRequest(fundCode, sourceFundCode, TradeDirection.CONVERT, new BigDecimal(amount));
    }
}
