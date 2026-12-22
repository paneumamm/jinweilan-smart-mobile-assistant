package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.correction.Corrections;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderItemVO;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4 真实隔离 MySQL 决策状态验收（无测试级事务）：用真实同步模拟网关/TeachingGateway 观察提交后的
 * 主单、逐笔结果、交割、现金持仓与操作日志；每个终态测试独立清理+演示数据。异常回报/替身注入另见
 * Phase4ReceiptInjectionTest，不把替身结果说成真实网关集成。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase4DecisionIntegrationTest {
    @Autowired Plans plans;
    @Autowired TradeOrderCommandService commands;
    @Autowired Decisions decisions;
    @Autowired Corrections corrections;
    @Autowired TradeOrderQueryService queries;
    @Autowired JdbcTemplate db;

    @Test
    void t03_cashOpeningSuccessPostsEachLegOnceAndRejectsSecondDecision() {
        long id = plans.create("ACCOUNT", 103, UUID.randomUUID(), "advisor").getFirst();
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        assertEquals("SUCCESS", decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='SUCCESS'",
                Integer.class, id));
        List<Map<String, Object>> settlements = db.queryForList("""
                SELECT s.execution_id,s.outcome,s.executed,s.reason,i.target_code,i.amount AS item_amount
                FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=? ORDER BY i.id
                """, id);
        assertEquals(3, settlements.size());
        for (Map<String, Object> settlement : settlements) {
            assertEquals("SUCCESS", settlement.get("outcome"));
            assertEquals(0, ((BigDecimal) settlement.get("executed")).compareTo((BigDecimal) settlement.get("item_amount")));
            assertNull(settlement.get("reason"));
            assertTrue(((String) settlement.get("execution_id")).startsWith("SIM-"));
        }
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(103)));
        assertAmount("4500.00", holding(103, "F01"));
        assertAmount("3500.00", holding(103, "F02"));
        assertAmount("2000.00", holding(103, "F05"));
        // 只有现金建仓账户103变化；其他账户资产完全未动。
        for (Map<String, Object> before : cashBefore) {
            int account = ((Number) before.get("id")).intValue();
            if (account != 103) assertEquals(before.get("cash"), cashOf(account), "cash untouched account " + account);
        }
        assertEquals(holdingsBefore.size() + 3, holdings().size());
        assertActions(id, "CREATE", "SUCCESS");
        assertActors(id, "advisor", "trader");

        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id, "trader", null, "终态不可再次驳回"));
        assertEquals(1, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(3, count("settlement"));
        assertEquals(2, count("operation_log"));
        assertAmount("4500.00", holding(103, "F01"));
        assertAmount("3500.00", holding(103, "F02"));
        assertAmount("2000.00", holding(103, "F05"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(103)));
    }

    @Test
    void t03_conversionSuccessMovesOnlySourceAndTargetAmountsOnce() {
        long id = plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor").getFirst();
        BigDecimal f01Before = holding(101, "F01");
        BigDecimal f02Before = holding(101, "F02");
        BigDecimal f05Before = holding(101, "F05");
        BigDecimal cashBefore = cashOf(101);
        assertEquals("SUCCESS", decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id));
        assertAmount(f01Before.add(new BigDecimal("2500.00")).toPlainString(), holding(101, "F01"));
        assertAmount(f02Before.subtract(new BigDecimal("2500.00")).toPlainString(), holding(101, "F02"));
        assertAmount(f05Before.toPlainString(), holding(101, "F05"));
        assertEquals(0, cashBefore.compareTo(cashOf(101)));
        assertEquals(1, count("settlement"));
        Map<String, Object> settlement = db.queryForMap("SELECT s.execution_id,s.outcome,s.executed,s.reason FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?", id);
        assertEquals("SUCCESS", settlement.get("outcome"));
        assertAmount("2500.00", (BigDecimal) settlement.get("executed"));
        assertNull(settlement.get("reason"));
        assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertActions(id, "CREATE", "SUCCESS");

        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id, "trader", TradingGateway.Scenario.FAIL, null));
        assertEquals(1, count("settlement"));
        assertEquals(2, count("operation_log"));
        assertAmount(f01Before.add(new BigDecimal("2500.00")).toPlainString(), holding(101, "F01"));
        assertAmount(f02Before.subtract(new BigDecimal("2500.00")).toPlainString(), holding(101, "F02"));
    }

    @Test
    void t04_allFailKeepsAssetsThenCorrectionResendIsTraceableAndCannotRepeat() {
        long original = plans.create("ACCOUNT", 103, UUID.randomUUID(), "advisor").getFirst();
        List<Map<String, Object>> holdingsBefore = holdings();
        BigDecimal cashBefore = cashOf(103);
        assertEquals("FAIL", decisions.decide(original, "trader", TradingGateway.Scenario.FAIL, null));
        assertEquals("FAIL", status(original));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='FAIL'",
                Integer.class, original));
        List<Map<String, Object>> failed = db.queryForList("""
                SELECT s.id,s.execution_id,s.outcome,s.executed,s.reason,i.target_code
                FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=? ORDER BY i.id
                """, original);
        assertEquals(3, failed.size());
        for (Map<String, Object> row : failed) {
            assertEquals("FAIL", row.get("outcome"));
            assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) row.get("executed")));
            assertNotNull(row.get("reason"));
            assertFalse(((String) row.get("reason")).isBlank());
        }
        assertEquals(holdingsBefore, holdings());
        assertEquals(0, cashBefore.compareTo(cashOf(103)));
        assertActions(original, "CREATE", "FAIL");
        TradeOrderDetailVO failedDetail = queries.getOrderById(original);
        assertTrue(failedDetail.getItems().stream().allMatch(i -> i.getStatus().name().equals("FAIL")
                && i.getFailureReason() != null && !i.getFailureReason().isBlank()));

        long failedF05 = ((Number) failed.stream().filter(r -> "F05".equals(r.get("target_code"))).findFirst().orElseThrow().get("id")).longValue();
        List<Map<String, Object>> originalSettlements = db.queryForList("SELECT * FROM settlement ORDER BY id");
        long replacement = corrections.resend(failedF05, "F06", "advisor");
        Map<String, Object> created = db.queryForMap("SELECT * FROM trade_order WHERE id=?", replacement);
        assertEquals("PENDING", created.get("status"));
        assertEquals("CORRECTION", created.get("kind"));
        assertEquals("CORRECTION", created.get("source_type"));
        assertEquals(String.valueOf(failedF05), created.get("source_id"));
        assertEquals(103, ((Number) created.get("account_id")).intValue());
        assertAmount("2000.00", (BigDecimal) created.get("total_amount"));
        assertEquals("advisor", created.get("created_by"));
        Map<String, Object> newItem = db.queryForMap("SELECT * FROM trade_item WHERE order_id=?", replacement);
        assertNull(newItem.get("source_code"));
        assertEquals("F06", newItem.get("target_code"));
        assertEquals("SUBSCRIBE", newItem.get("trade_direction"));
        assertEquals("PENDING", newItem.get("item_status"));
        Map<String, Object> record = db.queryForMap("SELECT * FROM correction_record WHERE settlement_id=?", failedF05);
        assertEquals(replacement, ((Number) record.get("new_order_id")).longValue());
        assertEquals("advisor", record.get("advisor"));
        assertEquals("FAIL", status(original));
        assertEquals(originalSettlements, db.queryForList("SELECT * FROM settlement ORDER BY id"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(0, cashBefore.compareTo(cashOf(103)));
        assertActions(replacement, "CREATE");

        assertEquals("SUCCESS", decisions.decide(replacement, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("FAIL", status(original));
        assertEquals("SUCCESS", status(replacement));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?",
                Integer.class, original));
        assertEquals("SUCCESS", db.queryForObject("SELECT s.outcome FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?",
                String.class, replacement));
        assertAmount("8000.00", cashOf(103));
        assertNull(holding(103, "F05"));
        assertAmount("2000.00", holding(103, "F06"));
        assertActions(original, "CREATE", "FAIL");
        assertActions(replacement, "CREATE", "SUCCESS");
        expect(HttpStatus.CONFLICT, "重发", () -> corrections.resend(failedF05, "F06", "advisor"));
        assertEquals(1, count("correction_record"));
        assertEquals(2, count("trade_order"));
        assertEquals(4, count("settlement"));
    }

    @Test
    void t05_multiItemPartialPostsOnlySuccessfulLegAndKeepsFailureReason() {
        List<Long> portfolioOrders = plans.create("PORTFOLIO", 1, UUID.randomUUID(), "advisor");
        long id104 = portfolioOrders.get(1);
        BigDecimal f01Before = holding(104, "F01");
        BigDecimal f02Before = holding(104, "F02");
        BigDecimal f05Before = holding(104, "F05");
        BigDecimal cashBefore = cashOf(104);
        assertEquals("PARTIAL", decisions.decide(id104, "trader", TradingGateway.Scenario.PARTIAL, null));
        assertEquals("PARTIAL", status(id104));
        Map<String, Object> sibling = db.queryForMap("SELECT status FROM trade_order WHERE account_id=101");
        assertEquals("PENDING", sibling.get("status"));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("4500.00", holding(104, "F02"));
        assertAmount(f05Before.toPlainString(), holding(104, "F05"));
        assertEquals(0, cashBefore.compareTo(cashOf(104)));
        assertEquals(2, count("settlement"));
        List<Map<String, Object>> results = db.queryForList("""
                SELECT s.execution_id,s.outcome,s.executed,s.reason,i.target_code,i.item_status
                FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=? ORDER BY i.id
                """, id104);
        assertEquals("SUCCESS", results.get(0).get("outcome"));
        assertAmount("3500.00", (BigDecimal) results.get(0).get("executed"));
        assertNull(results.get(0).get("reason"));
        assertEquals("F01", results.get(0).get("target_code"));
        assertEquals("FAIL", results.get(1).get("outcome"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) results.get(1).get("executed")));
        assertNotNull(results.get(1).get("reason"));
        assertEquals("F05", results.get(1).get("target_code"));
        assertEquals("SUCCESS", results.get(0).get("item_status"));
        assertEquals("FAIL", results.get(1).get("item_status"));
        List<TradeOrderItemVO> detailItems = queries.getOrderById(id104).getItems();
        assertEquals("SUCCESS", detailItems.get(0).getStatus().name());
        assertNull(detailItems.get(0).getFailureReason());
        assertEquals("FAIL", detailItems.get(1).getStatus().name());
        assertNotNull(detailItems.get(1).getFailureReason());
        assertActions(id104, "CREATE", "PARTIAL");
        assertActions(portfolioOrders.get(0), "CREATE");

        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id104, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals(2, count("settlement"));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("4500.00", holding(104, "F02"));
        assertAmount(f05Before.toPlainString(), holding(104, "F05"));
        assertAmount(f01Before.add(new BigDecimal("3500.00")).toPlainString(), holding(104, "F01"));
        assertAmount(f02Before.subtract(new BigDecimal("3500.00")).toPlainString(), holding(104, "F02"));
    }

    @Test
    void t06_rejectOnePortfolioAccountKeepsRemarkSiblingAndRejectsRepeatedOperations() {
        List<Long> ids = plans.create("PORTFOLIO", 1, UUID.randomUUID(), "advisor");
        long id101 = ids.get(0);
        long id104 = ids.get(1);
        List<Map<String, Object>> assetsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        String reason = "  请核对调仓金额后重新提交  ";
        assertEquals("REJECTED", decisions.decide(id101, "trader", null, reason));
        assertEquals("REJECTED", status(id101));
        assertEquals("请核对调仓金额后重新提交", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id101));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='REJECTED'", Integer.class, id101));
        assertEquals(0, count("settlement"));
        assertEquals(assetsBefore, holdings());
        assertEquals(cashBefore, cash());
        assertEquals("PENDING", status(id104));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='PENDING'", Integer.class, id104));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id104));
        assertActions(id101, "CREATE", "REJECTED");
        assertActions(id104, "CREATE");

        // 原备注是订单创建事实，驳回原因独立保存；驳回不覆盖备注。
        String originalRemark = "原始备注-请勿覆盖";
        CreateTradeOrderItemRequest item = new CreateTradeOrderItemRequest("F01", null, com.jinweilan.trade.modules.order.enums.TradeDirection.SUBSCRIBE, new BigDecimal("500.00"));
        long withRemark = commands.createOrder(request(OrderSourceType.OPEN, "T06-REMARK", 102,
                "t06-remark-original", originalRemark, List.of(item))).orderId();
        String trimmed = "金额需要复核";
        assertEquals("REJECTED", decisions.decide(withRemark, "trader", null, "  " + trimmed + "  "));
        Map<String, Object> rejected = db.queryForMap("SELECT remark,rejection FROM trade_order WHERE id=?", withRemark);
        assertEquals(originalRemark, rejected.get("remark"));
        assertEquals(trimmed, rejected.get("rejection"));
        assertActions(withRemark, "CREATE", "REJECTED");

        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id101, "trader", TradingGateway.Scenario.SUCCESS, null));
        expect(HttpStatus.CONFLICT, "已处理", () -> decisions.decide(id101, "trader", null, "再次驳回不应覆盖"));
        assertEquals("REJECTED", status(id101));
        assertEquals("请核对调仓金额后重新提交", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id101));
        assertActions(id101, "CREATE", "REJECTED");
        assertEquals("REJECTED", status(withRemark));
        assertEquals(assetsBefore, holdings());
        assertEquals(cashBefore, cash());
        assertEquals("PENDING", status(id104));

        // 同一计划兄弟订单仍由交易员独立决策；已驳回单与资产保持原事实。
        assertEquals("SUCCESS", decisions.decide(id104, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id104));
        assertEquals("REJECTED", status(id101));
        assertActions(id104, "CREATE", "SUCCESS");
        assertActions(id101, "CREATE", "REJECTED");
        assertEquals(2, count("settlement"));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("3500.00", holding(104, "F02"));
        assertAmount("2000.00", holding(104, "F05"));
        assertEquals(3, count("trade_order"));
        assertEquals(6, count("operation_log"));
    }

    @Test
    void t07_timeoutRollsBackKeepsPendingAndSameOrderCanRetrySuccess() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T07-TIMEOUT", 103, "t07-timeout-key",
                null, List.of(subscribe("F01", "1000.00")))).orderId();
        BigDecimal cashBefore = cashOf(103);
        List<Map<String, Object>> holdingsBefore = holdings();
        expect(HttpStatus.CONFLICT, "模拟超时", () -> decisions.decide(id, "trader", TradingGateway.Scenario.TIMEOUT, null));
        assertEquals("PENDING", status(id));
        assertEquals("PENDING", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals(0, count("settlement"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(0, cashBefore.compareTo(cashOf(103)));
        assertActions(id, "CREATE");

        assertEquals("SUCCESS", decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("SUCCESS", status(id));
        assertEquals(1, count("settlement"));
        assertActions(id, "CREATE", "SUCCESS");
        assertAmount("9000.00", cashOf(103));
        assertAmount("1000.00", holding(103, "F01"));
    }

    @Test
    void t07_suspendedFundBlocksExecutionBeforeAnyWriteButRejectIsStillAllowed() {
        long id = commands.createOrder(request(OrderSourceType.OPEN, "T07-PAUSED", 102, "t07-paused-key",
                "暂停期间测试", List.of(subscribe("F01", "1000.00")))).orderId();
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F01'");
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        expect(HttpStatus.CONFLICT, "不可申购", () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("PENDING", status(id));
        assertEquals(1, count("operation_log"));
        assertEquals(0, count("settlement"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());
        assertActions(id, "CREATE");

        assertEquals("REJECTED", decisions.decide(id, "trader", null, "暂停期间改由交易员驳回"));
        assertEquals("REJECTED", status(id));
        assertEquals("暂停期间改由交易员驳回", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
        assertEquals("REJECTED", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals("暂停期间测试", db.queryForObject("SELECT remark FROM trade_order WHERE id=?", String.class, id));
        assertEquals(0, count("settlement"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());
        assertActions(id, "CREATE", "REJECTED");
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

    private void assertActions(long orderId, String... expected) {
        assertEquals(List.of(expected), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId));
    }

    private void assertActors(long orderId, String... expected) {
        assertEquals(List.of(expected), db.queryForList(
                "SELECT actor FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, "asset amount should exist");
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
}
