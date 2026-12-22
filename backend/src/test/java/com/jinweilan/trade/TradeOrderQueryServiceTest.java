package com.jinweilan.trade;

import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class TradeOrderQueryServiceTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired TradeOrderQueryService queries;
    @Autowired JdbcTemplate db;

    @Test
    void getByIdAndByNoReturnFullDetailAndMissingIsNotFound() {
        Fixture f = seed();
        TradeOrderDetailVO byId = queries.getOrderById(f.ids.get(2));
        TradeOrderDetailVO byNo = queries.getOrderByNo(f.orders.get(2).getOrderNo());
        assertEquals(byId.getId(), byNo.getId());
        assertEquals(f.orders.get(2).getOrderNo(), byId.getOrderNo());
        assertEquals(OrderSourceType.ACCOUNT_REBALANCE, byId.getSourceType());
        assertEquals(f.accountPlan, byId.getSourceId());
        assertEquals("ACCOUNT_REBALANCE", byId.getSourceType().name());
        assertEquals(OrderStatus.PENDING, byId.getStatus());
        assertEquals(new BigDecimal("250.50"), byId.getTotalAmount());
        assertEquals(101, byId.getAccountId());
        assertEquals("模拟账户 A", byId.getAccountName());
        assertEquals(1, byId.getPortfolioId());
        assertEquals("均衡组合", byId.getPortfolioName());
        assertEquals("advisor", byId.getCreatedBy());
        assertNotNull(byId.getCreatedAt());
        assertNotNull(byId.getUpdatedAt());
        assertEquals(1, byId.getItems().size());
        assertEquals("F05", byId.getItems().getFirst().getFundCode());
        assertEquals("F02", byId.getItems().getFirst().getSourceFundCode());
        assertEquals(new BigDecimal("1.1520"), byId.getItems().getFirst().getReferenceNetValue());
        assertEquals("PENDING", byId.getItems().getFirst().getStatus().name());

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderById(999999L)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderByNo("TO-NOT-EXISTS")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderById(null)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderById(0L)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderByNo(" ")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> queries.getOrderByNo("X".repeat(33))).getStatusCode());
    }

    @Test
    void unfilteredQueryIsStableNewestFirstWithDefaultPaging() {
        Fixture f = seed();
        PageResult<TradeOrderListVO> page = queries.queryOrders(new TradeOrderQueryRequest());
        assertEquals(1, page.page());
        assertEquals(20, page.size());
        assertEquals(4, page.total());
        assertEquals(List.of(f.ids.get(3), f.ids.get(2), f.ids.get(1), f.ids.get(0)),
                page.items().stream().map(TradeOrderListVO::getId).toList());
        TradeOrderListVO latest = page.items().getFirst();
        assertEquals(f.orders.get(3).getOrderNo(), latest.getOrderNo());
        assertEquals(OrderSourceType.OPEN, latest.getSourceType());
        assertEquals("OPEN-SRC-OTHER", latest.getSourceId());
        assertEquals("模拟账户 B", latest.getAccountName());
        assertEquals(new BigDecimal("20.00"), latest.getTotalAmount());
        assertEquals(OrderStatus.PENDING, latest.getStatus());
        assertEquals("advisor", latest.getCreatedBy());
        assertNotNull(latest.getCreatedAt());
    }

    @Test
    void filtersByOrderNoSourceAccountPortfolioStatusAndTime() {
        Instant before = Instant.now().minusSeconds(2);
        Fixture f = seed();
        Instant after = Instant.now().plusSeconds(2);

        assertIds(List.of(f.ids.get(1)), q -> q.setOrderNo(f.orders.get(1).getOrderNo().substring(3)));
        assertIds(List.of(f.ids.get(3), f.ids.get(0)), q -> q.setSourceType(OrderSourceType.OPEN));
        assertIds(List.of(f.ids.get(1)), q -> q.setSourceType(OrderSourceType.PORTFOLIO_REBALANCE));
        assertIds(List.of(f.ids.get(2)), q -> q.setSourceType(OrderSourceType.ACCOUNT_REBALANCE));
        assertIds(List.of(f.ids.get(2)), q -> q.setSourceId(f.accountPlan));
        assertIds(List.of(f.ids.get(0)), q -> q.setSourceId("OPEN-SRC-001"));
        assertIds(List.of(f.ids.get(2)), q -> q.setAccountId(101));
        assertIds(List.of(f.ids.get(3), f.ids.get(2), f.ids.get(1), f.ids.get(0)), q -> q.setPortfolioId(1));
        assertIds(List.of(f.ids.get(3), f.ids.get(2), f.ids.get(1), f.ids.get(0)), q -> q.setStatus(OrderStatus.PENDING));
        assertIds(List.of(), q -> q.setStatus(OrderStatus.SUCCESS));
        assertIds(List.of(), q -> q.setAccountId(999));
        assertIds(List.of(f.ids.get(3), f.ids.get(2), f.ids.get(1), f.ids.get(0)), q -> {
            q.setCreatedFrom(before);
            q.setCreatedTo(after);
        });
        assertIds(List.of(), q -> q.setCreatedFrom(after));
        assertIds(List.of(), q -> q.setCreatedTo(before));
        assertIds(List.of(f.ids.get(1)), q -> {
            q.setAccountId(104);
            q.setStatus(OrderStatus.PENDING);
            q.setSourceType(OrderSourceType.PORTFOLIO_REBALANCE);
        });
    }

    @Test
    void paginationLimitsAndInvalidQueryInputs() {
        Fixture f = seed();
        PageResult<TradeOrderListVO> first = queries.queryOrders(page(1, 2));
        assertEquals(4, first.total());
        assertEquals(List.of(f.ids.get(3), f.ids.get(2)), first.items().stream().map(TradeOrderListVO::getId).toList());
        PageResult<TradeOrderListVO> second = queries.queryOrders(page(2, 2));
        assertEquals(4, second.total());
        assertEquals(List.of(f.ids.get(1), f.ids.get(0)), second.items().stream().map(TradeOrderListVO::getId).toList());
        PageResult<TradeOrderListVO> beyond = queries.queryOrders(page(3, 2));
        assertEquals(4, beyond.total());
        assertTrue(beyond.items().isEmpty());
        PageResult<TradeOrderListVO> tail = queries.queryOrders(page(2, 3));
        assertEquals(List.of(f.ids.get(0)), tail.items().stream().map(TradeOrderListVO::getId).toList());
        assertEquals(4, queries.queryOrders(page(1, 100)).items().size());
        assertEquals(100, queries.queryOrders(page(1, 100)).size());

        assertBad(q -> q.setPage(0));
        assertBad(q -> q.setPage(-1));
        assertBad(q -> q.setSize(0));
        assertBad(q -> q.setSize(101));
        assertBad(q -> q.setAccountId(0));
        assertBad(q -> q.setPortfolioId(-1));
        assertBad(q -> q.setOrderNo("X".repeat(33)));
        assertBad(q -> q.setSourceId("X".repeat(65)));
        assertBad(q -> {
            q.setCreatedFrom(Instant.parse("2026-12-22T00:00:00Z"));
            q.setCreatedTo(Instant.parse("2026-12-21T00:00:00Z"));
        });
    }

    private void assertBad(Consumer<TradeOrderQueryRequest> mutator) {
        TradeOrderQueryRequest q = new TradeOrderQueryRequest();
        mutator.accept(q);
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> queries.queryOrders(q));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    private void assertIds(List<Long> expected, Consumer<TradeOrderQueryRequest> mutator) {
        TradeOrderQueryRequest q = new TradeOrderQueryRequest();
        mutator.accept(q);
        PageResult<TradeOrderListVO> page = queries.queryOrders(q);
        assertEquals(expected, page.items().stream().map(TradeOrderListVO::getId).toList());
        assertEquals(expected.size(), page.total());
    }

    private static TradeOrderQueryRequest page(int page, int size) {
        TradeOrderQueryRequest q = new TradeOrderQueryRequest();
        q.setPage(page);
        q.setSize(size);
        return q;
    }

    private Fixture seed() {
        Fixture f = new Fixture();
        f.ids.add(commands.createOrder(request(OrderSourceType.OPEN, "OPEN-SRC-001", 103, "query-open-1",
                "建仓", List.of(subscribe("F01", "100.00")))).orderId());
        f.portfolioPlan = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                f.portfolioPlan, "PORTFOLIO", 1, "advisor");
        db.update("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (?,?)", f.portfolioPlan, 104);
        f.ids.add(commands.createOrder(request(OrderSourceType.PORTFOLIO_REBALANCE, f.portfolioPlan, 104,
                f.portfolioPlan, "组合调仓", List.of(subscribe("F01", "50.00")))).orderId());
        f.accountPlan = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                f.accountPlan, "ACCOUNT", 101, "advisor");
        db.update("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (?,?)", f.accountPlan, 101);
        f.ids.add(commands.createOrder(request(OrderSourceType.ACCOUNT_REBALANCE, f.accountPlan, 101,
                f.accountPlan, "账户调仓", List.of(convert("F02", "F05", "250.50")))).orderId());
        f.ids.add(commands.createOrder(request(OrderSourceType.OPEN, "OPEN-SRC-OTHER", 102, "query-open-2",
                null, List.of(subscribe("F02", "20.00")))).orderId());
        for (Long id : f.ids) {
            f.orders.add(queries.getOrderById(id));
        }
        return f;
    }

    private static final class Fixture {
        final List<Long> ids = new java.util.ArrayList<>();
        final List<TradeOrderDetailVO> orders = new java.util.ArrayList<>();
        String portfolioPlan;
        String accountPlan;
    }
}
