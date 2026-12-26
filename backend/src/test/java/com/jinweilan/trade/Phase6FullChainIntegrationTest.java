package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 6 全链路集成回归：真实 HTTP 权限/统一响应 + 真实隔离 MySQL 提交，覆盖
 * B 标准组合计划 → A 交易单/部分成功/驳回/历史 → D 交割/失败/差错重发/再次下单 → C 账户快照/持仓记账核对。
 * 不使用测试级事务，验证的是实际提交后的跨模块事实；外部真实网关/异步不在范围。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase6FullChainIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String advisor;
    String trader;

    @Test
    void standardPortfolioPartialCorrectionSuccessKeepsEveryModuleConsistent() throws Exception {
        loginBothRoles();
        UUID requestId = UUID.randomUUID();
        Map<String, Object> plan = Map.of("scope", "PORTFOLIO", "subject", 1, "requestId", requestId);
        JsonNode created = data(request(advisor, post("/api/plans"), plan, 200));
        assertEquals(2, created.size());
        long id101 = db.queryForObject("SELECT id FROM trade_order WHERE account_id=101", Long.class);
        long id104 = db.queryForObject("SELECT id FROM trade_order WHERE account_id=104", Long.class);
        assertEquals(List.of(id101, id104), List.of(created.get(0).asLong(), created.get(1).asLong()));
        assertEquals(created, data(request(advisor, post("/api/plans"), plan, 200)), "same plan request replays original ids");
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(0, count("settlement"));
        assertEquals(2, count("operation_log"));
        assertEquals("PENDING", status(id104));
        String resultPath = "/api/orders/" + id104 + "/rebalance-result";
        request(null, get(resultPath), null, 401);
        JsonNode pending = data(request(advisor, get(resultPath), null, 200));
        assertTrue(pending.get("hasSnapshot").asBoolean());
        assertAmount("4500", pending.get("remaining").decimalValue());
        assertAmount("1000", pending.at("/rows/0/before").decimalValue());
        assertAmount("4500", pending.at("/rows/0/target").decimalValue());
        assertEquals(2, count("rebalance_order_snapshot"));

        // 101 整单驳回：仅本账户，原因 trim，无网关/交割/资产变化。
        JsonNode rejected = data(request(trader, post("/api/orders/" + id101 + "/decision"), Map.of("rejection", "  风险不匹配，驳回  "), 200));
        assertEquals("REJECTED", rejected.asText());
        assertEquals("风险不匹配，驳回", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id101));
        assertEquals("REJECTED", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id101));
        assertEquals(2, count("operation_log WHERE order_id=" + id101));

        // 104 两腿部分成功：仅成功腿 F02→F01 3500 入账；失败腿 F02→F05 1000 留失败交割与原因。
        assertEquals("PARTIAL", data(request(trader, post("/api/orders/" + id104 + "/decision"),
                Map.of("scenario", "PARTIAL"), 200)).asText());
        assertEquals("PARTIAL", status(id104));
        JsonNode partial = data(request(trader, get(resultPath), null, 200));
        assertAmount("3500", partial.get("executed").decimalValue());
        assertAmount("1000", partial.get("remaining").decimalValue());
        assertAmount("1000", partial.at("/rows/1/difference").decimalValue());
        assertAmount("-1000", partial.at("/rows/2/difference").decimalValue());
        assertEquals("FAIL", partial.at("/attempts/1/status").asText());
        assertFalse(partial.at("/attempts/1/reason").asText().isBlank());
        assertEquals(List.of("SUCCESS", "FAIL"), db.queryForList(
                "SELECT item_status FROM trade_item WHERE order_id=? ORDER BY id", String.class, id104));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id104));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("4500.00", holding(104, "F02"));
        assertAmount("1000.00", holding(104, "F05"));
        assertNull(holding(104, "F06"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(104)));
        assertEquals("REJECTED", status(id101));
        assertAmount("2000.00", holding(101, "F01"));
        assertAmount("6000.00", holding(101, "F02"));
        assertEquals(List.of("CREATE", "REJECTED"), actions(id101));
        assertEquals(List.of("CREATE", "PARTIAL"), actions(id104));

        // D 查询：104 两笔交割，一成一败；失败筛选保留原因且标记未重发。
        JsonNode all104 = data(request(trader, get("/api/settlements?account=104&page=1&size=20"), null, 200));
        assertEquals(2, all104.get("total").asLong());
        JsonNode failed = data(request(advisor, get("/api/settlements?account=104&outcome=FAIL&page=1&size=20"), null, 200));
        assertEquals(1, failed.get("total").asLong());
        JsonNode failedRow = failed.get("items").get(0);
        long failedSettlement = failedRow.get("settlementId").asLong();
        assertEquals("F05", failedRow.get("targetCode").asText());
        assertEquals("模拟目标基金暂停申购", failedRow.get("reason").asText());
        assertEquals(0, failedRow.get("executed").decimalValue().compareTo(BigDecimal.ZERO));
        assertTrue(failedRow.get("newOrderId").isNull());
        JsonNode pendingFailures = data(request(advisor, get("/api/corrections/failed?account=104&state=UNRETRIED&page=1&size=20"), null, 200));
        assertEquals(1, pendingFailures.get("total").asLong());
        assertEquals(failedSettlement, pendingFailures.get("items").get(0).get("settlementId").asLong());

        // D 同类替代：混合类原目标 F05 → F06（不现金重复扣款，沿用失败腿来源 F02 转换）。
        JsonNode alternatives = data(request(advisor, get("/api/corrections/" + failedSettlement + "/alternatives"), null, 200));
        assertTrue(alternatives.isArray());
        assertTrue(java.util.stream.StreamSupport.stream(alternatives.spliterator(), false)
                .anyMatch(a -> "F06".equals(a.get("code").asText()) && "混合".equals(a.get("category").asText())));
        long correctionOrder = data(request(advisor, post("/api/corrections"),
                Map.of("settlement", failedSettlement, "target", "F06"), 200)).asLong();
        assertTrue(correctionOrder > id104, "replacement must be a newly generated actual order id");
        JsonNode pendingCorrection = data(request(advisor, get("/api/orders/" + correctionOrder), null, 200));
        assertEquals("PENDING", pendingCorrection.get("status").asText());
        assertEquals("CORRECTION", pendingCorrection.get("kind").asText());
        assertEquals(String.valueOf(failedSettlement), pendingCorrection.get("sourceId").asText());
        assertEquals(0, new BigDecimal("1000.00").compareTo(pendingCorrection.get("totalAmount").decimalValue()));
        Map<String, Object> correctionItem = db.queryForMap("SELECT * FROM trade_item WHERE order_id=?", correctionOrder);
        assertEquals("F02", correctionItem.get("source_code"));
        assertEquals("F06", correctionItem.get("target_code"));
        assertEquals("CONVERT", correctionItem.get("trade_direction"));
        assertEquals(0, new BigDecimal("1000.00").compareTo((BigDecimal) correctionItem.get("amount")));
        assertEquals("PENDING", correctionItem.get("item_status"));
        assertEquals("PARTIAL", status(id104), "original order remains PARTIAL");
        assertEquals(3, count("trade_order"));
        assertEquals(1, count("correction_record"));
        // 重复重发在网关/新单之前被拒，不新增记录。
        request(advisor, post("/api/corrections"), Map.of("settlement", failedSettlement, "target", "F06"), 409)
                .andExpect(jsonPath("$.code").value(40900));
        assertEquals(3, count("trade_order"));
        assertEquals(1, count("correction_record"));

        // 新 CORRECTION 单独立由交易员成功执行：仅 F02→F06 1000 划转，原单部分成功事实保持。
        assertEquals("SUCCESS", data(request(trader, post("/api/orders/" + correctionOrder + "/decision"),
                Map.of("scenario", "SUCCESS"), 200)).asText());
        assertEquals("SUCCESS", status(correctionOrder));
        JsonNode result = data(request(advisor, get(resultPath), null, 200));
        assertEquals(result, data(request(trader, get("/api/orders/" + correctionOrder + "/rebalance-result"), null, 200)));
        assertEquals(id104, result.get("rootOrderId").asLong());
        assertEquals("PARTIAL", result.get("status").asText());
        assertAmount("4500", result.get("executed").decimalValue());
        assertAmount("1000", result.get("remaining").decimalValue());
        assertEquals(3, result.get("attempts").size());
        assertEquals(correctionOrder, result.at("/attempts/1/nextOrderId").asLong());
        assertEquals(failedSettlement, result.at("/attempts/2/parentSettlementId").asLong());
        assertEquals("F06", result.at("/rows/3/code").asText());
        assertAmount("1000", result.at("/rows/3/difference").decimalValue());
        assertAmount("-1000", result.at("/rows/2/difference").decimalValue());
        for (JsonNode category : result.get("categories")) {
            assertAmount("0", category.get("difference").decimalValue());
            if ("混合".equals(category.get("name").asText())) {
                assertAmount("0.2", category.get("actualWeight").decimalValue());
            }
        }
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("3500.00", holding(104, "F02"));
        assertAmount("1000.00", holding(104, "F05"));
        assertAmount("1000.00", holding(104, "F06"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cashOf(104)));
        assertEquals(0, new BigDecimal("10000.00").compareTo(db.queryForObject(
                "SELECT SUM(amount) FROM holding WHERE account_id=104", BigDecimal.class)));
        assertEquals("PARTIAL", status(id104));
        assertEquals(2, count("trade_item WHERE order_id=" + id104));
        assertEquals(3, count("settlement"));
        assertEquals(2, count("settlement WHERE outcome='SUCCESS'"));
        assertEquals(1, count("settlement WHERE outcome='FAIL'"));
        assertEquals(2, count("settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=" + id104));
        assertEquals(1, count("settlement s JOIN trade_item i ON i.id=s.item_id WHERE i.order_id=" + correctionOrder));
        assertEquals(List.of("CREATE", "PARTIAL"), actions(id104));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(correctionOrder));

        // D 重发历史可追溯且不重复；终态再次决策409且无新交割/日志。
        JsonNode history = data(request(advisor, get("/api/corrections?account=104&page=1&size=20"), null, 200));
        assertEquals(1, history.get("total").asLong());
        JsonNode historyRow = history.get("items").get(0);
        assertEquals(failedSettlement, historyRow.get("settlementId").asLong());
        assertEquals("F05", historyRow.get("originalTargetCode").asText());
        assertEquals("F06", historyRow.get("targetCode").asText());
        assertEquals(correctionOrder, historyRow.get("newOrderId").asLong());
        assertEquals("SUCCESS", historyRow.get("status").asText());
        request(trader, post("/api/orders/" + correctionOrder + "/decision"), Map.of("scenario", "FAIL"), 409)
                .andExpect(jsonPath("$.code").value(40900));
        request(trader, post("/api/orders/" + id104 + "/decision"), Map.of("scenario", "SUCCESS"), 409)
                .andExpect(jsonPath("$.code").value(40900));
        assertEquals(3, count("settlement"));
        assertEquals(3, count("trade_order"));
        assertEquals(6, count("operation_log"));
        assertAmount("4500.00", holding(104, "F01"));
        assertAmount("3500.00", holding(104, "F02"));

        // C 公共账户/持仓/基金快照：workspace 读取到最终持仓与基金目录，不存在第二套记账结果。
        JsonNode workspace = data(request(trader, get("/api/workspace"), null, 200));
        JsonNode account104 = null;
        for (JsonNode account : workspace.get("accounts")) if (account.get("id").asInt() == 104) account104 = account;
        assertNotNull(account104);
        assertEquals(0, new BigDecimal("1000.00").compareTo(account104.get("snapshot").get("holdings").get("F06").decimalValue()));
        assertEquals(0, new BigDecimal("4500.00").compareTo(account104.get("snapshot").get("holdings").get("F01").decimalValue()));
        assertEquals(0, BigDecimal.ZERO.compareTo(account104.get("snapshot").get("cash").decimalValue()));
        assertEquals(9, workspace.get("funds").size());
        assertEquals(9, count("fund"));
        // 每张新单恰好一次 CREATE，每个有效终态一条；被拒重复/技术失败没有虚假日志。
        assertEquals(List.of("CREATE", "REJECTED"), actions(id101));
        assertEquals(List.of("CREATE", "PARTIAL"), actions(id104));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(correctionOrder));
    }

    @Test
    void endpointAuthorizationMatrixRejectsDeniedWritesWithoutSideEffects() throws Exception {
        loginBothRoles();
        // 匿名只读业务接口全部401；唯一公开健康接口仍可用。
        request(null, get("/api/health"), null, 200);
        for (String path : List.of("/api/workspace", "/api/orders", "/api/settlements", "/api/corrections", "/api/corrections/failed")) {
            request(null, get(path), null, 401).andExpect(jsonPath("$.code").value(40100));
        }
        // 先由投顾创建一张真实待处理单，供后续授权矩阵使用。
        long orderId = data(request(advisor, post("/api/plans"),
                Map.of("scope", "PORTFOLIO", "subject", 1, "requestId", UUID.randomUUID()), 200)).get(0).asLong();
        assertEquals(2, count("trade_order"));
        // 投顾不可下单；交易员不可投顾写入口；未认证不可写。
        request(advisor, post("/api/demo/reset"), Map.of("confirmation", "RESET_DEMO", "latestOrderId", orderId), 403);
        request(advisor, post("/api/orders/" + orderId + "/decision"), Map.of("scenario", "SUCCESS"), 403)
                .andExpect(jsonPath("$.code").value(40300));
        request(null, post("/api/corrections"), Map.of("settlement", 1, "target", "F06"), 401)
                .andExpect(jsonPath("$.code").value(40100));
        for (String path : List.of("/api/plans", "/api/orders", "/api/corrections", "/api/portfolio-plans/preview", "/api/portfolio-plans")) {
            request(trader, post(path), Map.of(), 403).andExpect(jsonPath("$.code").value(40300));
        }
        // 两个角色均可只读业务查询和历史；旧工作台和新日志均可用。
        for (String token : List.of(advisor, trader)) {
            for (String path : List.of("/api/workspace", "/api/orders", "/api/orders/" + orderId, "/api/orders/" + orderId + "/logs",
                    "/api/settlements", "/api/corrections", "/api/corrections/failed")) {
                request(token, get(path), null, 200).andExpect(jsonPath("$.code").value(0));
            }
        }
        // 被拒的写请求没有生成额外订单、范围、交割、差错或终态日志。
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("trade_order"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(3, count("trade_item"));
        assertEquals(0, count("settlement"));
        assertEquals(0, count("correction_record"));
        assertEquals(2, count("operation_log"));
        assertTrue(db.queryForList("SELECT status FROM trade_order ORDER BY id", String.class).stream().allMatch("PENDING"::equals));
    }

    private void loginBothRoles() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    private String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name, new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?", name, name);
        return data(request(null, post("/api/login"), Map.of("username", name, "password", password), 200)).get("token").asText();
    }

    private ResultActions request(String token, MockHttpServletRequestBuilder builder, Object body, int expected) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(builder).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(expected));
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private String status(long id) {
        return db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id);
    }

    private List<String> actions(long id) {
        return db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id);
    }

    private BigDecimal holding(int account, String fund) {
        List<BigDecimal> result = db.queryForList("SELECT amount FROM holding WHERE account_id=? AND fund_code=?", BigDecimal.class, account, fund);
        return result.isEmpty() ? null : result.getFirst();
    }

    private BigDecimal cashOf(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?", BigDecimal.class, account);
    }

    private int count(String tableAndWhere) {
        return db.queryForObject("SELECT COUNT(*) FROM " + tableAndWhere, Integer.class);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, () -> "expected amount " + expected + " but row is absent");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }
}
