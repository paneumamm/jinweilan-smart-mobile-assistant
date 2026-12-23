package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TeachingGateway;
import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;

/**
 * T08 使用真实隔离 MySQL、独立连接/线程与同步屏障：网关为计数包装的真实 TeachingGateway（非 mock 回报）；
 * 并发两次下单、下单与驳回、同账户制单与决策竞争，核对网关调用次数、单一终态、交割/资产/日志无重复。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(Phase4ConcurrencyIntegrationTest.GatewayConfig.class)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase4ConcurrencyIntegrationTest {
    @TestConfiguration(proxyBeanMethods = false)
    static class GatewayConfig {
        @Bean
        @Primary
        CountingGateway countingGateway(JdbcTemplate db) {
            return new CountingGateway(new TeachingGateway(db));
        }
    }

    static final class CountingGateway implements TradingGateway {
        private final TradingGateway delegate;
        final AtomicInteger submissions = new AtomicInteger();
        final AtomicInteger queries = new AtomicInteger();

        CountingGateway(TradingGateway delegate) {
            this.delegate = delegate;
        }

        @Override
        public Receipt submitOrder(Instruction instruction) {
            submissions.incrementAndGet();
            return delegate.submitOrder(instruction);
        }

        @Override
        public List<Execution> queryExecutionResult(Receipt reference) {
            queries.incrementAndGet();
            return delegate.queryExecutionResult(reference);
        }

        void reset() {
            submissions.set(0);
            queries.set(0);
        }
    }

    @Autowired Decisions decisions;
    @Autowired TradeOrderCommandService commands;
    @Autowired Plans plans;
    @Autowired JdbcTemplate db;
    @Autowired CountingGateway countingGateway;

    @BeforeEach
    void resetCounter() {
        countingGateway.reset();
    }

    @Test
    void t08_twoConcurrentSuccessSubmissionsOnlyOneCallsGatewayAndPostsOnce() throws Exception {
        long id = commands.createOrder(openSubscribe("T08-DOUBLE", 103, "1000.00", "t08-double-key")).orderId();
        List<Object> outcomes = runTogether(
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null),
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals(1, outcomes.stream().filter("SUCCESS"::equals).count(), "exactly one valid terminal decision: " + describe(outcomes));
        ResponseStatusException loser = outcomes.stream().filter(ResponseStatusException.class::isInstance)
                .map(ResponseStatusException.class::cast).findFirst().orElseThrow();
        assertEquals(HttpStatus.CONFLICT, loser.getStatusCode());
        assertTrue(loser.getReason().contains("已处理"));
        assertEquals(1, countingGateway.submissions.get(), "gateway submit must be called only by winner");
        assertEquals(1, countingGateway.queries.get());
        assertEquals("SUCCESS", status(id));
        assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals(1, count("settlement"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action='SUCCESS'", Integer.class, id));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(id));
        assertAmount("9000.00", cashOf(103));
        assertAmount("1000.00", holding(103, "F01"));
        assertThrows(ResponseStatusException.class, () -> decisions.decide(id, "trader", TradingGateway.Scenario.FAIL, null));
        assertEquals(1, countingGateway.submissions.get());
        assertEquals(1, count("settlement"));
        assertAmount("9000.00", cashOf(103));
        assertAmount("1000.00", holding(103, "F01"));
    }

    @Test
    void t08_concurrentSubmitAndRejectSameOrderLeavesOnlyOneWinnerWithNoDuplicateEffects() throws Exception {
        long id = commands.createOrder(openSubscribe("T08-REJECT-RACE", 103, "1000.00", "t08-reject-race-key")).orderId();
        List<Object> outcomes = runTogether(
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null),
                () -> decisions.decide(id, "trader", null, "  驳回与下单竞争  "));
        List<String> winners = outcomes.stream().filter(String.class::isInstance).map(String.class::cast).toList();
        List<ResponseStatusException> conflicts = outcomes.stream().filter(ResponseStatusException.class::isInstance)
                .map(ResponseStatusException.class::cast).toList();
        assertEquals(1, winners.size(), "exactly one winner: " + describe(outcomes));
        assertEquals(1, conflicts.size());
        assertEquals(HttpStatus.CONFLICT, conflicts.getFirst().getStatusCode());
        String winner = winners.getFirst();
        assertTrue(winner.equals("SUCCESS") || winner.equals("REJECTED"));
        assertEquals(winner, status(id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action IN ('SUCCESS','REJECTED','FAIL','PARTIAL')",
                Integer.class, id));
        assertEquals(List.of("CREATE", winner), actions(id));
        if ("SUCCESS".equals(winner)) {
            assertEquals(1, countingGateway.submissions.get());
            assertEquals(1, countingGateway.queries.get());
            assertEquals(1, count("settlement"));
            assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
            assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
            assertAmount("9000.00", cashOf(103));
            assertAmount("1000.00", holding(103, "F01"));
        } else {
            assertEquals(0, countingGateway.submissions.get(), "reject winner must not call gateway");
            assertEquals(0, countingGateway.queries.get());
            assertEquals(0, count("settlement"));
            assertEquals("REJECTED", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
            assertEquals("驳回与下单竞争", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
            assertAmount("10000.00", cashOf(103));
            assertNull(holding(103, "F01"));
        }
    }

    @Test
    void t08_createAndDecisionOnSameAccountSerializeWithoutDeadlockOrDuplicatePending() throws Exception {
        int createWinners = 0;
        for (int account : List.of(101, 102, 103, 104)) {
            long pendingId = plans.create("ACCOUNT", account, UUID.randomUUID(), "advisor").getFirst();
            String newKey = "t08-same-account-" + account + "-" + UUID.randomUUID();
            List<Object> outcomes = runTogether(
                    () -> decisions.decide(pendingId, "trader", TradingGateway.Scenario.SUCCESS, null),
                    () -> commands.createOrder(openSubscribe("T08-SAME-ACCOUNT", account, "100.00", newKey)));
            assertEquals("SUCCESS", outcomes.get(0), "decision on original pending should finish once: " + describe(outcomes));
            Object createOutcome = outcomes.get(1);
            boolean created;
            if (createOutcome instanceof TradeOrderCreatedResult result) {
                created = true;
                createWinners++;
                assertEquals("PENDING", result.status().name());
                assertFalse(result.duplicate());
            } else {
                created = false;
                ResponseStatusException rejected = assertInstanceOf(ResponseStatusException.class, createOutcome);
                assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
                assertTrue(rejected.getReason().contains("待处理交易单"));
            }
            assertEquals("SUCCESS", status(pendingId));
            int originalItems = db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=?", Integer.class, pendingId);
            assertTrue(originalItems >= 1);
            assertEquals(originalItems, db.queryForObject("SELECT COUNT(*) FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?",
                    Integer.class, pendingId));
            assertEquals(List.of("CREATE", "SUCCESS"), actions(pendingId));
            assertEquals(created ? 2 : 1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=?", Integer.class, account));
            int pending = db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=? AND status='PENDING'", Integer.class, account);
            assertEquals(created ? 1 : 0, pending, "at most one new pending, never two");
            if (created) {
                MapRow createdOrder = db.queryForObject("SELECT id,status,total_amount FROM trade_order WHERE account_id=? AND status='PENDING'",
                        (rs, row) -> new MapRow(rs.getLong("id"), rs.getString("status"), rs.getBigDecimal("total_amount")), account);
                assertEquals("PENDING", createdOrder.status());
                assertAmount("100.00", createdOrder.amount());
                assertEquals(List.of("CREATE"), actions(createdOrder.id()));
                assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, createdOrder.id()));
            }
        }
        assertEquals(4, countingGateway.submissions.get(), "four original decisions each called gateway exactly once");
        assertEquals(4, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE status='SUCCESS'", Integer.class));
        assertEquals(createWinners, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE status='PENDING'", Integer.class));
        assertEquals(4 + createWinners, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(8 + createWinners, db.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class));
    }

    private static CreateTradeOrderRequest openSubscribe(String sourceId, int account, String amount, String key) {
        return TradeOrderServiceTest.request(OrderSourceType.OPEN, sourceId, account, key, null, List.of(subscribe("F01", amount)));
    }

    private record MapRow(long id, String status, BigDecimal amount) {}

    private List<Object> runTogether(Callable<?> first, Callable<?> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> a = pool.submit(wrapped(ready, go, first));
            Future<Object> b = pool.submit(wrapped(ready, go, second));
            assertTrue(ready.await(10, TimeUnit.SECONDS), "both workers should be ready");
            go.countDown();
            return List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static Callable<Object> wrapped(CountDownLatch ready, CountDownLatch go, Callable<?> action) {
        return () -> {
            ready.countDown();
            if (!go.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("start gate timeout");
            try {
                return action.call();
            } catch (ResponseStatusException e) {
                return e;
            }
        };
    }

    private static List<String> describe(List<Object> outcomes) {
        List<String> result = new ArrayList<>();
        for (Object outcome : outcomes) {
            if (outcome instanceof ResponseStatusException e) result.add("409/冲突: " + e.getReason());
            else if (outcome instanceof TradeOrderCreatedResult r) result.add("created#" + r.orderId());
            else result.add(String.valueOf(outcome));
        }
        return result;
    }

    private String status(long id) {
        return db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id);
    }

    private List<String> actions(long orderId) {
        return db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId);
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
        assertNotNull(actual, "asset amount should exist");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }
}
