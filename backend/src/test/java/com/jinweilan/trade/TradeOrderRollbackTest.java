package com.jinweilan.trade;

import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import com.jinweilan.trade.modules.order.entity.TradeOrderItem;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderWriter;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import java.util.AbstractList;
import java.util.List;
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
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

/**
 * 不使用测试级事务，让公共服务开启并提交/回滚自己的真实 MySQL 事务。
 * 第二个明细写入时由 Mapper spy 注入一次异常，用于验证主表、第一条明细和日志一起回滚。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class TradeOrderRollbackTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired JdbcTemplate db;
    @MockitoSpyBean TradeOrderWriter writerSpy;

    @Test
    void secondDetailFailureRollsBackHeaderFirstDetailAndAuditThenRetrySucceeds() {
        CreateTradeOrderRequest request = request(OrderSourceType.OPEN, "ROLLBACK-SRC", 103, "rollback-key",
                "回滚验证", List.of(subscribe("F01", "100.00"), subscribe("F02", "200.00")));
        doAnswer(invocation -> {
            List<TradeOrderItem> original = invocation.getArgument(1);
            // 第一条明细真实写入后，在迭代器取第二条时注入持久化异常；事务由公共服务统一回滚。
            List<TradeOrderItem> failingOnSecond = new AbstractList<>() {
                @Override
                public TradeOrderItem get(int index) {
                    if (index >= 1) {
                        throw new IllegalStateException("simulated second detail persistence failure");
                    }
                    return original.get(index);
                }

                @Override
                public int size() {
                    return original.size();
                }
            };
            invocation.getArguments()[1] = failingOnSecond;
            return invocation.callRealMethod();
        }).when(writerSpy).persist(any(TradeOrder.class), anyList());

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> commands.createOrder(request));
        assertEquals("simulated second detail persistence failure", failure.getMessage());
        assertEquals(0, count("trade_order"));
        assertEquals(0, count("trade_item"));
        assertEquals(0, count("operation_log"));
        assertEquals(0, count("settlement"));

        Mockito.reset(writerSpy);
        TradeOrderCreatedResult retried = commands.createOrder(request);
        assertFalse(retried.duplicate());
        assertEquals(OrderStatus.PENDING, retried.status());
        assertEquals(1, count("trade_order"));
        assertEquals(2, count("trade_item"));
        assertEquals(1, count("operation_log"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE idempotency_key='rollback-key'",
                Integer.class));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
