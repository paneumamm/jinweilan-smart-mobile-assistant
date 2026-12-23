package com.jinweilan.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.integration.trading.TradingGateway.Instruction;
import com.jinweilan.trade.integration.trading.TradingGateway.Receipt;
import com.jinweilan.trade.integration.trading.TradingGateway.Scenario;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 成员 D · Phase 3：使用隔离测试数据，按已确认契约验证调仓接口、模拟回执、
 * 失败交割数据与异常校验。本测试不替代组合/账户调仓实现。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/demo.sql", "/phase3/receipt-fixtures.sql"})
class Phase3RebalanceContractTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired TradingGateway gateway;
    String advisor, trader;

    JsonNode call(String token, String path, Object body, int expected) throws Exception {
        MockHttpServletRequestBuilder req = body == null ? get("/api/" + path)
                : post("/api/" + path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        var result = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    JsonNode data(String token, String path, Object body, int expected) throws Exception {
        return call(token, path, body, expected).path("data");
    }

    String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?", name, name);
        return data(null, "login", Map.of("username", name, "password", password), 200).path("token").asText();
    }

    @BeforeEach
    void setup() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    long planOrder(String scope, int subject, UUID requestId) throws Exception {
        var result = data(advisor, "plans", Map.of("scope", scope, "subject", subject, "requestId", requestId), 200);
        assertEquals(1, result.size(), "夹具应只生成一张交易单");
        return result.get(0).asLong();
    }

    String decide(long orderId, String scenario) throws Exception {
        return data(trader, "orders/" + orderId + "/decision", Map.of("scenario", scenario), 200).asText();
    }

    static void assertMoney(String expected, Object actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) actual),
                "期望 " + expected + "，实际 " + actual);
    }

    BigDecimal holding(int account, String fund) {
        return db.queryForObject("SELECT amount FROM holding WHERE account_id=? AND fund_code=?",
                BigDecimal.class, account, fund);
    }

    BigDecimal cash(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?", BigDecimal.class, account);
    }

    BigDecimal total(int account) {
        BigDecimal holdings = db.queryForObject(
                "SELECT COALESCE(SUM(amount),0) FROM holding WHERE account_id=?", BigDecimal.class, account);
        return cash(account).add(holdings);
    }

    int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    @Test
    void simulatedReceiptsMatchConfirmedGatewayContract() throws Exception {
        long orderId = planOrder("ACCOUNT", 903, UUID.randomUUID());
        var rows = db.queryForList("SELECT id FROM trade_item WHERE order_id=? ORDER BY id", orderId);
        assertEquals(2, rows.size());
        long firstId = ((Number) rows.get(0).get("id")).longValue();
        long secondId = ((Number) rows.get(1).get("id")).longValue();

        Receipt receipt = gateway.submitOrder(new Instruction(orderId, Scenario.PARTIAL));
        assertEquals(orderId, receipt.orderId());
        assertEquals(Scenario.PARTIAL, receipt.scenario());

        List<TradingGateway.Execution> partial = gateway.queryExecutionResult(receipt);
        assertEquals(2, partial.size());
        assertEquals("SIM-" + firstId, partial.get(0).executionId());
        assertEquals(firstId, partial.get(0).itemId());
        assertTrue(partial.get(0).success());
        assertMoney("3500.00", partial.get(0).amount());
        assertNull(partial.get(0).reason());
        assertEquals("SIM-" + secondId, partial.get(1).executionId());
        assertEquals(secondId, partial.get(1).itemId());
        assertFalse(partial.get(1).success());
        assertMoney("0.00", partial.get(1).amount());
        assertEquals("模拟目标基金暂停申购", partial.get(1).reason());

        var success = gateway.queryExecutionResult(new Receipt(orderId, Scenario.SUCCESS));
        assertTrue(success.stream().allMatch(TradingGateway.Execution::success));
        var failed = gateway.queryExecutionResult(new Receipt(orderId, Scenario.FAIL));
        assertTrue(failed.stream().noneMatch(TradingGateway.Execution::success));
        assertTrue(failed.stream().allMatch(e -> e.amount().compareTo(BigDecimal.ZERO) == 0));
        assertTrue(failed.stream().allMatch(e -> "模拟目标基金暂停申购".equals(e.reason())));

        var error = assertThrows(ResponseStatusException.class,
                () -> gateway.submitOrder(new Instruction(orderId, Scenario.TIMEOUT)));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(0, count("""
                SELECT COUNT(*) FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?
                """, orderId));
    }

    @Test
    void accountOpeningUsesSmallCashAndRecordsCentReceipts() throws Exception {
        long orderId = planOrder("ACCOUNT", 901, UUID.randomUUID());
        assertEquals("OPEN", db.queryForObject("SELECT kind FROM trade_order WHERE id=?", String.class, orderId));
        var items = db.queryForList("""
                SELECT source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id
                """, orderId);
        assertEquals(2, items.size());
        assertNull(items.get(0).get("source_code"));
        assertEquals("F01", items.get(0).get("target_code"));
        assertMoney("0.50", items.get(0).get("amount"));
        assertNull(items.get(1).get("source_code"));
        assertEquals("F02", items.get(1).get("target_code"));
        assertMoney("0.51", items.get(1).get("amount"));

        assertEquals("SUCCESS", decide(orderId, "SUCCESS"));
        var receipts = db.queryForList("""
                SELECT s.item_id,s.execution_id,s.outcome,s.executed,s.reason,i.amount
                FROM settlement s JOIN trade_item i ON i.id=s.item_id
                WHERE i.order_id=? ORDER BY i.id
                """, orderId);
        assertEquals(2, receipts.size());
        for (var row : receipts) {
            assertEquals("SIM-" + ((Number) row.get("item_id")).longValue(), row.get("execution_id"));
            assertEquals("SUCCESS", row.get("outcome"));
            assertMoney(((BigDecimal) row.get("amount")).toPlainString(), row.get("executed"));
            assertNull(row.get("reason"));
        }
        assertMoney("0.50", holding(901, "F01"));
        assertMoney("0.51", holding(901, "F02"));
        assertMoney("0.00", cash(901));
        assertMoney("1.01", total(901));
        var page = data(advisor, "settlements?account=901&outcome=SUCCESS&page=1&size=10", null, 200);
        assertEquals(2, page.path("total").asInt());
    }

    @Test
    void portfolioPlanUsesOnlyCompleteFixtureAccountAndKeepsResidue() throws Exception {
        long orderId = planOrder("PORTFOLIO", 9, UUID.randomUUID());
        assertEquals(902, db.queryForObject("SELECT account_id FROM trade_order WHERE id=?", Integer.class, orderId));
        assertEquals("REBALANCE", db.queryForObject("SELECT kind FROM trade_order WHERE id=?", String.class, orderId));
        assertEquals(0, count("SELECT COUNT(*) FROM trade_order WHERE account_id=901"),
                "空仓账户不满足组合持仓集合，组合范围应跳过");
        var items = db.queryForList("""
                SELECT source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id
                """, orderId);
        assertEquals(2, items.size());
        assertNull(items.get(0).get("source_code"));
        assertEquals("F01", items.get(0).get("target_code"));
        assertMoney("0.50", items.get(0).get("amount"));
        assertNull(items.get(1).get("source_code"));
        assertEquals("F02", items.get(1).get("target_code"));
        assertMoney("0.51", items.get(1).get("amount"));

        assertEquals("SUCCESS", decide(orderId, "SUCCESS"));
        assertMoney("100.50", holding(902, "F01"));
        assertMoney("100.51", holding(902, "F02"));
        assertMoney("0.00", cash(902));
        assertMoney("201.01", total(902));
    }

    @Test
    void partialReceiptKeepsSuccessfulLegAndExposesOneFailedTrade() throws Exception {
        long orderId = planOrder("ACCOUNT", 903, UUID.randomUUID());
        var items = db.queryForList("""
                SELECT source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id
                """, orderId);
        assertEquals(2, items.size());
        assertEquals("F02", items.get(0).get("source_code"));
        assertEquals("F01", items.get(0).get("target_code"));
        assertMoney("3500.00", items.get(0).get("amount"));
        assertEquals("F02", items.get(1).get("source_code"));
        assertEquals("F05", items.get(1).get("target_code"));
        assertMoney("1000.00", items.get(1).get("amount"));

        assertEquals("PARTIAL", decide(orderId, "PARTIAL"));
        var receipts = db.queryForList("""
                SELECT s.item_id,s.execution_id,s.outcome,s.executed,s.reason,i.amount
                FROM settlement s JOIN trade_item i ON i.id=s.item_id
                WHERE i.order_id=? ORDER BY i.id
                """, orderId);
        assertEquals(2, receipts.size());
        assertEquals("SUCCESS", receipts.get(0).get("outcome"));
        assertMoney("3500.00", receipts.get(0).get("executed"));
        assertMoney(((BigDecimal) receipts.get(0).get("amount")).toPlainString(), receipts.get(0).get("executed"));
        assertNull(receipts.get(0).get("reason"));
        assertEquals("SIM-" + ((Number) receipts.get(0).get("item_id")).longValue(), receipts.get(0).get("execution_id"));
        assertEquals("FAIL", receipts.get(1).get("outcome"));
        assertMoney("0.00", receipts.get(1).get("executed"));
        assertEquals("模拟目标基金暂停申购", receipts.get(1).get("reason"));
        assertEquals("SIM-" + ((Number) receipts.get(1).get("item_id")).longValue(), receipts.get(1).get("execution_id"));
        assertEquals("PARTIAL", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, orderId));

        assertMoney("4500.00", holding(903, "F01"));
        assertMoney("4500.00", holding(903, "F02"));
        assertMoney("1000.00", holding(903, "F05"));
        assertMoney("10000.00", total(903));

        var failed = data(advisor, "settlements?account=903&outcome=FAIL&page=1&size=10", null, 200);
        assertEquals(1, failed.path("total").asInt());
        assertEquals("F05", failed.path("items").get(0).path("targetCode").asText());
        var pending = data(advisor, "corrections/failed?account=903&state=UNRETRIED", null, 200);
        assertEquals(1, pending.path("total").asInt());
        assertEquals("FAIL", pending.path("items").get(0).path("outcome").asText());
    }

    @Test
    void failedReceiptRecordsZeroExecutionAndKeepsPositions() throws Exception {
        long orderId = planOrder("ACCOUNT", 905, UUID.randomUUID());
        assertEquals("FAIL", decide(orderId, "FAIL"));
        assertEquals("FAIL", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, orderId));
        var receipts = db.queryForList("""
                SELECT s.item_id,s.execution_id,s.outcome,s.executed,s.reason
                FROM settlement s JOIN trade_item i ON i.id=s.item_id
                WHERE i.order_id=? ORDER BY i.id
                """, orderId);
        assertEquals(2, receipts.size());
        for (var row : receipts) {
            assertEquals("SIM-" + ((Number) row.get("item_id")).longValue(), row.get("execution_id"));
            assertEquals("FAIL", row.get("outcome"));
            assertMoney("0.00", row.get("executed"));
            assertEquals("模拟目标基金暂停申购", row.get("reason"));
        }
        assertMoney("1000.00", holding(905, "F01"));
        assertMoney("8000.00", holding(905, "F02"));
        assertMoney("1000.00", holding(905, "F05"));
        assertMoney("0.00", cash(905));
        assertMoney("10000.00", total(905));
        var failed = data(trader, "settlements?account=905&outcome=FAIL&page=1&size=10", null, 200);
        assertEquals(2, failed.path("total").asInt());
    }

    @Test
    void invalidPlanRequestsAreRejectedByConfirmedContract() throws Exception {
        UUID key = UUID.randomUUID();
        call(null, "plans", Map.of("scope", "ACCOUNT", "subject", 902, "requestId", key), 401);
        call(trader, "plans", Map.of("scope", "ACCOUNT", "subject", 902, "requestId", key), 403);
        var badScope = call(advisor, "plans", Map.of("scope", "ALL", "subject", 901, "requestId", UUID.randomUUID()), 400);
        assertEquals(40000, badScope.path("code").asInt());
        call(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 0, "requestId", UUID.randomUUID()), 400);
        call(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 901), 400);

        var badWeights = call(advisor, "plans",
                Map.of("scope", "ACCOUNT", "subject", 904, "requestId", UUID.randomUUID()), 409);
        assertEquals("组合权重合计必须为 1", badWeights.path("message").asText());
        var missing = call(advisor, "plans",
                Map.of("scope", "ACCOUNT", "subject", 9999, "requestId", UUID.randomUUID()), 409);
        // Phase 5 与最新 C 集成契约对齐：账户不存在先由账户域明确拒绝，不再误报“没有匹配”。
        assertEquals("财富账户不存在", missing.path("message").asText());
    }

    @Test
    void planReplayIsIdempotentAndPendingOrderBlocksSecondPlan() throws Exception {
        UUID request = UUID.randomUUID();
        long orderId = planOrder("ACCOUNT", 903, request);
        assertEquals(orderId, planOrder("ACCOUNT", 903, request));
        assertEquals(1, count("SELECT COUNT(*) FROM trade_order WHERE plan_id=?", request.toString()));
        assertEquals(2, count("SELECT COUNT(*) FROM trade_item WHERE order_id=?", orderId));

        var conflict = call(advisor, "plans",
                Map.of("scope", "ACCOUNT", "subject", 903, "requestId", UUID.randomUUID()), 409);
        assertEquals("账户 903 有待处理交易单", conflict.path("message").asText());
    }

    @Test
    void invalidDecisionAndTimeoutDoNotCreateReceipts() throws Exception {
        long orderId = planOrder("ACCOUNT", 903, UUID.randomUUID());
        call(trader, "orders/" + orderId + "/decision", Map.of("scenario", "BOGUS"), 400);
        call(trader, "orders/" + orderId + "/decision", Map.of("rejection", "x".repeat(201)), 400);
        var timeout = call(trader, "orders/" + orderId + "/decision", Map.of("scenario", "TIMEOUT"), 409);
        assertEquals("模拟超时，未执行。交易单保留待处理状态", timeout.path("message").asText());
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, orderId));
        assertEquals(2, count("SELECT COUNT(*) FROM trade_item WHERE order_id=?", orderId));
        assertEquals(0, count("""
                SELECT COUNT(*) FROM settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=?
                """, orderId));
    }
}
