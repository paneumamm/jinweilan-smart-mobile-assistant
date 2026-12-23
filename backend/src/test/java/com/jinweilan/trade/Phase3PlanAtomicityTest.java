package com.jinweilan.trade;

import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.PlanAccountOrderRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.PlanScope;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import com.jinweilan.trade.modules.order.vo.PlanOrderBatchResult;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

/**
 * T05：同计划不同账户共用计划键。真实隔离库无测试级事务，确认真实事务里第一户已持久化后第二户失败时，
 * 计划、范围、所有订单/明细、CREATE 日志全部回滚；修正后同请求可重试且重放不新增。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase3PlanAtomicityTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired JdbcTemplate db;
    @MockitoSpyBean TradeOrderWriter writerSpy;

    @Test
    void secondAccountPersistenceFailureRollsBackWholePlanBatchThenRetrySucceeds() {
        UUID planKey = UUID.randomUUID();
        String planId = planKey.toString();
        CreatePlanOrdersRequest request = new CreatePlanOrdersRequest(PlanScope.PORTFOLIO, 1, "advisor", planKey, List.of(
                new PlanAccountOrderRequest(101, OrderKind.REBALANCE, List.of(convert("F02", "F01", "2500.00"))),
                new PlanAccountOrderRequest(104, OrderKind.REBALANCE,
                        List.of(convert("F02", "F01", "3500.00"), convert("F02", "F05", "1000.00")))));
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 2) {
                throw new IllegalStateException("simulated second account persistence failure");
            }
            return invocation.callRealMethod();
        }).when(writerSpy).persist(any(TradeOrder.class), anyList());

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> commands.createPlanOrders(request));
        assertEquals("simulated second account persistence failure", failure.getMessage());
        assertEquals(2, calls.get(), "first account really persisted before second account failed");
        assertAllEmpty();
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan WHERE id=?", Integer.class, planId));

        Mockito.reset(writerSpy);
        PlanOrderBatchResult retried = commands.createPlanOrders(request);
        assertFalse(retried.duplicate());
        assertEquals(planId, retried.planId());
        assertEquals(2, retried.orders().size());
        assertEquals(List.of(101, 104), db.queryForList("""
                SELECT o.account_id FROM trade_order o JOIN trade_item i ON i.order_id=o.id
                WHERE o.plan_id=? GROUP BY o.account_id ORDER BY o.account_id
                """, Integer.class, planId));
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE idempotency_key=?",
                Integer.class, planId));
        assertEquals(1, db.queryForObject("SELECT COUNT(DISTINCT idempotency_key) FROM trade_order",
                Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class));

        PlanOrderBatchResult replay = commands.createPlanOrders(request);
        assertTrue(replay.duplicate());
        assertEquals(retried.orderIds(), replay.orderIds());
        assertTrue(replay.orders().stream().allMatch(o -> o.duplicate()));
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));
    }

    private void assertAllEmpty() {
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("rebalance_plan_account"));
        assertEquals(0, count("trade_order"));
        assertEquals(0, count("trade_item"));
        assertEquals(0, count("operation_log"));
        assertEquals(0, count("settlement"));
        assertEquals(0, count("correction_record"));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
