package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P1 组合计划账户范围的真实 HTTP + 隔离 MySQL 验收，不使用测试级事务，覆盖提交、拒绝与幂等重试后的数据库状态。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class TradePlanScopeApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test
    void planOnlyAllowsOriginalAccountsAndSameRequestIdReturnsOriginalOrders() throws Exception {
        String token = login("advisor");
        String traderToken = login("trader");
        UUID requestId = UUID.randomUUID();
        Map<String, Object> planBody = Map.of("scope", "PORTFOLIO", "subject", 1, "requestId", requestId);
        request(null, post("/api/plans").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(planBody)), 401)
                .andExpect(jsonPath("$.code").value(40100));
        request(traderToken, post("/api/plans").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(planBody)), 403)
                .andExpect(jsonPath("$.code").value(40300));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("trade_order"));
        JsonNode created = data(request(token, post("/api/plans").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(planBody)), 200));
        assertEquals(2, created.size());
        List<Long> originalIds = new ArrayList<>();
        created.forEach(node -> originalIds.add(node.asLong()));

        String planId = requestId.toString();
        assertEquals(List.of(101, 104), db.queryForList(
                "SELECT account_id FROM trade_order WHERE plan_id=? ORDER BY account_id", Integer.class, planId));
        assertEquals(List.of(101, 104), db.queryForList(
                "SELECT account_id FROM rebalance_plan_account WHERE plan_id=? ORDER BY account_id", Integer.class, planId));
        assertEquals("PORTFOLIO", db.queryForObject("SELECT scope FROM rebalance_plan WHERE id=?", String.class, planId));
        assertEquals(1, count("rebalance_plan"));
        long ordersBefore = count("trade_order");
        long itemsBefore = count("trade_item");
        long logsBefore = count("operation_log");
        long membersBefore = count("rebalance_plan_account");

        // 102 与计划所属组合同为 1，但不在创建计划时确定的账户范围内，不能借原计划追加 F03 -> F01。
        Map<String, Object> append = new LinkedHashMap<>();
        append.put("sourceType", "PORTFOLIO_REBALANCE");
        append.put("sourceId", planId);
        append.put("accountId", 102);
        append.put("remark", "越权追加尝试");
        append.put("idempotencyKey", "scope-append-" + UUID.randomUUID());
        append.put("items", List.of(Map.of("fundCode", "F01", "sourceFundCode", "F03",
                "tradeDirection", "CONVERT", "tradeAmount", new BigDecimal("100.00"))));
        request(token, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(append)), 409)
                .andExpect(jsonPath("$.code").value(40900))
                .andExpect(jsonPath("$.message").value("财富账户不在来源调仓计划确定的范围内"));
        assertEquals(ordersBefore, count("trade_order"));
        assertEquals(itemsBefore, count("trade_item"));
        assertEquals(logsBefore, count("operation_log"));
        assertEquals(membersBefore, count("rebalance_plan_account"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=102", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan_account WHERE account_id=102", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=102 AND status='PENDING'", Integer.class));
        assertEquals(0, new BigDecimal("5000.00").compareTo(
                db.queryForObject("SELECT amount FROM holding WHERE account_id=102 AND fund_code='F03'", BigDecimal.class)));
        assertEquals(0, new BigDecimal("5000.00").compareTo(
                db.queryForObject("SELECT amount FROM holding WHERE account_id=102 AND fund_code='F02'", BigDecimal.class)));

        // 同一请求编号重试：返回原两张订单编号，不重复制单、不新增计划/范围/日志。
        JsonNode replay = data(request(token, post("/api/plans").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(planBody)), 200));
        List<Long> replayIds = new ArrayList<>();
        replay.forEach(node -> replayIds.add(node.asLong()));
        assertEquals(originalIds, replayIds);
        assertEquals(2, replayIds.size());
        assertEquals(ordersBefore, count("trade_order"));
        assertEquals(itemsBefore, count("trade_item"));
        assertEquals(logsBefore, count("operation_log"));
        assertEquals(membersBefore, count("rebalance_plan_account"));
        assertEquals(1, count("rebalance_plan"));

        // 原订单仍可按既有接口查询/读取，未被追加尝试改动。
        request(token, get("/api/orders/{id}", originalIds.getFirst()), 200)
                .andExpect(jsonPath("$.data.accountId").value(101))
                .andExpect(jsonPath("$.data.sourceType").value("PORTFOLIO_REBALANCE"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    private org.springframework.test.web.servlet.ResultActions request(String token, MockHttpServletRequestBuilder builder,
                                                                      int expected) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return mvc.perform(builder).andExpect(status().is(expected));
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name,
                new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",
                name, name);
        return data(request(null, post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", name, "password", password))), 200))
                .get("token").asText();
    }
}
