package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Sql({"/cleanup-test.sql", "/demo.sql"})
@Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class DemoResetTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test
    void resetRestoresTeachingDataAndPreservesLogin() throws Exception {
        String advisor = login("advisor");
        String trader = login("trader");
        var initial = request(advisor, "workspace", null, 200);
        var plan = Map.of("scope", "PORTFOLIO", "subject", 1, "requestId", UUID.randomUUID());
        long order = request(advisor, "plans", plan, 200).get(1).asLong();
        request(trader, "orders/" + order + "/decision", Map.of("scenario", "PARTIAL"), 200);
        long failed = db.queryForObject("SELECT id FROM settlement WHERE outcome='FAIL'", Long.class);
        long retry = request(advisor, "corrections", Map.of("settlement", failed, "target", "F06"), 200).asLong();
        var body = Map.of("confirmation", "RESET_DEMO", "latestOrderId", retry);
        request(null, "demo/reset", body, 401);
        request(trader, "demo/reset", body, 403);
        request(advisor, "demo/reset", Map.of("latestOrderId", retry), 400);
        request(advisor, "demo/reset", Map.of("confirmation", "RESET_DEMO", "latestOrderId", order), 409);
        assertEquals(3, request(advisor, "workspace", null, 200).get("orders").size());

        request(advisor, "demo/reset", body, 200);
        var restored = request(trader, "workspace", null, 200);
        assertEquals(initial.get("accounts"), restored.get("accounts"));
        assertEquals(initial.get("portfolios"), restored.get("portfolios"));
        assertEquals(9, restored.get("funds").size());
        assertTrue(restored.get("orders").isEmpty());
        assertTrue(restored.get("items").isEmpty());
        assertTrue(restored.get("logs").isEmpty());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_order_snapshot", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan", Integer.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM sys_user_role", Integer.class));
        request(advisor, "demo/reset", Map.of("confirmation", "RESET_DEMO", "latestOrderId", 0), 200);
        assertTrue(request(advisor, "plans", plan, 200).get(0).asLong() > retry);
    }

    private String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",
                name, name);
        return request(null, "login", Map.of("username", name, "password", password), 200).get("token").asText();
    }

    private JsonNode request(String token, String path, Object body, int expected) throws Exception {
        var req = body == null ? get("/api/" + path) : post("/api/" + path)
                .contentType("application/json").content(json.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        var response = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).path("data");
    }
}
