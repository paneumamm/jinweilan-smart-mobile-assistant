package com.jinweilan.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql("/demo.sql")
class QueryEndpointsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String advisor, trader;

    JsonNode fetch(String token, String path, int expected) throws Exception {
        var req = get("/api/" + path);
        if (token != null) req.header("Authorization", "Bearer " + token);
        var result = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    JsonNode send(String token, String path, Object body, int expected) throws Exception {
        var req = post("/api/" + path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        var result = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?", name, name);
        return send(null, "login", Map.of("username", name, "password", password), 200)
                .path("data").path("token").asText();
    }

    @BeforeEach
    void setup() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    @Test
    void settlementAndCorrectionQueries() throws Exception {
        var plan = Map.of("scope", "ACCOUNT", "subject", 104, "requestId", UUID.randomUUID());
        long orderId = send(advisor, "plans", plan, 200).path("data").get(0).asLong();
        send(trader, "orders/" + orderId + "/decision", Map.of("scenario", "PARTIAL"), 200);
        long failed = db.queryForObject("SELECT id FROM settlement WHERE outcome='FAIL'", Long.class);

        var list = fetch(advisor, "settlements?account=104&outcome=FAIL&page=1&size=10", 200).path("data");
        assertEquals(1, list.path("total").asInt());
        var row = list.path("items").get(0);
        assertEquals(failed, row.path("settlementId").asLong());
        assertEquals("FAIL", row.path("outcome").asText());
        assertEquals("F05", row.path("targetCode").asText());
        assertTrue(row.path("newOrderId").isNull());
        assertFalse(row.path("settledAt").asText().isBlank());

        var detail = fetch(trader, "settlements/" + failed, 200).path("data");
        assertEquals(orderId, detail.path("orderId").asLong());
        assertEquals("F05", detail.path("targetCode").asText());

        var failedList = fetch(advisor, "corrections/failed?account=104&state=UNRETRIED", 200).path("data");
        assertEquals(1, failedList.path("total").asInt());
        assertEquals(failed, failedList.path("items").get(0).path("settlementId").asLong());

        var alternatives = fetch(advisor, "corrections/" + failed + "/alternatives", 200).path("data");
        assertEquals(1, alternatives.size());
        assertEquals("F06", alternatives.get(0).path("code").asText());
        assertEquals("混合", alternatives.get(0).path("category").asText());

        long newOrder = send(advisor, "corrections", Map.of("settlement", failed, "target", "F06"), 200)
                .path("data").asLong();
        var history = fetch(trader, "corrections?account=104", 200).path("data");
        assertEquals(1, history.path("total").asInt());
        var record = history.path("items").get(0);
        assertEquals(failed, record.path("settlementId").asLong());
        assertEquals(newOrder, record.path("newOrderId").asLong());
        assertEquals("F06", record.path("targetCode").asText());
        assertEquals("PENDING", record.path("status").asText());

        var retried = fetch(advisor, "corrections/failed?account=104&state=RETRIED", 200).path("data");
        assertEquals(1, retried.path("total").asInt());
        var none = fetch(advisor, "corrections/failed?account=104&state=UNRETRIED", 200).path("data");
        assertEquals(0, none.path("total").asInt());

        var settlement = fetch(advisor, "settlements?account=104&outcome=FAIL", 200)
                .path("data").path("items").get(0);
        assertEquals(newOrder, settlement.path("newOrderId").asLong());
        assertEquals("PENDING", settlement.path("retryStatus").asText());

        fetch(null, "settlements", 401);
        fetch(advisor, "settlements?page=0", 400);
        fetch(advisor, "corrections/999999", 404);
    }
}
