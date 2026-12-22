package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.correction.Corrections;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.List;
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
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

/**
 * P1 基金交易限制的真实隔离库验收。不使用测试级事务，让计划/创建/决策/差错各自开启并提交或回滚真实事务，
 * 这样才能断言失败后没有孤立的 rebalance_plan、交易单、操作日志、交割或错误的重发标记。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class FundTradeRestrictionIntegrationTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired Orders legacyOrders;
    @Autowired Plans plans;
    @Autowired Decisions decisions;
    @Autowired Corrections corrections;
    @Autowired JdbcTemplate db;

    @Test
    void account103CanSubscribeAndExecuteF07ButDirectAndAccountRebalanceCannotSellSuspendedF07() {
        TradeOrderCreatedResult created = commands.createOrder(request(OrderSourceType.OPEN, "F07-BUY-10000",
                103, "fix-f07-buy", "正常申购F07", List.of(subscribe("F07", "10000.00"))));
        assertEquals(OrderStatus.PENDING, created.status());
        assertEquals(0, new BigDecimal("10000.00").compareTo(created.totalAmount()));
        assertEquals("SUCCESS", decisions.decide(created.orderId(), "trader", TradingGateway.Scenario.SUCCESS, null));

        assertAmount("0.00", cash(103));
        assertAmount("10000.00", holding(103, "F07"));
        assertEquals("SUCCESS", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, created.orderId()));
        assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, created.orderId()));
        assertEquals(1, count("settlement"));
        long ordersBefore = count("trade_order");
        long itemsBefore = count("trade_item");
        long logsBefore = count("operation_log");
        assertEquals(1, ordersBefore);
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("rebalance_plan_account"));

        // F07 有效且可申购、但暂停赎回：直接转换为 F01 必须在制单阶段被拒绝，不产生新单或待处理单。
        expect(HttpStatus.CONFLICT, "不可赎回: F07", () -> commands.createOrder(request(OrderSourceType.OPEN,
                "F07-DIRECT-CONVERT", 103, "fix-f07-direct-convert", null, List.of(convert("F07", "F01", "100.00")))));
        assertAfterRejectedCreation(ordersBefore, itemsBefore, logsBefore);
        assertAmount("0.00", cash(103));
        assertAmount("10000.00", holding(103, "F07"));
        assertEquals(0, pendingCount(103));

        // 账户调仓会计算 F07 -> F01/F02/F05 的转换；共享校验拒绝来源 F07，整个计划事务回滚，无孤立计划。
        expect(HttpStatus.CONFLICT, "不可赎回: F07",
                () -> plans.create("ACCOUNT", 103, UUID.randomUUID(), "advisor"));
        assertAfterRejectedCreation(ordersBefore, itemsBefore, logsBefore);
        assertAmount("0.00", cash(103));
        assertAmount("10000.00", holding(103, "F07"));
        assertEquals(0, pendingCount(103));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("rebalance_plan_account"));
    }

    @Test
    void pausedSubscriptionInactiveFundAndBadMixedItemsRollBackDirectAndLegacyPlans() {
        // 新公共服务：F08 暂停申购、F09 停用均拒绝；多明细中第二条不合法也整笔不落库。
        expect(HttpStatus.CONFLICT, "不可申购: F08", () -> commands.createOrder(request(OrderSourceType.OPEN,
                "F08-SUB", 103, "fix-f08", null, List.of(subscribe("F08", "100.00")))));
        expect(HttpStatus.CONFLICT, "基金已停用: F09", () -> commands.createOrder(request(OrderSourceType.OPEN,
                "F09-SUB", 103, "fix-f09", null, List.of(subscribe("F09", "100.00")))));
        expect(HttpStatus.CONFLICT, "不可申购: F08", () -> commands.createOrder(request(OrderSourceType.OPEN,
                "MIXED-BAD", 103, "fix-mixed", null, List.of(subscribe("F01", "100.00"), subscribe("F08", "100.00")))));
        assertNoBusinessRows();

        // 旧 Orders.create 适配层与公共入口共用同一限制，覆盖目标暂停申购、停用与来源停用。
        expect(HttpStatus.CONFLICT, "不可申购: F08", () -> legacyOrders.create(103, null, "OPEN",
                List.of(new Leg(null, "F08", new BigDecimal("100.00"))), "advisor"));
        expect(HttpStatus.CONFLICT, "基金已停用: F09", () -> legacyOrders.create(103, null, "OPEN",
                List.of(new Leg(null, "F09", new BigDecimal("100.00"))), "advisor"));
        expect(HttpStatus.CONFLICT, "来源基金已停用: F09", () -> legacyOrders.create(103, null, "OPEN",
                List.of(new Leg("F09", "F01", new BigDecimal("100.00"))), "advisor"));
        assertNoBusinessRows();

        // 账户调仓目标含暂停申购的 F05；组合调仓中 101 的订单已写后被同批 104 的 F05 明细拒绝，整批回滚且无孤立计划。
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F05'");
        UUID accountKey = UUID.randomUUID();
        expect(HttpStatus.CONFLICT, "不可申购: F05", () -> plans.create("ACCOUNT", 102, accountKey, "advisor"));
        assertNoBusinessRows();
        assertAmount("5000.00", holding(102, "F03"));
        assertAmount("5000.00", holding(102, "F02"));

        UUID portfolioKey = UUID.randomUUID();
        expect(HttpStatus.CONFLICT, "不可申购: F05", () -> plans.create("PORTFOLIO", 1, portfolioKey, "advisor"));
        assertNoBusinessRows();
        assertAmount("10000.00", cash(103));
        assertAmount("1000.00", holding(104, "F01"));
        assertAmount("8000.00", holding(104, "F02"));
        assertAmount("5000.00", holding(102, "F03"));

        // 恢复为正常教学状态后，同一正常入口可以完成合法多账户制单；F01/F02/F05 均有效且可申赎。
        db.update("UPDATE fund SET subscription_status='OPEN' WHERE code='F05'");
        List<Long> ids = plans.create("PORTFOLIO", 1, portfolioKey, "advisor");
        assertEquals(2, ids.size());
        assertEquals(List.of(101, 104), db.queryForList(
                "SELECT account_id FROM rebalance_plan_account WHERE plan_id=? ORDER BY account_id", Integer.class, portfolioKey.toString()));
        assertEquals(ids, plans.create("PORTFOLIO", 1, portfolioKey, "advisor"));
        assertEquals(2, count("trade_order"));
        assertEquals(2, count("rebalance_plan_account"));
    }

    @Test
    void failedCorrectionForUnavailableReplacementLeavesSettlementUnmarkedAndCanRetryWhenRestored() {
        List<Long> ids = plans.create("PORTFOLIO", 1, UUID.randomUUID(), "advisor");
        assertEquals(2, ids.size());
        assertEquals("PARTIAL", decisions.decide(ids.get(1), "trader", TradingGateway.Scenario.PARTIAL, null));
        Long failed = db.queryForObject("SELECT id FROM settlement WHERE outcome='FAIL'", Long.class);
        assertNotNull(failed);
        assertEquals("F05", db.queryForObject("""
                SELECT i.target_code FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE s.id=?
                """, String.class, failed));
        long ordersBefore = count("trade_order");
        long itemsBefore = count("trade_item");
        long logsBefore = count("operation_log");
        assertAmount("1000.00", holding(104, "F05"));
        assertAmount("4500.00", holding(104, "F02"));
        assertAmount("4500.00", holding(104, "F01"));
        BigDecimal cashBefore = cash(104);

        // 同类替代 F06 被暂停申购：重发必须在创建阶段失败；原失败交割仍为 FAIL 且没有关联 correction_record/新单。
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F06'");
        expect(HttpStatus.CONFLICT, "不可申购: F06", () -> corrections.resend(failed, "F06", "advisor"));
        assertEquals(ordersBefore, count("trade_order"));
        assertEquals(itemsBefore, count("trade_item"));
        assertEquals(logsBefore, count("operation_log"));
        assertEquals(0, count("correction_record"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE kind='CORRECTION'", Integer.class));
        assertEquals("FAIL", db.queryForObject("SELECT outcome FROM settlement WHERE id=?", String.class, failed));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM correction_record WHERE settlement_id=?", Integer.class, failed));
        assertAmount("1000.00", holding(104, "F05"));
        assertAmount("4500.00", holding(104, "F02"));
        assertAmount("4500.00", holding(104, "F01"));
        assertEquals(0, cashBefore.compareTo(cash(104)));

        // 恢复 F06 后原失败交割仍可正常重发并成功执行，证明上次失败没有被错误标记为已处理。
        db.update("UPDATE fund SET subscription_status='OPEN' WHERE code='F06'");
        long resend = corrections.resend(failed, "F06", "advisor");
        assertEquals(ordersBefore + 1, count("trade_order"));
        assertEquals(failed, db.queryForObject("SELECT settlement_id FROM correction_record WHERE new_order_id=?", Long.class, resend));
        assertEquals("CORRECTION", db.queryForObject("SELECT source_type FROM trade_order WHERE id=?", String.class, resend));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, resend));
        assertEquals("SUCCESS", decisions.decide(resend, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertAmount("1000.00", holding(104, "F06"));
        assertAmount("3500.00", holding(104, "F02"));
        assertEquals("FAIL", db.queryForObject("SELECT outcome FROM settlement WHERE id=?", String.class, failed));
    }

    @Test
    void executionRechecksSubscriptionStatusAfterCreationAndKeepsOrderPending() {
        TradeOrderCreatedResult created = commands.createOrder(request(OrderSourceType.OPEN, "RECHECK-SUB", 103,
                "fix-recheck-sub", null, List.of(subscribe("F01", "1000.00"))));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, created.orderId()));
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F01'");

        expect(HttpStatus.CONFLICT, "不可申购: F01",
                () -> decisions.decide(created.orderId(), "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, created.orderId()));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, created.orderId()));
        assertEquals("PENDING", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, created.orderId()));
        assertEquals(0, count("settlement"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action='CREATE'", Integer.class, created.orderId()));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action<>'CREATE'", Integer.class, created.orderId()));
        assertAmount("10000.00", cash(103));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM holding WHERE account_id=103", Integer.class));

        db.update("UPDATE fund SET subscription_status='OPEN' WHERE code='F01'");
        assertEquals("SUCCESS", decisions.decide(created.orderId(), "trader", TradingGateway.Scenario.SUCCESS, null));
        assertAmount("9000.00", cash(103));
        assertAmount("1000.00", holding(103, "F01"));
        assertEquals(1, count("settlement"));
    }

    @Test
    void executionRechecksRedemptionStatusOfConversionSourceAfterPlanCreation() {
        List<Long> ids = plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor");
        assertEquals(1, ids.size());
        long order = ids.getFirst();
        assertEquals("REBALANCE", db.queryForObject("SELECT kind FROM trade_order WHERE id=?", String.class, order));
        assertAmount("2000.00", holding(101, "F01"));
        assertAmount("6000.00", holding(101, "F02"));
        assertAmount("2000.00", holding(101, "F05"));

        db.update("UPDATE fund SET redemption_status='SUSPENDED' WHERE code='F02'");
        expect(HttpStatus.CONFLICT, "不可赎回: F02", () -> decisions.decide(order, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, order));
        assertEquals("PENDING", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, order));
        assertEquals(0, count("settlement"));
        assertAmount("2000.00", holding(101, "F01"));
        assertAmount("6000.00", holding(101, "F02"));
        assertAmount("2000.00", holding(101, "F05"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action<>'CREATE'", Integer.class, order));

        db.update("UPDATE fund SET redemption_status='OPEN' WHERE code='F02'");
        assertEquals("SUCCESS", decisions.decide(order, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertAmount("4500.00", holding(101, "F01"));
        assertAmount("3500.00", holding(101, "F02"));
        assertAmount("2000.00", holding(101, "F05"));
        assertEquals(1, count("settlement"));
    }

    private void assertAfterRejectedCreation(long ordersBefore, long itemsBefore, long logsBefore) {
        assertEquals(ordersBefore, count("trade_order"));
        assertEquals(itemsBefore, count("trade_item"));
        assertEquals(logsBefore, count("operation_log"));
        assertEquals(1, count("settlement"));
    }

    private void assertNoBusinessRows() {
        assertEquals(0, count("trade_order"));
        assertEquals(0, count("trade_item"));
        assertEquals(0, count("operation_log"));
        assertEquals(0, count("settlement"));
        assertEquals(0, count("correction_record"));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("rebalance_plan_account"));
    }

    private int pendingCount(int account) {
        return db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=? AND status='PENDING'", Integer.class, account);
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private BigDecimal cash(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?", BigDecimal.class, account);
    }

    private BigDecimal holding(int account, String fund) {
        return db.queryForObject("SELECT amount FROM holding WHERE account_id=? AND fund_code=?", BigDecimal.class, account, fund);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, "amount row should exist");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private static ResponseStatusException expect(HttpStatus status, String reasonPart, Executable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, error.getStatusCode(), () -> "unexpected status, reason=" + error.getReason());
        assertNotNull(error.getReason());
        assertTrue(error.getReason().contains(reasonPart),
                () -> "expected reason containing [" + reasonPart + "] but was [" + error.getReason() + "]");
        return error;
    }
}
