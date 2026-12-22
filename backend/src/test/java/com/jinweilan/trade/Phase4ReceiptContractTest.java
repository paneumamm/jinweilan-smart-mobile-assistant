package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.integration.trading.TradingGateway.Execution;
import com.jinweilan.trade.integration.trading.TradingGateway.Instruction;
import com.jinweilan.trade.integration.trading.TradingGateway.Scenario;
import com.jinweilan.trade.modules.correction.CorrectionQueries;
import com.jinweilan.trade.modules.correction.CorrectionStatus;
import com.jinweilan.trade.modules.correction.Corrections;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.settlement.Decisions;
import com.jinweilan.trade.modules.settlement.SettlementReceipts;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 隔离 MySQL 中的回执契约与事务证据。测试方法不使用外层测试事务，
 * 使服务自身的 ROLLBACK 可以被查询验证；每个方法前后清理教学数据。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL",
        matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Sql(scripts = {"/phase4/cleanup.sql", "/demo.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(scripts = "/phase4/cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class Phase4ReceiptContractTest {
    @Autowired Orders orders;
    @Autowired TradingGateway gateway;
    @Autowired SettlementReceipts receipts;
    @Autowired Decisions decisions;
    @Autowired Corrections corrections;
    @Autowired CorrectionQueries correctionQueries;
    @Autowired JdbcTemplate db;

    /** 通过真实 TeachingGateway 提交并查询模拟后台回执。 */
    private List<Execution> execute(long orderId, Scenario scenario) {
        var reference = gateway.submitOrder(new Instruction(orderId, scenario));
        return gateway.queryExecutionResult(reference);
    }

    private long createOrder(int account, Leg... legs) {
        String plan = java.util.UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?, 'ACCOUNT', ?, 'advisor')",
                plan, account);
        return orders.create(account, plan, "REBALANCE", List.of(legs), "advisor");
    }

    private long orderCount(long order) {
        return db.queryForObject("SELECT COUNT(*) FROM settlement s JOIN trade_item i ON i.id=s.item_id "
                + "WHERE i.order_id=?", Long.class, order);
    }

    private String orderStatus(long order) {
        return db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, order);
    }

    private BigDecimal holding(int account, String fund) {
        var rows = db.queryForList("SELECT amount FROM holding WHERE account_id=? AND fund_code=?",
                BigDecimal.class, account, fund);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.getFirst();
    }

    private static void conflict(org.junit.jupiter.api.function.Executable call, String message) {
        var error = assertThrows(ResponseStatusException.class, call);
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertTrue(error.getReason() != null && error.getReason().contains(message),
                () -> "unexpected reason: " + error.getReason());
    }

    @Test
    void idempotentReplayAndRepeatedDecision() {
        long order = createOrder(104,
                new Leg("F01", "F05", new BigDecimal("1000.00")),
                new Leg("F02", "F05", new BigDecimal("2000.00")));
        var results = execute(order, Scenario.SUCCESS);

        assertEquals("SUCCESS", receipts.ingest(order, results, "trader"));
        assertEquals(2, orderCount(order));
        assertEquals("SUCCESS", orderStatus(order));
        assertEquals(0, holding(104, "F01").compareTo(new BigDecimal("0.00")));
        assertEquals(0, holding(104, "F02").compareTo(new BigDecimal("6000.00")));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));

        assertEquals("SUCCESS", receipts.ingest(order, results, "trader"));
        assertEquals(2, orderCount(order));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action='SUCCESS'",
                Long.class, order));

        conflict(() -> decisions.decide(order, "trader", Scenario.SUCCESS, null), "已处理");
        assertEquals(2, orderCount(order));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));
    }

    @Test
    void partialBatchRollsBackThenFullBatchSucceeds() {
        long order = createOrder(104,
                new Leg("F01", "F05", new BigDecimal("1000.00")),
                new Leg("F02", "F05", new BigDecimal("2000.00")));
        var results = execute(order, Scenario.SUCCESS);

        conflict(() -> receipts.ingest(order, List.of(results.getFirst()), "trader"), "回执不完整");
        assertEquals(0, orderCount(order));
        assertEquals("PENDING", orderStatus(order));
        assertEquals(0, holding(104, "F01").compareTo(new BigDecimal("1000.00")));
        assertEquals(0, holding(104, "F02").compareTo(new BigDecimal("8000.00")));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("1000.00")));

        assertEquals("SUCCESS", receipts.ingest(order, results, "trader"));
        assertEquals(2, orderCount(order));
        assertEquals("SUCCESS", orderStatus(order));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));
    }

    @Test
    void invalidAndConflictingReceiptsDoNotChangeSettlement() {
        long order = createOrder(104,
                new Leg("F01", "F05", new BigDecimal("1000.00")),
                new Leg("F02", "F05", new BigDecimal("2000.00")));
        var results = execute(order, Scenario.SUCCESS);
        var first = results.getFirst();
        var second = results.get(1);

        conflict(() -> receipts.ingest(order, List.of(
                new Execution("NEW-1", first.itemId(), true, new BigDecimal("999.00"), null)), "trader"), "金额不符");
        conflict(() -> receipts.ingest(order, List.of(
                new Execution("NEW-2", first.itemId(), false, BigDecimal.ONE, "暂停申购")), "trader"), "金额应为零");
        conflict(() -> receipts.ingest(order, List.of(
                new Execution("NEW-3", 999999L, true, new BigDecimal("1000.00"), null)), "trader"), "不属于");
        assertEquals(0, orderCount(order));
        assertEquals("PENDING", orderStatus(order));

        assertEquals("SUCCESS", receipts.ingest(order, results, "trader"));
        conflict(() -> receipts.ingest(order, List.of(
                new Execution(first.executionId(), first.itemId(), true, new BigDecimal("1000.00"), "changed")),
                "trader"), "内容冲突");
        conflict(() -> receipts.ingest(order, List.of(
                new Execution("NEW-4", first.itemId(), true, new BigDecimal("1000.00"), null),
                second), "trader"), "已有交割记录");
        assertEquals(2, orderCount(order));
        assertEquals("SUCCESS", orderStatus(order));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));
    }

    @Test
    void rejectedOrderStaysWithoutSettlement() {
        long order = createOrder(101, new Leg("F01", "F05", new BigDecimal("1000.00")));
        var results = execute(order, Scenario.SUCCESS);
        assertEquals("REJECTED", decisions.decide(order, "trader", null, "复核不通过"));

        conflict(() -> receipts.ingest(order, results, "trader"), "已驳回");
        assertEquals(0, orderCount(order));
        assertEquals("REJECTED", orderStatus(order));
        assertEquals(0, holding(101, "F01").compareTo(new BigDecimal("2000.00")));
    }

    @Test
    void partialOutcomeKeepsFailedLegForCorrection() {
        long order = createOrder(104,
                new Leg("F01", "F05", new BigDecimal("1000.00")),
                new Leg("F02", "F05", new BigDecimal("2000.00")));
        assertEquals("PARTIAL", decisions.decide(order, "trader", Scenario.PARTIAL, null));
        assertEquals(2, orderCount(order));
        assertEquals("PARTIAL", orderStatus(order));
        assertEquals(List.of("SUCCESS", "FAIL"), db.queryForList(
                "SELECT item_status FROM trade_item WHERE order_id=? ORDER BY id", String.class, order));
        var failed = db.queryForObject("SELECT s.id FROM settlement s JOIN trade_item i ON i.id=s.item_id "
                + "WHERE i.order_id=? AND s.outcome='FAIL'", Long.class, order);
        assertNotNull(failed);
    }

    @Test
    void repeatedFailureKeepsHistoryAndCanBeCorrectedAgain() {
        long order = createOrder(104,
                new Leg("F01", "F05", new BigDecimal("1000.00")),
                new Leg("F02", "F05", new BigDecimal("2000.00")));
        assertEquals("PARTIAL", decisions.decide(order, "trader", Scenario.PARTIAL, null));
        Long firstFailed = db.queryForObject("SELECT s.id FROM settlement s JOIN trade_item i ON i.id=s.item_id "
                + "WHERE i.order_id=? AND s.outcome='FAIL'", Long.class, order);
        assertNotNull(firstFailed);

        long retryOrder = corrections.resend(firstFailed, "F06", "advisor");
        assertEquals(firstFailed.toString(), db.queryForObject(
                "SELECT source_id FROM trade_order WHERE id=? AND source_type='CORRECTION'", String.class, retryOrder));
        assertEquals("FAIL", decisions.decide(retryOrder, "trader", Scenario.FAIL, null));
        assertEquals(CorrectionStatus.FAIL,
                correctionQueries.detail(firstFailed).status());
        conflict(() -> decisions.decide(retryOrder, "trader", Scenario.SUCCESS, null), "已处理");

        var unretried = correctionQueries.failed(104, null, "UNRETRIED", 1, 10);
        assertEquals(1, unretried.total());
        var secondFailed = unretried.items().getFirst();
        assertNotEquals(firstFailed, secondFailed.settlementId());
        assertEquals(retryOrder, secondFailed.orderId());
        assertEquals("F06", secondFailed.targetCode());
        assertEquals(2, correctionQueries.failed(104, null, "ALL", 1, 10).total());

        long secondRetry = corrections.resend(secondFailed.settlementId(), "F05", "advisor");
        assertEquals("SUCCESS", decisions.decide(secondRetry, "trader", Scenario.SUCCESS, null));
        assertEquals(2, correctionQueries.list(104, null, 1, 10).total());
        assertEquals(CorrectionStatus.SUCCESS,
                correctionQueries.detail(secondFailed.settlementId()).status());
        assertEquals(0, holding(104, "F06").compareTo(BigDecimal.ZERO));
        assertEquals(0, holding(104, "F02").compareTo(new BigDecimal("6000.00")));
        assertEquals(0, holding(104, "F05").compareTo(new BigDecimal("4000.00")));
        conflict(() -> corrections.resend(firstFailed, "F06", "advisor"), "已重发");
    }
}
