package com.jinweilan.trade;

import com.jinweilan.trade.modules.order.dto.CreateTradeOrderItemRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.TradeDirection;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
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
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class TradeOrderValidationTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired JdbcTemplate db;

    @Test
    void rejectsMissingBasicFieldsAndInvalidPageShape() {
        rejects(HttpStatus.BAD_REQUEST, "创建请求", () -> commands.createOrder(null));
        rejects(HttpStatus.BAD_REQUEST, "交易来源", () -> commands.createOrder(
                new CreateTradeOrderRequest(null, "SRC", 103, null, null, "k1", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "来源标识", () -> commands.createOrder(request(OrderSourceType.OPEN, " ", 103)));
        rejects(HttpStatus.BAD_REQUEST, "财富账户编号", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", null, null, null, "k1", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "财富账户编号", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 0)));
        rejects(HttpStatus.NOT_FOUND, "财富账户不存在", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 999)));
        rejects(HttpStatus.BAD_REQUEST, "组合编号", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, 0, null, "k1", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "组合与财富账户不匹配", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, 999, null, "k1", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "操作身份", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, null, null, "k1", List.of(sub("F01", "10.00")), " ")));
        rejects(HttpStatus.BAD_REQUEST, "幂等标识", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, null, null, "", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "字段长度", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, null, null, "k".repeat(65), List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "备注长度", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, null, "备".repeat(201), "k1", List.of(sub("F01", "10.00")), "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "明细不能为空", () -> commands.createOrder(
                new CreateTradeOrderRequest(OrderSourceType.OPEN, "SRC", 103, null, null, "k1", null, "advisor")));
        rejects(HttpStatus.BAD_REQUEST, "明细不能为空", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103, List.of())));
        List<CreateTradeOrderItemRequest> withNull = new ArrayList<>();
        withNull.add(null);
        rejects(HttpStatus.BAD_REQUEST, "明细不能为空", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103, withNull)));
        assertNoOrders();
    }

    @Test
    void rejectsInvalidDirectionAmountAndPrecision() {
        rejects(HttpStatus.BAD_REQUEST, "交易方向", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(new CreateTradeOrderItemRequest("F01", null, null, new BigDecimal("10.00"))))));
        rejects(HttpStatus.BAD_REQUEST, "现金申购不能填写来源基金", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(new CreateTradeOrderItemRequest("F01", "F02", TradeDirection.SUBSCRIBE, new BigDecimal("10.00"))))));
        rejects(HttpStatus.BAD_REQUEST, "必须填写来源基金", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(new CreateTradeOrderItemRequest("F01", null, TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        rejects(HttpStatus.BAD_REQUEST, "不能相同", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(new CreateTradeOrderItemRequest("F01", "F01", TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        rejects(HttpStatus.BAD_REQUEST, "交易金额不能为空", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(new CreateTradeOrderItemRequest("F01", null, TradeDirection.SUBSCRIBE, null)))));
        rejects(HttpStatus.BAD_REQUEST, "必须大于 0", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(sub("F01", "0.00")))));
        rejects(HttpStatus.BAD_REQUEST, "必须大于 0", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(sub("F01", "-1.00")))));
        rejects(HttpStatus.BAD_REQUEST, "两位小数", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(sub("F01", "10.001")))));
        rejects(HttpStatus.BAD_REQUEST, "超出允许范围", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(sub("F01", "1000000000000000000.00")))));
        rejects(HttpStatus.BAD_REQUEST, "目标基金代码不能为空", () -> commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103,
                List.of(sub(" ", "10.00")))));
        assertNoOrders();
    }

    @Test
    void rejectsUnknownInactiveSuspendedOrClosedFunds() {
        rejects(HttpStatus.NOT_FOUND, "基金不存在: F99", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(sub("F99", "10.00")))));
        rejects(HttpStatus.NOT_FOUND, "基金不存在: F98", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(new CreateTradeOrderItemRequest("F01", "F98",
                        TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        rejects(HttpStatus.CONFLICT, "基金已停用: F09", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(sub("F09", "10.00")))));
        rejects(HttpStatus.CONFLICT, "不可申购: F08", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(sub("F08", "10.00")))));
        rejects(HttpStatus.CONFLICT, "不可申购: F08", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(new CreateTradeOrderItemRequest("F08", "F01",
                        TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        rejects(HttpStatus.CONFLICT, "不可赎回: F07", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(new CreateTradeOrderItemRequest("F01", "F07",
                        TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        rejects(HttpStatus.CONFLICT, "来源基金已停用: F09", () -> commands.createOrder(
                request(OrderSourceType.OPEN, "SRC", 103, List.of(new CreateTradeOrderItemRequest("F01", "F09",
                        TradeDirection.CONVERT, new BigDecimal("10.00"))))));
        assertNoOrders();
    }

    @Test
    void rejectsInvalidOrMismatchedPlanSource() {
        String missing = UUID.randomUUID().toString();
        rejects(HttpStatus.NOT_FOUND, "调仓计划不存在", () -> commands.createOrder(
                request(OrderSourceType.PORTFOLIO_REBALANCE, missing, 103, List.of(sub("F01", "10.00")))));
        String accountPlan = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                accountPlan, "ACCOUNT", 103, "advisor");
        rejects(HttpStatus.CONFLICT, "不是组合调仓计划", () -> commands.createOrder(
                request(OrderSourceType.PORTFOLIO_REBALANCE, accountPlan, 103, List.of(sub("F01", "10.00")))));
        rejects(HttpStatus.BAD_REQUEST, "与财富账户不匹配", () -> commands.createOrder(
                request(OrderSourceType.ACCOUNT_REBALANCE, accountPlan, 101, List.of(sub("F01", "10.00")))));
        String portfolioPlan = UUID.randomUUID().toString();
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                portfolioPlan, "PORTFOLIO", 1, "advisor");
        rejects(HttpStatus.CONFLICT, "不是账户调仓计划", () -> commands.createOrder(
                request(OrderSourceType.ACCOUNT_REBALANCE, portfolioPlan, 101, List.of(sub("F01", "10.00")))));
        db.update("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (?,?,?,?)",
                UUID.randomUUID().toString(), "PORTFOLIO", 999, "advisor");
        String otherPortfolioPlan = db.queryForObject("SELECT id FROM rebalance_plan WHERE subject_id=999", String.class);
        rejects(HttpStatus.BAD_REQUEST, "不属于来源组合调仓计划的范围", () -> commands.createOrder(
                request(OrderSourceType.PORTFOLIO_REBALANCE, otherPortfolioPlan, 101, List.of(sub("F01", "10.00")))));
        rejects(HttpStatus.BAD_REQUEST, "失败交割单 ID", () -> commands.createOrder(
                request(OrderSourceType.CORRECTION, "abc", 103, List.of(sub("F01", "10.00")))));
        rejects(HttpStatus.NOT_FOUND, "来源交割单不存在", () -> commands.createOrder(
                request(OrderSourceType.CORRECTION, "999999", 103, List.of(sub("F01", "10.00")))));
        assertNoOrders();
    }

    @Test
    void directServiceCallerStillGetsDetailLimitValidation() {
        // 直接调用 Java Service 时同样执行注解之外的业务校验，不依赖 Controller。
        rejects(HttpStatus.BAD_REQUEST, "不能超过 200 条", () -> {
            List<CreateTradeOrderItemRequest> many = new ArrayList<>();
            for (int i = 0; i < 201; i++) {
                many.add(sub("F01", "1.00"));
            }
            return commands.createOrder(request(OrderSourceType.OPEN, "SRC", 103, many));
        });
        assertNoOrders();
    }

    private void assertNoOrders() {
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_item", Integer.class));
    }

    private static CreateTradeOrderRequest request(OrderSourceType type, String sourceId, int accountId) {
        return request(type, sourceId, accountId, List.of(sub("F01", "10.00")));
    }

    private static CreateTradeOrderRequest request(OrderSourceType type, String sourceId, int accountId,
                                                   List<CreateTradeOrderItemRequest> items) {
        return new CreateTradeOrderRequest(type, sourceId, accountId, null, null, "idem-" + UUID.randomUUID(), items, "advisor");
    }

    private static CreateTradeOrderItemRequest sub(String fundCode, String amount) {
        return new CreateTradeOrderItemRequest(fundCode, null, TradeDirection.SUBSCRIBE, new BigDecimal(amount));
    }

    private static void rejects(HttpStatus expected, String reasonPart, Supplier<TradeOrderCreatedResult> call) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, call::get);
        assertEquals(expected, error.getStatusCode(), () -> "unexpected status, reason=" + error.getReason());
        assertNotNull(error.getReason());
        assertTrue(error.getReason().contains(reasonPart),
                () -> "expected reason containing [" + reasonPart + "] but was [" + error.getReason() + "]");
    }
}
