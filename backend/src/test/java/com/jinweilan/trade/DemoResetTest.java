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
        assertTrue(initial.at("/funds/0/dailyChangePct").isNull());
        assertEquals(2023.3085, initial.at("/accounts/0/preview/0/quantity").asDouble());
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
        assertEquals(24, restored.get("funds").size());
        for (String category : java.util.List.of("权益", "固收", "混合")) {
            assertEquals(5, db.queryForObject("""
                    SELECT COUNT(*) FROM fund WHERE category=? AND status='ACTIVE'
                    AND subscription_status='OPEN' AND redemption_status='OPEN'
                    """, Integer.class, category));
        }
        for (var fund : restored.get("funds")) {
            var history = fund.get("navHistory");
            assertEquals(7, history.size());
            assertEquals(fund.get("net_value"), history.get(6).get("value"));
            assertEquals("2026-12-18", history.get(6).get("date").asText());
        }
        assertEquals(0.75, restored.at("/funds/0/dailyChangePct").asDouble());
        assertEquals(-0.08, restored.at("/funds/1/dailyChangePct").asDouble());
        assertEquals(0, restored.at("/funds/7/dailyChangePct").decimalValue().signum());
        assertTrue(restored.get("orders").isEmpty());
        assertTrue(restored.get("items").isEmpty());
        assertTrue(restored.get("logs").isEmpty());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_order_snapshot", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan", Integer.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM sys_user_role", Integer.class));
        request(advisor, "demo/reset", Map.of("confirmation", "RESET_DEMO", "latestOrderId", 0), 200);
        var repeated = request(trader, "workspace", null, 200).get("funds");
        assertEquals(24, repeated.size());
        for (int i = 0; i < repeated.size(); i++) {
            var expected = restored.get("funds").get(i);
            assertEquals(expected.get("code"), repeated.get(i).get("code"));
            assertEquals(expected.get("navHistory"), repeated.get(i).get("navHistory"));
            assertEquals(expected.get("risk_level"), repeated.get(i).get("risk_level"));
        }
        assertTrue(request(advisor, "plans", plan, 200).get(0).asLong() > retry);
    }

    @Test
    void importByDatePreservesHistoryAndRollsBackConflicts() throws Exception {
        String advisor = login("advisor");
        String trader = login("trader");
        String path = "fund-nav/import";
        var next = Map.of("code","F01","date","2026-12-21","value","1.3100");
        var prior = Map.of("code","F01","date","2026-11-01","value","1.1000");
        var other = Map.of("code","F02","date","2026-12-21","value","1.0000");
        var batch = Map.of("rows", java.util.List.of(next, prior, other));
        request(trader, path, batch, 403);
        request(advisor, path, Map.of("rows", java.util.List.of(next,next)), 409);
        request(advisor, path, Map.of("rows", java.util.List.of(Map.of("code","F01","date","2026-12-22","value","0"))), 400);
        assertEquals(3, request(advisor,path,batch,200).path("added").asInt());
        assertEquals(3, request(advisor,path,batch,200).path("unchanged").asInt());
        var correction = java.util.List.of(Map.of("code","F01","date","2026-12-22","value","1.4"),
                Map.of("code","F02","date","2026-12-21","value","1.2"));
        request(advisor,path,Map.of("rows",correction),409);
        assertTrue(request(trader,"fund-nav?date=2026-12-22",null,200).isEmpty());
        assertEquals(1, request(advisor,path,Map.of("rows",correction,"overwrite",true),200).path("changed").asInt());
        request(advisor,path,Map.of("rows",java.util.List.of(prior)),200);
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("fund-catalog.sql")).execute(db.getDataSource());
        assertEquals(1.4, request(advisor,"workspace",null,200).at("/funds/0/net_value").asDouble());
        var quotes = request(trader,"fund-nav?date=2026-12-21",null,200);
        assertEquals(2,quotes.size());
        assertEquals(1.2,quotes.at("/1/net_value").asDouble());
        assertEquals(1.2356,quotes.at("/0/navHistory/1/value").asDouble());
        assertEquals(6.02,quotes.at("/0/dailyChangePct").asDouble());
        request(advisor,"demo/reset",Map.of("confirmation","RESET_DEMO","latestOrderId",0),200);
        assertTrue(request(advisor,"fund-nav?date=2026-12-21",null,200).isEmpty());
    }

    @Test
    void dateRangeIncludesBothBoundsAndUsesPriorQuoteForDailyChange() throws Exception {
        String advisor = login("advisor");
        String trader = login("trader");
        request(advisor,"demo/reset",Map.of("confirmation","RESET_DEMO","latestOrderId",0),200);
        request(advisor,"fund-nav/import",Map.of("rows",java.util.List.of(
                Map.of("code","F01","date","2026-12-21","value","1.2400"))),200);
        String path = "fund-nav/history?code=F01&start=";
        var month = request(advisor,path+"2026-11-21&end=2026-12-21",null,200);
        assertEquals(8, month.size());
        assertTrue(month.at("/0/daily").isNull());
        assertEquals(2.46,month.at("/7/total").asDouble());
        var day = request(trader,path+"2026-12-18&end=2026-12-18",null,200);
        assertEquals(1, day.size());
        assertEquals(0.75, day.at("/0/daily").asDouble());
        assertEquals(0, day.at("/0/total").asDouble());
        assertTrue(request(trader,path+"2026-12-19&end=2026-12-20",null,200).isEmpty());
        request(advisor,path+"2026-12-22&end=2026-12-21",null,400);
        request(null,path+"2026-12-10&end=2026-12-21",null,401);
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
