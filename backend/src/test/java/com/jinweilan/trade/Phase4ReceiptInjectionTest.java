package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.integration.trading.TradingGateway.Execution;
import com.jinweilan.trade.integration.trading.TradingGateway.Instruction;
import com.jinweilan.trade.integration.trading.TradingGateway.Receipt;
import com.jinweilan.trade.integration.trading.TradingGateway.Scenario;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.position.Positions;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T05 单明细 PARTIAL、T07 暂停基金、T09 非法回执、T10 第一笔成功持久化后注入失败的真实隔离库事务测试。
 * TradingGateway 使用测试替身注入回执/观察调用次数；Positions 使用 spy 注入技术异常。这里证明的是
 * A 侧事务与校验，不冒充实盘/真实网关或与 D 最新 SettlementReceipts 的正式联调（另见隔离副本）。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase4ReceiptInjectionTest {
    @Autowired Decisions decisions;
    @Autowired TradeOrderCommandService commands;
    @Autowired JdbcTemplate db;
    @MockitoBean TradingGateway gateway;
    @MockitoSpyBean Positions positionsSpy;

    @BeforeEach
    void receiptFromInstruction() {
        when(gateway.submitOrder(any())).thenAnswer(invocation -> {
            Instruction instruction = invocation.getArgument(0);
            return new Receipt(instruction.orderId(), instruction.scenario());
        });
    }

    @Test
    void t05_singleItemPartialIsRejectedBeforeGatewaySubmitAndLeavesNoWrite() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T05-SINGLE-PARTIAL", 103, "t05-single-key",
                null, List.of(subscribe("F01", "1000.00")))).orderId();
        BigDecimal cashBefore = cashOf(103);
        List<Map<String, Object>> holdingsBefore = holdings();
        expect(HttpStatus.CONFLICT, "部分成功需要多笔明细", () -> decisions.decide(id, "trader", Scenario.PARTIAL, null));
        verify(gateway, never()).submitOrder(any());
        verify(gateway, never()).queryExecutionResult(any());
        assertEquals("PENDING", status(id));
        assertEquals("PENDING", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals(0, count("settlement"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(0, cashBefore.compareTo(cashOf(103)));
        assertEquals(List.of("CREATE"), db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));

        // 驳回不调用网关，仍可在同一待处理单上进行。
        assertEquals("REJECTED", decisions.decide(id, "trader", null, "单明细不模拟部分成功"));
        verify(gateway, never()).submitOrder(any());
        assertEquals("REJECTED", status(id));
        assertEquals(List.of("CREATE", "REJECTED"), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
        assertEquals(0, count("settlement"));
    }

    @Test
    void t07_suspendedFundIsRejectedBeforeGatewayButRejectProceedsWithoutGateway() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T07-MOCK-PAUSED", 102, "t07-mock-paused-key",
                "暂停验证", List.of(subscribe("F01", "1000.00")))).orderId();
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F01'");
        expect(HttpStatus.CONFLICT, "不可申购", () -> decisions.decide(id, "trader", Scenario.SUCCESS, null));
        verify(gateway, never()).submitOrder(any());
        assertEquals("PENDING", status(id));
        assertEquals(0, count("settlement"));
        assertEquals("REJECTED", decisions.decide(id, "trader", null, "暂停时允许驳回"));
        verify(gateway, never()).submitOrder(any());
        assertEquals("REJECTED", status(id));
        assertEquals(0, count("settlement"));
        assertEquals(List.of("CREATE", "REJECTED"), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
    }

    @Test
    void t09_invalidReceiptsRollbackAllThenCompleteOutOfOrderReceiptPostsCorrectly() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T09-RECEIPTS", 104, "t09-receipts-key",
                null, List.of(convert("F02", "F01", "3500.00"), convert("F02", "F05", "1000.00")))).orderId();
        long otherOrder = commands.createOrder(request(OrderSourceType.OPEN, "T09-OTHER", 103, "t09-other-key",
                null, List.of(subscribe("F01", "100.00")))).orderId();
        List<DbItem> items = db.query("SELECT id,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id",
                (rs, row) -> new DbItem(rs.getLong("id"), rs.getString("target_code"), rs.getBigDecimal("amount")), id);
        assertEquals(2, items.size());
        long otherItem = db.queryForObject("SELECT id FROM trade_item WHERE order_id=?", Long.class, otherOrder);
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();

        List<ReceiptCase> invalid = List.of(
                new ReceiptCase("missing", List.of(ok("E-MISS-1", items.get(0))), "不完整"),
                new ReceiptCase("duplicate-item", List.of(ok("E-DUP-ITEM-1", items.get(0)), ok("E-DUP-ITEM-2", items.get(0))), "同一交割明细"),
                new ReceiptCase("duplicate-execution", List.of(ok("E-DUP-EXEC", items.get(0)), ok("E-DUP-EXEC", items.get(1))), "同一执行编号"),
                new ReceiptCase("cross-order", List.of(ok("E-CROSS-1", items.get(0)),
                        new Execution("E-CROSS-2", otherItem, true, new BigDecimal("100.00"), null)), "不属于该交易单"),
                new ReceiptCase("wrong-success-amount", List.of(okWithAmount("E-AMOUNT", items.get(0), items.get(0).amount().add(new BigDecimal("0.01"))),
                        ok("E-AMOUNT-2", items.get(1))), "执行金额不符"),
                new ReceiptCase("failed-nonzero", List.of(new Execution("E-FAIL-AMT", items.get(0).id(), false, new BigDecimal("1.00"), "失败"),
                        ok("E-FAIL-AMT-2", items.get(1))), "失败回执执行金额应为零"),
                new ReceiptCase("failed-without-reason", List.of(new Execution("E-NO-REASON", items.get(0).id(), false, BigDecimal.ZERO.setScale(2), "   "),
                        ok("E-NO-REASON-2", items.get(1))), "失败回执需提供原因")
        );
        for (ReceiptCase receiptCase : invalid) {
            when(gateway.queryExecutionResult(any())).thenReturn(receiptCase.results());
            ResponseStatusException error = expect(HttpStatus.CONFLICT, receiptCase.reason(), () -> decisions.decide(id, "trader", Scenario.SUCCESS, null));
            assertTrue(error.getReason().contains(receiptCase.reason()));
            assertEquals("PENDING", status(id), receiptCase.name() + " must keep order pending");
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='PENDING'", Integer.class, id));
            assertEquals(0, count("settlement"), receiptCase.name() + " must roll back every settlement");
            assertEquals(holdingsBefore, holdings(), receiptCase.name() + " must not move holdings");
            assertEquals(cashBefore, cash(), receiptCase.name() + " must not move cash");
            assertEquals(List.of("CREATE"), db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
        }
        // 前面的非法回执均已调用过网关但未写库；下面返回乱序的完整合法回报，按 itemId 正确归属。
        when(gateway.queryExecutionResult(any())).thenReturn(List.of(ok("E-OK-SECOND", items.get(1)), ok("E-OK-FIRST", items.get(0))));
        assertEquals("SUCCESS", decisions.decide(id, "trader", Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='SUCCESS'", Integer.class, id));
        List<Map<String, Object>> settled = db.queryForList("""
                SELECT s.execution_id,s.item_id,s.outcome,s.executed,s.reason,i.target_code
                FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=? ORDER BY i.id
                """, id);
        assertEquals(2, settled.size());
        assertEquals(items.get(0).id(), ((Number) settled.getFirst().get("item_id")).longValue());
        assertEquals("F01", settled.getFirst().get("target_code"));
        assertEquals("E-OK-FIRST", settled.getFirst().get("execution_id"));
        assertEquals("SUCCESS", settled.getFirst().get("outcome"));
        assertEquals(0, items.get(0).amount().compareTo((BigDecimal) settled.getFirst().get("executed")));
        assertEquals(items.get(1).id(), ((Number) settled.get(1).get("item_id")).longValue());
        assertEquals("F05", settled.get(1).get("target_code"));
        assertEquals("E-OK-SECOND", settled.get(1).get("execution_id"));
        assertEquals(0, items.get(1).amount().compareTo((BigDecimal) settled.get(1).get("executed")));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("3500.00", holding(104, "F02"));
        assertAmount("2000.00", holding(104, "F05"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(104)));
        // 同账户不能有其他待处理单的规则不适用于此处的其他账户103；103仍保持初始待处理。
        assertEquals("PENDING", status(otherOrder));
        assertEquals(List.of("CREATE", "SUCCESS"), db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
        assertEquals(List.of("CREATE"), db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, otherOrder));
        verify(gateway, times(invalid.size() + 1)).submitOrder(any());
    }

    @Test
    void t10_failureAfterFirstSuccessfulLegRollsBackEverythingAndRetrySucceeds() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T10-ROLLBACK", 104, "t10-rollback-key",
                null, List.of(convert("F02", "F01", "3500.00"), convert("F02", "F05", "1000.00")))).orderId();
        List<DbItem> items = db.query("SELECT id,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id",
                (rs, row) -> new DbItem(rs.getLong("id"), rs.getString("target_code"), rs.getBigDecimal("amount")), id);
        when(gateway.queryExecutionResult(any())).thenReturn(List.of(ok("E-T10-1", items.get(0)), ok("E-T10-2", items.get(1))));
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        AtomicInteger transferCalls = new AtomicInteger();
        doAnswer(invocation -> {
            if (transferCalls.incrementAndGet() == 2) {
                throw new IllegalStateException("T10 injected persistence failure after first successful leg");
            }
            return invocation.callRealMethod();
        }).when(positionsSpy).transfer(anyInt(), any(Leg.class));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> decisions.decide(id, "trader", Scenario.SUCCESS, null));
        assertEquals("T10 injected persistence failure after first successful leg", failure.getMessage());
        assertEquals(2, transferCalls.get(), "first leg transfer really happened before second failed");
        assertEquals("PENDING", status(id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='PENDING'", Integer.class, id));
        assertEquals(0, count("settlement"));
        assertEquals(0, count("correction_record"));
        assertEquals(holdingsBefore, holdings(), "first leg's in-transaction holding change must roll back");
        assertEquals(cashBefore, cash());
        assertEquals(1, count("operation_log"));
        assertEquals(List.of("CREATE"), db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));

        Mockito.reset(positionsSpy);
        assertEquals("SUCCESS", decisions.decide(id, "trader", Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='SUCCESS'", Integer.class, id));
        assertEquals(2, count("settlement"));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("3500.00", holding(104, "F02"));
        assertAmount("2000.00", holding(104, "F05"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(104)));
        assertEquals(List.of("CREATE", "SUCCESS"), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
        verify(gateway, times(2)).submitOrder(any());
    }

    private static Execution ok(String executionId, DbItem item) {
        return okWithAmount(executionId, item, item.amount());
    }

    private static Execution okWithAmount(String executionId, DbItem item, BigDecimal amount) {
        return new Execution(executionId, item.id(), true, amount, null);
    }

    private String status(long id) {
        return db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id);
    }

    private List<Map<String, Object>> holdings() {
        return db.queryForList("SELECT account_id,fund_code,amount FROM holding ORDER BY account_id,fund_code");
    }

    private List<Map<String, Object>> cash() {
        return db.queryForList("SELECT id,cash FROM wealth_account ORDER BY id");
    }

    private BigDecimal cashOf(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?", BigDecimal.class, account);
    }

    private BigDecimal holding(int account, String fund) {
        List<BigDecimal> rows = db.queryForList("SELECT amount FROM holding WHERE account_id=? AND fund_code=?", BigDecimal.class, account, fund);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, "holding should exist");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private static ResponseStatusException expect(HttpStatus status, String reasonPart, Executable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, error.getStatusCode(), () -> "unexpected status reason=" + error.getReason());
        assertNotNull(error.getReason());
        assertTrue(error.getReason().contains(reasonPart),
                () -> "expected reason containing [" + reasonPart + "] but was [" + error.getReason() + "]");
        return error;
    }

    private record DbItem(long id, String targetCode, BigDecimal amount) {
    }

    private record ReceiptCase(String name, List<Execution> results, String reason) {
    }
}
