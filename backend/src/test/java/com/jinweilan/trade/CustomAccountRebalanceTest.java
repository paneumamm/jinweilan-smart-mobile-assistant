package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class CustomAccountRebalanceTest {
    private static final String PATH = "account-rebalances/102/";
    private static final Map<String, String> CUSTOM = Map.of("F02", "0.5", "F06", "0.5");
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String advisor, trader;

    @BeforeEach void setup() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    private String login(String role) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", role,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", role);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",
                role, role);
        return request(null, "login", Map.of("username", role, "password", password), 200).get("token").asText();
    }

    private JsonNode request(String token, String path, Object body, int expected) throws Exception {
        var req = body == null ? get("/api/" + path) : post("/api/" + path)
                .contentType("application/json").content(json.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return json.readTree(mvc.perform(req).andExpect(status().is(expected)).andReturn()
                .getResponse().getContentAsByteArray()).path("data");
    }

    private Map<String, BigDecimal> holdings(int id) {
        Map<String, BigDecimal> map = new TreeMap<>();
        db.query("SELECT fund_code,amount FROM holding WHERE account_id=? AND amount>0",
                rs -> { map.put(rs.getString(1), rs.getBigDecimal(2)); }, id);
        return map;
    }

    private Map<String, BigDecimal> standardWeights() {
        Map<String, BigDecimal> map = new TreeMap<>();
        db.query("SELECT fund_code,weight FROM portfolio_component WHERE portfolio_id=1",
                rs -> { map.put(rs.getString(1), rs.getBigDecimal(2)); });
        return map;
    }

    private JsonNode preview(Map<String, String> weights) throws Exception {
        return request(advisor, PATH + "custom-preview", Map.of("weights", weights), 200);
    }

    private Map<String, Object> confirmation(Map<String, String> weights, JsonNode preview, UUID id) {
        return Map.of("draft", Map.of("weights", weights), "previewHash", preview.get("previewHash").asText(),
                "requestId", id.toString());
    }

    @Test void customTargetBypassesRestrictedStandardFundAndPostsOnlySelectedAccount() throws Exception {
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F05'");
        var before = holdings(102);
        var other = holdings(101);
        var standard = standardWeights();
        var blocked = request(advisor, PATH + "preview", null, 200);
        assertFalse(blocked.get("executable").asBoolean());
        var custom = preview(CUSTOM);
        assertTrue(custom.path("preview").path("executable").asBoolean());
        assertEquals("F06", custom.path("preview").path("trades").get(0).path("target").asText());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM custom_account_plan", Integer.class));
        assertEquals(before, holdings(102));

        UUID key = UUID.randomUUID();
        var body = confirmation(CUSTOM, custom, key);
        long order = request(advisor, PATH + "custom-plans", body, 200).get(0).asLong();
        assertEquals(before, holdings(102));
        assertEquals(standard, standardWeights());
        assertEquals(other, holdings(101));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, order));
        assertEquals(key.toString(), request(trader, PATH + "custom-plans", null, 200).get(0).get("planId").asText());
        assertEquals(order, request(advisor, PATH + "custom-plans", body, 200).get(0).asLong());
        assertEquals("SUCCESS", request(trader, "orders/" + order + "/decision",
                Map.of("scenario", "SUCCESS"), 200).asText());
        assertEquals(Map.of("F02", new BigDecimal("5000.00"), "F06", new BigDecimal("5000.00")), holdings(102));
        assertEquals(standard, standardWeights());
        assertEquals(other, holdings(101));
        assertEquals(order, request(advisor, PATH + "custom-plans", body, 200).get(0).asLong());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        String path = "orders/" + order + "/rebalance-result";
        JsonNode result = request(advisor, path, null, 200);
        assertTrue(result.get("hasSnapshot").asBoolean());
        assertEquals(0, result.get("remaining").decimalValue().signum());
        assertEquals(0, result.get("executed").decimalValue().compareTo(new BigDecimal("5000")));
        assertEquals("F03", result.at("/rows/1/code").asText());
        assertEquals(5000, result.at("/rows/1/before").asInt());
        assertEquals(0, result.at("/rows/1/actual").asInt());
        assertEquals("F06", result.at("/rows/2/code").asText());
        assertEquals(0.5, result.at("/rows/2/targetWeight").asDouble());
        assertEquals(5000, result.at("/rows/2/actual").asInt());
        assertEquals(result, request(trader, path, null, 200));
        request(advisor, PATH + "custom-plans", confirmation(Map.of("F02", "1"), custom, key), 409);
        request(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 102, "requestId", key), 409);
    }

    @Test void laterRebalanceAndMissingSnapshotKeepHistoryReadable() throws Exception {
        var body = confirmation(CUSTOM, preview(CUSTOM), UUID.randomUUID());
        long order = request(advisor, PATH + "custom-plans", body, 200).get(0).asLong();
        request(trader, "orders/" + order + "/decision", Map.of("scenario", "SUCCESS"), 200);
        String path = "orders/" + order + "/rebalance-result";
        JsonNode original = request(advisor, path, null, 200);
        long later = request(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 102,
                "requestId", UUID.randomUUID()), 200).get(0).asLong();
        request(trader, "orders/" + later + "/decision", Map.of("scenario", "SUCCESS"), 200);
        assertEquals(original, request(advisor, path, null, 200));
        db.update("DELETE FROM rebalance_order_snapshot WHERE order_id=?", order);
        JsonNode legacy = request(advisor, path, null, 200);
        assertFalse(legacy.get("hasSnapshot").asBoolean());
        assertTrue(legacy.get("remaining").isNull());
        assertTrue(legacy.get("rows").isEmpty());
        assertEquals(original.get("attempts"), legacy.get("attempts"));
    }

    @Test void validatesPermissionsWeightsAndTradeRestrictions() throws Exception {
        request(trader, PATH + "custom-preview", Map.of("weights", CUSTOM), 403);
        request(advisor, PATH + "custom-preview", Map.of("weights", Map.of("F02", "0.2")), 409);
        request(advisor, PATH + "custom-preview", Map.of("weights", Map.of("F02", "0", "F06", "1")), 400);
        var restricted = Map.of("F08", "1");
        var preview = preview(restricted);
        assertFalse(preview.path("preview").path("executable").asBoolean());
        assertTrue(preview.path("preview").path("issues").toString().contains("不可申购"));
        var body = confirmation(restricted, preview, UUID.randomUUID());
        request(trader, PATH + "custom-plans", body, 403);
        request(advisor, PATH + "custom-plans", body, 409);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM custom_account_plan", Integer.class));
    }

    @Test void changedHoldingsRequireFreshPreview() throws Exception {
        var preview = preview(CUSTOM);
        var body = confirmation(CUSTOM, preview, UUID.randomUUID());
        db.update("UPDATE wealth_account SET cash=100 WHERE id=102");
        request(advisor, PATH + "custom-plans", body, 409);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM custom_account_plan", Integer.class));
    }

    @Test void failedCustomOrderKeepsAssetsAndCanBeTraced() throws Exception {
        var before = holdings(102);
        var standard = standardWeights();
        var preview = preview(CUSTOM);
        var body = confirmation(CUSTOM, preview, UUID.randomUUID());
        long order = request(advisor, PATH + "custom-plans", body, 200).get(0).asLong();
        assertEquals("FAIL", request(trader, "orders/" + order + "/decision", Map.of("scenario", "FAIL"), 200).asText());
        assertEquals(before, holdings(102));
        assertEquals(standard, standardWeights());
        assertEquals(1, request(advisor, PATH + "custom-plans", null, 200).size());
        assertTrue(preview(CUSTOM).path("preview").path("executable").asBoolean());
    }
}
