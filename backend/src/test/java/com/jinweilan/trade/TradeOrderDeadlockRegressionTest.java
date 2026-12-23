package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

/**
 * PR #4 阻塞问题回归：制单（账户→订单）与交易决策（原为订单→账户）并发时的死锁。
 * 使用独立数据库连接 L 持有账户101行锁；测试替身只用于观察线程到达 accounts.lock 的同步屏障，
 * 业务调用、网关、事务和数据库都是真实实现。@RepeatedTest 每个用例独立清理并连续运行5次。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class TradeOrderDeadlockRegressionTest {
    @Autowired Plans plans;
    @Autowired Decisions decisions;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate db;
    @MockitoSpyBean Accounts accountsSpy;
    CountDownLatch planAtAccountLock;
    CountDownLatch decisionAtAccountLock;

    @BeforeEach
    void observeAccountLockAttempts() {
        planAtAccountLock = new CountDownLatch(1);
        decisionAtAccountLock = new CountDownLatch(1);
        doAnswer(invocation -> {
            String thread = Thread.currentThread().getName();
            if (thread.startsWith("pr4-P-")) planAtAccountLock.countDown();
            if (thread.startsWith("pr4-T-")) decisionAtAccountLock.countDown();
            return invocation.callRealMethod();
        }).when(accountsSpy).lock(eq("ACCOUNT"), eq(101));
    }

    @RepeatedTest(value = 5, name = "{displayName} 第 {currentRepetition}/{totalRepetitions} 次")
    void planWaitsAccountFirstThenDecisionSucceedsAndNewPlanIsRejectedWithoutDeadlock() throws Exception {
        List<Long> original = plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor");
        assertEquals(1, original.size());
        long orderId = original.getFirst();
        assertTrue(orderId > 0);
        ExecutorService planner = executor("pr4-P-plan-first");
        ExecutorService trader = executor("pr4-T-plan-first");
        try (Connection lock = dataSource.getConnection()) {
            lock.setAutoCommit(false);
            try {
                lockAccount101(lock);
                Future<Object> planFuture = planner.submit(() -> outcome(
                        () -> plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor")));
                assertTrue(planAtAccountLock.await(5, TimeUnit.SECONDS), "new plan should reach accounts.lock");
                Thread.sleep(220);
                Future<Object> decisionFuture = trader.submit(() -> outcome(
                        () -> decisions.decide(orderId, "trader", TradingGateway.Scenario.SUCCESS, null)));
                assertTrue(decisionAtAccountLock.await(5, TimeUnit.SECONDS), "decision should reach accounts.lock");
                Thread.sleep(220);
                assertFalse(planFuture.isDone(), "P waits for L's account lock");
                assertFalse(decisionFuture.isDone(), "T waits for L's account lock");

                lock.rollback(); // 释放外部连接 L 的账户锁，让 P（先排队）与 T（后排队）竞争
                Object planOutcome = planFuture.get(12, TimeUnit.SECONDS);
                Object decisionOutcome = decisionFuture.get(12, TimeUnit.SECONDS);
                assertEquals("SUCCESS", decisionOutcome,
                        () -> "original order must execute once without deadlock. P=" + describe(planOutcome)
                                + ", T=" + describe(decisionOutcome));
                assertInstanceOf(ResponseStatusException.class, planOutcome, () -> "P should get business conflict, was " + describe(planOutcome));
                ResponseStatusException rejection = (ResponseStatusException) planOutcome;
                assertEquals(HttpStatus.CONFLICT, rejection.getStatusCode());
                assertEquals("账户 101 有待处理交易单", rejection.getReason());
                assertSingleSuccessfulExecution(orderId, "CREATE", "SUCCESS");
            } finally {
                try {
                    lock.rollback();
                } catch (Exception ignored) {
                    // 连接关闭时再释放；不掩盖主断言。
                }
            }
        } finally {
            planner.shutdownNow();
            trader.shutdownNow();
            assertTrue(planner.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(trader.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @RepeatedTest(value = 5, name = "{displayName} 第 {currentRepetition}/{totalRepetitions} 次")
    void decisionWaitsAccountFirstThenNewPlanReadsLatestHoldingsAndCreatesNothing() throws Exception {
        List<Long> original = plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor");
        assertEquals(1, original.size());
        long orderId = original.getFirst();
        ExecutorService planner = executor("pr4-P-decision-first");
        ExecutorService trader = executor("pr4-T-decision-first");
        try (Connection lock = dataSource.getConnection()) {
            lock.setAutoCommit(false);
            try {
                lockAccount101(lock);
                Future<Object> decisionFuture = trader.submit(() -> outcome(
                        () -> decisions.decide(orderId, "trader", TradingGateway.Scenario.SUCCESS, null)));
                assertTrue(decisionAtAccountLock.await(5, TimeUnit.SECONDS), "decision should reach accounts.lock");
                Thread.sleep(220);
                Future<Object> planFuture = planner.submit(() -> outcome(
                        () -> plans.create("ACCOUNT", 101, UUID.randomUUID(), "advisor")));
                assertTrue(planAtAccountLock.await(5, TimeUnit.SECONDS), "new plan should reach accounts.lock");
                Thread.sleep(220);
                assertFalse(decisionFuture.isDone(), "T waits for L's account lock");
                assertFalse(planFuture.isDone(), "P waits behind T for the same account lock");

                lock.rollback();
                Object decisionOutcome = decisionFuture.get(12, TimeUnit.SECONDS);
                Object planOutcome = planFuture.get(12, TimeUnit.SECONDS);
                assertEquals("SUCCESS", decisionOutcome,
                        () -> "original order should execute once. T=" + describe(decisionOutcome)
                                + ", P=" + describe(planOutcome));
                assertInstanceOf(ResponseStatusException.class, planOutcome, () -> "P should see latest holdings, was " + describe(planOutcome));
                ResponseStatusException noTrade = (ResponseStatusException) planOutcome;
                assertEquals(HttpStatus.CONFLICT, noTrade.getStatusCode());
                assertEquals("没有匹配且需要调整的账户", noTrade.getReason());
                assertSingleSuccessfulExecution(orderId, "CREATE", "SUCCESS");
            } finally {
                try {
                    lock.rollback();
                } catch (Exception ignored) {
                    // 连接关闭时释放。
                }
            }
        } finally {
            planner.shutdownNow();
            trader.shutdownNow();
            assertTrue(planner.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(trader.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static void lockAccount101(Connection connection) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT id FROM wealth_account WHERE id=101 FOR UPDATE")) {
            try (ResultSet rs = statement.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(101, rs.getInt(1));
            }
        }
    }

    /** 保留被调用服务的原始结果或异常供断言；不吞异常、不在生产代码重试。 */
    private static Object outcome(Callable<?> action) {
        try {
            return action.call();
        } catch (Exception e) {
            return e;
        }
    }

    private static ExecutorService executor(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    private void assertSingleSuccessfulExecution(long orderId, String... expectedActions) {
        assertEquals(1, count("rebalance_plan"));
        assertEquals(1, count("trade_order"));
        assertEquals(1, count("trade_item"));
        assertEquals(1, count("settlement"));
        assertEquals(2, count("operation_log"));
        assertEquals(0, count("correction_record"));
        assertEquals("SUCCESS", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, orderId));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, orderId));
        assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, orderId));
        var settlement = db.queryForMap("""
                SELECT s.execution_id,s.outcome,s.executed,s.reason FROM settlement s
                JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?
                """, orderId);
        assertTrue(((String) settlement.get("execution_id")).startsWith("SIM-"));
        assertEquals("SUCCESS", settlement.get("outcome"));
        assertEquals(0, new BigDecimal("2500.00").compareTo((BigDecimal) settlement.get("executed")));
        assertNull(settlement.get("reason"));
        assertEquals(List.of(expectedActions), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId));
        assertEquals(List.of("advisor", "trader"), db.queryForList(
                "SELECT actor FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId));
        assertEquals(0, new BigDecimal("4500.00").compareTo(holding(101, "F01")));
        assertEquals(0, new BigDecimal("3500.00").compareTo(holding(101, "F02")));
        assertEquals(0, new BigDecimal("2000.00").compareTo(holding(101, "F05")));
        assertNull(holding(101, "F03"));
        assertEquals(0, BigDecimal.ZERO.compareTo(db.queryForObject(
                "SELECT cash FROM wealth_account WHERE id=101", BigDecimal.class)));
    }

    private BigDecimal holding(int account, String fundCode) {
        List<BigDecimal> amounts = db.queryForList(
                "SELECT amount FROM holding WHERE account_id=? AND fund_code=?", BigDecimal.class, account, fundCode);
        return amounts.isEmpty() ? null : amounts.getFirst();
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static List<String> describe(Object outcome) {
        List<String> result = new ArrayList<>();
        if (outcome instanceof ResponseStatusException e) {
            result.add("HTTP/业务冲突 " + e.getStatusCode().value() + " " + e.getReason());
        } else if (outcome instanceof Throwable t) {
            result.add(t.getClass().getSimpleName() + ": " + t.getMessage());
        } else {
            result.add(String.valueOf(outcome));
        }
        return result;
    }
}
