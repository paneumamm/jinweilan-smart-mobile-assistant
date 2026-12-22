package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TeachingGateway;
import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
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
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

/**
 * PR #4 复审条件：同一账户的执行/驳回并发只产生一个合法终态；网关为计数包装的真实 TeachingGateway，
 * 每次操作独立线程、独立数据库连接/事务，核对调用次数、终态日志、交割和资产没有重复。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TradeOrderDecisionConcurrencyTest.GatewayConfig.class)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class TradeOrderDecisionConcurrencyTest {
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
    @Autowired JdbcTemplate db;
    @Autowired CountingGateway countingGateway;

    @BeforeEach
    void resetCounter() {
        countingGateway.reset();
    }

    @Test
    void concurrentSuccessDecisionsOnlyOneCallsGatewayAndPostsOnce() throws Exception {
        long id = open(103, "1000.00").orderId();
        List<Object> outcomes = runTogether(
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null),
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals(1, outcomes.stream().filter("SUCCESS"::equals).count(), "one effective terminal decision: " + describe(outcomes));
        ResponseStatusException loser = outcomes.stream().filter(ResponseStatusException.class::isInstance)
                .map(ResponseStatusException.class::cast).findFirst().orElseThrow();
        assertEquals(HttpStatus.CONFLICT, loser.getStatusCode());
        assertEquals(1, countingGateway.submissions.get(), "gateway submit only once");
        assertEquals(1, countingGateway.queries.get(), "gateway result only queried by winner");
        assertEquals("SUCCESS", status(id));
        assertEquals("SUCCESS", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals(1, count("settlement"));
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
    void concurrentSubmitAndRejectOnlyOneWinsWithNoDuplicateEffect() throws Exception {
        long id = open(103, "1000.00").orderId();
        List<Object> outcomes = runTogether(
                () -> decisions.decide(id, "trader", TradingGateway.Scenario.SUCCESS, null),
                () -> decisions.decide(id, "trader", null, "并发驳回原因"));
        List<String> winners = outcomes.stream().filter(String.class::isInstance).map(String.class::cast).toList();
        List<ResponseStatusException> conflicts = outcomes.stream().filter(ResponseStatusException.class::isInstance)
                .map(ResponseStatusException.class::cast).toList();
        assertEquals(1, winners.size(), "exactly one valid terminal decision: " + describe(outcomes));
        assertEquals(1, conflicts.size());
        assertEquals(HttpStatus.CONFLICT, conflicts.getFirst().getStatusCode());
        String winner = winners.getFirst();
        assertTrue(winner.equals("SUCCESS") || winner.equals("REJECTED"));
        assertEquals(winner, status(id));
        assertEquals(List.of("CREATE", winner), actions(id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action IN ('SUCCESS','FAIL','PARTIAL','REJECTED')",
                Integer.class, id));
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
            assertEquals("并发驳回原因", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
            assertAmount("10000.00", cashOf(103));
            assertNull(holding(103, "F01"));
        }
    }

    @Test
    void decisionsOnDifferentAccountsCompleteIndependentlyAndPostOwnAssets() throws Exception {
        long cashOrder = open(103, "1000.00").orderId();
        long conversionOrder = commands.createOrder(request(OrderSourceType.OPEN, "PR4-OTHER-ACCOUNT", 102,
                "pr4-other-account-key", null, List.of(convert("F02", "F01", "1000.00")))).orderId();
        List<Object> outcomes = runTogether(
                () -> decisions.decide(cashOrder, "trader", TradingGateway.Scenario.SUCCESS, null),
                () -> decisions.decide(conversionOrder, "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals(List.of("SUCCESS", "SUCCESS"), outcomes, "different account locks should not serialize/fail each other");
        assertEquals(2, countingGateway.submissions.get());
        assertEquals(2, countingGateway.queries.get());
        assertEquals("SUCCESS", status(cashOrder));
        assertEquals("SUCCESS", status(conversionOrder));
        assertEquals(2, count("settlement"));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(cashOrder));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(conversionOrder));
        assertAmount("9000.00", cashOf(103));
        assertAmount("1000.00", holding(103, "F01"));
        assertAmount("1000.00", holding(102, "F01"));
        assertAmount("4000.00", holding(102, "F02"));
        assertAmount("5000.00", holding(102, "F03"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(102)));
    }

    private TradeOrderCreatedResult open(int account, String amount) {
        return commands.createOrder(request(OrderSourceType.OPEN, "PR4-OPEN-" + account + "-" + UUID.randomUUID(), account,
                "pr4-open-" + UUID.randomUUID(), null, List.of(subscribe("F01", amount))));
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

    private List<Object> runTogether(Callable<?> first, Callable<?> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> a = pool.submit(wrapped(ready, go, first));
            Future<Object> b = pool.submit(wrapped(ready, go, second));
            assertTrue(ready.await(10, TimeUnit.SECONDS), "both workers should be ready");
            go.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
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
            if (outcome instanceof ResponseStatusException e) result.add("冲突: " + e.getReason());
            else result.add(String.valueOf(outcome));
        }
        return result;
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, "asset amount should exist");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }
}
