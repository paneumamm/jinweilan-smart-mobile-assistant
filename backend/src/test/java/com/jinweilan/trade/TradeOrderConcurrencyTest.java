package com.jinweilan.trade;

import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
 * 不使用测试级事务：多个线程经 Spring 代理各自开启真实 MySQL 事务并提交，
 * 用 CountDownLatch 同时放行，验证账户行锁下的重复/并发提交语义。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class TradeOrderConcurrencyTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired JdbcTemplate db;

    @Test
    void concurrentReplayWithSameKeyPersistsExactlyOneOrder() throws Exception {
        CreateTradeOrderRequest request = request(OrderSourceType.OPEN, "CONCURRENT-SAME", 103, "concurrent-key",
                "并发同键", List.of(subscribe("F01", "100.00")));
        List<Object> outcomes = runTogether(
                () -> commands.createOrder(request),
                () -> commands.createOrder(request));
        assertEquals(2, outcomes.size());
        assertTrue(outcomes.stream().allMatch(o -> o instanceof TradeOrderCreatedResult), "both calls should return original result: " + outcomes);
        List<TradeOrderCreatedResult> results = outcomes.stream().map(o -> (TradeOrderCreatedResult) o).toList();
        assertEquals(1, results.stream().filter(TradeOrderCreatedResult::duplicate).count());
        assertEquals(1, results.stream().filter(r -> !r.duplicate()).count());
        assertEquals(results.get(0).orderId(), results.get(1).orderId());
        assertEquals(1, count("trade_order"));
        assertEquals(1, count("trade_item"));
        assertEquals(1, count("operation_log"));
    }

    @Test
    void concurrentDifferentKeysOnSameAccountAllowOnlyOnePendingOrder() throws Exception {
        List<Object> outcomes = runTogether(
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-A", 103, "concurrent-key-a",
                        null, List.of(subscribe("F01", "100.00")))),
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-B", 103, "concurrent-key-b",
                        null, List.of(subscribe("F02", "100.00")))));
        List<TradeOrderCreatedResult> created = outcomes.stream().filter(o -> o instanceof TradeOrderCreatedResult)
                .map(o -> (TradeOrderCreatedResult) o).toList();
        List<ResponseStatusException> errors = outcomes.stream().filter(o -> o instanceof ResponseStatusException)
                .map(o -> (ResponseStatusException) o).toList();
        assertEquals(1, created.size(), "exactly one concurrent request succeeds: " + outcomes);
        assertEquals(1, errors.size(), "the other must be a business conflict: " + outcomes);
        assertEquals(HttpStatus.CONFLICT, errors.getFirst().getStatusCode());
        assertTrue(errors.getFirst().getReason().contains("有待处理交易单"));
        assertEquals(1, count("trade_order"));
        assertEquals(1, count("trade_item"));
        assertEquals(1, count("operation_log"));
    }

    @Test
    void concurrentSameKeyDifferentContentLeavesOneOrderAndOneConflict() throws Exception {
        List<Object> outcomes = runTogether(
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-CONTENT", 103, "same-key-two-payloads",
                        "内容A", List.of(subscribe("F01", "100.00")))),
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-CONTENT", 103, "same-key-two-payloads",
                        "内容A", List.of(subscribe("F01", "200.00")))));
        List<TradeOrderCreatedResult> created = outcomes.stream().filter(o -> o instanceof TradeOrderCreatedResult)
                .map(o -> (TradeOrderCreatedResult) o).toList();
        List<ResponseStatusException> errors = outcomes.stream().filter(o -> o instanceof ResponseStatusException)
                .map(o -> (ResponseStatusException) o).toList();
        assertEquals(1, created.size(), "exactly one payload wins: " + outcomes);
        assertEquals(1, errors.size(), "different payload on the same key must conflict: " + outcomes);
        assertFalse(created.getFirst().duplicate(), "winner is a fresh order, not a replay");
        assertEquals(HttpStatus.CONFLICT, errors.getFirst().getStatusCode());
        assertTrue(errors.getFirst().getReason().contains("幂等标识已用于不同的创建请求"));
        assertEquals(1, count("trade_order"));
        assertEquals(1, count("trade_item"));
        assertEquals(1, count("operation_log"));
        assertEquals(created.getFirst().orderId(), db.queryForObject("SELECT id FROM trade_order", Long.class));
        assertEquals(0, created.getFirst().totalAmount().compareTo(db.queryForObject(
                "SELECT total_amount FROM trade_order WHERE id=?", BigDecimal.class, created.getFirst().orderId())));
    }

    @Test
    void sameKeyForTwoAccountsCanBeCommittedConcurrently() throws Exception {
        List<Object> outcomes = runTogether(
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-MULTI", 103, "concurrent-plan-key",
                        null, List.of(subscribe("F01", "100.00")))),
                () -> commands.createOrder(request(OrderSourceType.OPEN, "CONCURRENT-MULTI", 102, "concurrent-plan-key",
                        null, List.of(subscribe("F02", "100.00")))));
        assertTrue(outcomes.stream().allMatch(o -> o instanceof TradeOrderCreatedResult), "both accounts should succeed: " + outcomes);
        List<TradeOrderCreatedResult> results = outcomes.stream().map(o -> (TradeOrderCreatedResult) o).toList();
        assertNotEquals(results.get(0).orderId(), results.get(1).orderId());
        assertEquals(2, count("trade_order"));
        assertEquals(2, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE idempotency_key='concurrent-plan-key'",
                Integer.class));
    }

    private List<Object> runTogether(Callable<?> first, Callable<?> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Object> wrappedFirst = () -> invokeWhenReleased(ready, go, first);
            Callable<Object> wrappedSecond = () -> invokeWhenReleased(ready, go, second);
            Future<Object> a = pool.submit(wrappedFirst);
            Future<Object> b = pool.submit(wrappedSecond);
            assertTrue(ready.await(10, TimeUnit.SECONDS), "both workers should be ready");
            go.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static Object invokeWhenReleased(CountDownLatch ready, CountDownLatch go, Callable<?> action) throws Exception {
        ready.countDown();
        if (!go.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("start gate timeout");
        }
        try {
            return action.call();
        } catch (ResponseStatusException e) {
            return e;
        }
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
