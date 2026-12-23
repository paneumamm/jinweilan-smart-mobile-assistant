package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class TradeOrderApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String advisor;
    String trader;

    @BeforeEach
    void loginBothRoles() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    @Test
    void permissionsMalformedJsonAndMissingOrderAreRejected() throws Exception {
        request(null, get("/api/orders"), 401).andExpect(jsonPath("$.code").value(40100));
        request(null, post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"), 401);
        request(advisor, get("/api/orders"), 200)
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.items").isEmpty());
        request(trader, get("/api/orders"), 200);
        request(trader, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(validBody("HTTP-OWN"))), 403)
                .andExpect(jsonPath("$.code").value(40300));

        Map<String, Object> missingItems = validBody("HTTP-INVALID");
        missingItems.remove("items");
        request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(missingItems)), 400)
                .andExpect(jsonPath("$.code").value(40000));

        Map<String, Object> invalidDirection = validBody("HTTP-INVALID");
        invalidDirection.put("items", List.of(Map.of("fundCode", "F01", "tradeDirection", "BUY", "tradeAmount", "10.00")));
        request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(invalidDirection)), 400)
                .andExpect(jsonPath("$.code").value(40000));

        Map<String, Object> invalidAmount = validBody("HTTP-INVALID");
        invalidAmount.put("items", List.of(Map.of("fundCode", "F01", "tradeDirection", "SUBSCRIBE", "tradeAmount", "0.001")));
        request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(invalidAmount)), 400)
                .andExpect(jsonPath("$.code").value(40000));

        Map<String, Object> correctionThroughGenericCreate = validBody("HTTP-INVALID");
        correctionThroughGenericCreate.put("sourceType", "CORRECTION");
        correctionThroughGenericCreate.put("sourceId", "999");
        request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(correctionThroughGenericCreate)), 400)
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.message").value("差错处理单请通过既有 POST /api/corrections 创建"));

        request(advisor, get("/api/orders/999999"), 404)
                .andExpect(jsonPath("$.code").value(40400))
                .andExpect(jsonPath("$.message").value("交易单不存在: 999999"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
    }

    @Test
    void httpCreateReplayListFilterDetailAndTimeBindingUseRealDatabase() throws Exception {
        Map<String, Object> body = validBody("HTTP-OPEN-001");
        body.put("remark", "HTTP 最小闭环");
        Instant before = Instant.now().minusSeconds(5);
        JsonNode created = data(request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)), 200));
        long id = created.get("orderId").asLong();
        String orderNo = created.get("orderNo").asText();
        assertTrue(id > 0);
        assertTrue(orderNo.matches("TO-\\d{8}-[0-9A-F]{12}"));
        assertEquals("PENDING", created.get("status").asText());
        assertEquals("1234.56", created.get("totalAmount").decimalValue().toPlainString());
        assertFalse(created.get("duplicate").asBoolean());
        assertFalse(created.get("createdAt").isNull());

        JsonNode replay = data(request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)), 200));
        assertEquals(id, replay.get("orderId").asLong());
        assertEquals(orderNo, replay.get("orderNo").asText());
        assertTrue(replay.get("duplicate").asBoolean());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_item", Integer.class));

        Instant after = Instant.now().plusSeconds(5);
        request(trader, get("/api/orders")
                .param("orderNo", orderNo.substring(3))
                .param("sourceType", "OPEN")
                .param("accountId", "103")
                .param("status", "PENDING")
                .param("createdFrom", before.toString())
                .param("createdTo", after.toString())
                .param("page", "1").param("size", "10"), 200)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].orderNo").value(orderNo))
                .andExpect(jsonPath("$.data.items[0].sourceType").value("OPEN"))
                .andExpect(jsonPath("$.data.items[0].sourceId").value("HTTP-OPEN-001"))
                .andExpect(jsonPath("$.data.items[0].accountId").value(103))
                .andExpect(jsonPath("$.data.items[0].accountName").value("模拟账户 C"))
                .andExpect(jsonPath("$.data.items[0].portfolioName").value("均衡组合"))
                .andExpect(jsonPath("$.data.items[0].totalAmount").value(1234.56))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.items[0].createdBy").value("advisor"));

        request(advisor, get("/api/orders/{id}", id), 200)
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.remark").value("HTTP 最小闭环"))
                .andExpect(jsonPath("$.data.sourceType").value("OPEN"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].fundCode").value("F01"))
                .andExpect(jsonPath("$.data.items[0].fundName").value("教学成长"))
                .andExpect(jsonPath("$.data.items[0].tradeDirection").value("SUBSCRIBE"))
                .andExpect(jsonPath("$.data.items[0].tradeAmount").value(1234.56))
                .andExpect(jsonPath("$.data.items[0].tradeQuantity").value(999.1583))
                .andExpect(jsonPath("$.data.items[0].referenceNetValue").value(1.2356))
                .andExpect(jsonPath("$.data.items[0].referenceNetValueDate").value("2026-12-18"))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"));

        request(advisor, get("/api/orders").param("createdFrom", after.toString()), 200)
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.items").isEmpty());
        request(advisor, get("/api/orders").param("createdFrom", after.toString()).param("createdTo", before.toString()), 400)
                .andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders").param("page", "0"), 400)
                .andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders").param("size", "101"), 400)
                .andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders").param("sourceType", "NOT_A_SOURCE"), 400)
                .andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders").param("createdFrom", "not-a-date"), 400)
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void createdOrderIsCompatibleWithExistingPhaseOneDecisionEndpoint() throws Exception {
        Map<String, Object> body = validBody("HTTP-DECISION");
        JsonNode created = data(request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)), 200));
        long id = created.get("orderId").asLong();
        request(advisor, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scenario\":\"SUCCESS\"}"), 403);
        request(trader, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scenario\":\"SUCCESS\"}"), 200)
                .andExpect(jsonPath("$.data").value("SUCCESS"));
        request(advisor, get("/api/orders/{id}", id), 200)
                .andExpect(jsonPath("$.data.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].status").value("SUCCESS"));
        assertEquals("SUCCESS", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM settlement WHERE item_id IN (SELECT id FROM trade_item WHERE order_id=?)",
                Integer.class, id));
    }

    @Test
    void rejectedOrderReturnsRejectionSeparatelyAndKeepsOriginalRemark() throws Exception {
        Map<String, Object> body = validBody("HTTP-REJECT");
        body.put("remark", "原始备注：请保留");
        JsonNode created = data(request(advisor, post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)), 200));
        long id = created.get("orderId").asLong();
        String reason = "重新评估配置：风险等级不匹配";
        request(trader, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("rejection", reason))), 200)
                .andExpect(jsonPath("$.data").value("REJECTED"));

        request(advisor, get("/api/orders/{id}", id), 200)
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejection").value(reason))
                .andExpect(jsonPath("$.data.remark").value("原始备注：请保留"))
                .andExpect(jsonPath("$.data.items[0].status").value("REJECTED"));
        request(advisor, get("/api/orders").param("status", "REJECTED"), 200)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].rejection").value(reason))
                .andExpect(jsonPath("$.data.items[0].remark").value("原始备注：请保留"));
        assertEquals(reason, db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
        assertEquals("原始备注：请保留", db.queryForObject("SELECT remark FROM trade_order WHERE id=?", String.class, id));
    }

    private Map<String, Object> validBody(String sourceId) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("fundCode", "F01");
        item.put("tradeDirection", "SUBSCRIBE");
        item.put("tradeAmount", new java.math.BigDecimal("1234.56"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceType", "OPEN");
        body.put("sourceId", sourceId);
        body.put("accountId", 103);
        body.put("remark", "接口测试");
        body.put("idempotencyKey", "http-" + UUID.randomUUID());
        body.put("items", List.of(item));
        body.put("createdBy", "spoofed-user");
        return body;
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private org.springframework.test.web.servlet.ResultActions request(String token, MockHttpServletRequestBuilder builder,
                                                                      int expected) throws Exception {
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(builder).andExpect(status().is(expected));
    }

    private String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",
                name, name);
        return data(request(null, post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", name, "password", password))), 200))
                .get("token").asText();
    }
}
