package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.util.ArrayList;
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
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** T02 决策接口权限/参数边界与 T11 按订单服务端日志分页、空结果、越界、无权限、历史缺失字段。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase4ApiIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired TradeOrderCommandService commands;
    @Autowired Decisions decisions;
    String advisor;
    String trader;

    @BeforeEach
    void loginBothRoles() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    @Test
    void t02_permissionsParametersAndTrimmedLengthBoundariesAreEnforcedWithoutInvalidWrites() throws Exception {
        TradeOrderCreatedResult first = create("T02-OPS", 103, "1000.00", null);
        long id = first.orderId();

        request(null, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scenario\":\"SUCCESS\"}"), 401).andExpect(jsonPath("$.code").value(40100));
        request(advisor, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scenario\":\"SUCCESS\"}"), 403).andExpect(jsonPath("$.code").value(40300));
        List<String> invalidBodies = List.of(
                "{\"scenario\":\"SUCCESS\",\"rejection\":\"同时提供\"}",
                "{}",
                "{\"rejection\":\"   \\t  \"}",
                "{\"rejection\":\"" + "超".repeat(201) + "\"}",
                "{\"rejection\":\"  " + "超".repeat(201) + "  \"}",
                "{\"scenario\":\"UNKNOWN\"}",
                "{\"scenario\":null,\"rejection\":\"\"}",
                "{bad json"
        );
        for (String body : invalidBodies) {
            request(trader, post("/api/orders/" + id + "/decision").contentType(MediaType.APPLICATION_JSON).content(body), 400)
                    .andExpect(jsonPath("$.code").value(40000));
            assertNoBusinessWrite(id, first.orderNo());
        }
        // 不存在的单与已终态的重复操作保持既有 409 冲突语义。
        request(trader, post("/api/orders/999999/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rejection\":\"不存在\"}"), 409)
                .andExpect(jsonPath("$.code").value(40900)).andExpect(jsonPath("$.message").value("交易单不存在或已处理"));

        // 服务端按 trim 后长度校验：原串前后有空白但去空白后恰 200 字可驳回，保存原文去除首尾空白。
        TradeOrderCreatedResult second = create("T02-LEN200", 102, "500.00", "边界原因原备注");
        long secondId = second.orderId();
        String reason200 = "原".repeat(200);
        request(trader, post("/api/orders/" + secondId + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("rejection", "   " + reason200 + "   "))), 200)
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data").value("REJECTED"));
        Map<String, Object> rejected = db.queryForMap("SELECT status,rejection,remark FROM trade_order WHERE id=?", secondId);
        assertEquals("REJECTED", rejected.get("status"));
        assertEquals(reason200, rejected.get("rejection"));
        assertEquals(200, ((String) rejected.get("rejection")).length());
        assertEquals("边界原因原备注", rejected.get("remark"));
        assertEquals(List.of("advisor", "trader"), db.queryForList(
                "SELECT actor FROM operation_log WHERE order_id=? ORDER BY id", String.class, secondId));
        assertEquals(List.of("CREATE", "REJECTED"), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, secondId));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id));
        assertEquals(List.of("CREATE"), db.queryForList(
                "SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM operation_log", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class));
    }

    @Test
    void t11_logsAreScopedPaginatedStableAndPreserveMissingHistoryFields() throws Exception {
        TradeOrderCreatedResult a = create("T11-A", 103, "1000.00", null);
        assertEquals("REJECTED", decisions.decide(a.orderId(), "trader", null, "仅驳回 A"));
        TradeOrderCreatedResult b = create("T11-B", 103, "500.00", null);
        assertEquals("SUCCESS", decisions.decide(b.orderId(), "trader", TradingGateway.Scenario.SUCCESS, null));
        assertEquals(List.of("CREATE", "REJECTED"), actions(a.orderId()));
        assertEquals(List.of("CREATE", "SUCCESS"), actions(b.orderId()));

        request(null, get("/api/orders/" + a.orderId() + "/logs"), 401).andExpect(jsonPath("$.code").value(40100));
        for (String token : List.of(advisor, trader)) {
            JsonNode page1 = data(request(token, get("/api/orders/" + a.orderId() + "/logs?page=1&size=1"), 200));
            assertEquals(1, page1.get("page").asLong());
            assertEquals(1, page1.get("size").asInt());
            assertEquals(2, page1.get("total").asLong());
            assertEquals(1, page1.get("items").size());
            JsonNode entry = page1.get("items").get(0);
            long firstLogId = entry.get("id").asLong();
            assertEquals(a.orderId(), entry.get("orderId").asLong());
            assertEquals(a.orderNo(), entry.get("orderNo").asText());
            assertEquals("advisor", entry.get("actor").asText());
            assertEquals("CREATE", entry.get("action").asText());
            assertFalse(entry.get("occurredAt").isNull());
            assertEquals(List.of("id", "orderId", "orderNo", "actor", "action", "occurredAt"),
                    iterableToList(entry.fieldNames()));

            JsonNode page2 = data(request(token, get("/api/orders/" + a.orderId() + "/logs?page=2&size=1"), 200));
            assertEquals(1, page2.get("items").size());
            JsonNode terminal = page2.get("items").get(0);
            assertTrue(terminal.get("id").asLong() > firstLogId, "stable ascending by time/id");
            assertEquals("trader", terminal.get("actor").asText());
            assertEquals("REJECTED", terminal.get("action").asText());
            assertEquals(a.orderId(), terminal.get("orderId").asLong());
            assertEquals(a.orderNo(), terminal.get("orderNo").asText());
        }
        // 默认分页；B 的查询只返回 B 自己的日志，不串到 A。
        JsonNode bLogs = data(request(advisor, get("/api/orders/" + b.orderId() + "/logs"), 200));
        assertEquals(1, bLogs.get("page").asLong());
        assertEquals(20, bLogs.get("size").asInt());
        assertEquals(2, bLogs.get("total").asLong());
        for (JsonNode entry : bLogs.get("items")) {
            assertEquals(b.orderId(), entry.get("orderId").asLong());
            assertEquals(b.orderNo(), entry.get("orderNo").asText());
        }
        assertEquals(List.of("CREATE", "SUCCESS"), iterableToList(bLogs.get("items").findValuesAsText("action")));

        // 越界页仍属于该单，只返回空数组与真实 total。
        JsonNode beyond = data(request(trader, get("/api/orders/" + a.orderId() + "/logs?page=9&size=1"), 200));
        assertEquals(9, beyond.get("page").asLong());
        assertEquals(2, beyond.get("total").asLong());
        assertTrue(beyond.get("items").isEmpty());
        request(trader, get("/api/orders/" + a.orderId() + "/logs?page=0"), 400).andExpect(jsonPath("$.code").value(40000));
        request(trader, get("/api/orders/" + a.orderId() + "/logs?page=abc"), 400).andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders/" + a.orderId() + "/logs?size=0"), 400).andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders/" + a.orderId() + "/logs?size=101"), 400).andExpect(jsonPath("$.code").value(40000));
        request(advisor, get("/api/orders/999999/logs"), 404).andExpect(jsonPath("$.code").value(40400));
        request(trader, get("/api/orders/0/logs"), 400).andExpect(jsonPath("$.code").value(40000));

        // 独立新单模拟没有历史（测试库内删除）；空结果不是错误，也不借用别的订单日志。
        TradeOrderCreatedResult empty = create("T11-EMPTY", 104, "300.00", null);
        db.update("DELETE FROM operation_log WHERE order_id=?", empty.orderId());
        JsonNode emptyLogs = data(request(advisor, get("/api/orders/" + empty.orderId() + "/logs?page=1&size=20"), 200));
        assertEquals(0, emptyLogs.get("total").asLong());
        assertTrue(emptyLogs.get("items").isEmpty());
        assertEquals(1, emptyLogs.get("page").asLong());
        assertEquals(20, emptyLogs.get("size").asInt());

        // 模拟历史审计字段缺失：响应保留事实（空操作者/动作、null 时间），不补造成当前人或当前时间。
        db.update("INSERT INTO operation_log(order_id,actor,action,created_at) VALUES (?,?,?,NULL)", empty.orderId(), "", "");
        JsonNode missing = data(request(trader, get("/api/orders/" + empty.orderId() + "/logs"), 200));
        assertEquals(1, missing.get("total").asLong());
        JsonNode legacy = missing.get("items").get(0);
        assertEquals(empty.orderId(), legacy.get("orderId").asLong());
        assertEquals(empty.orderNo(), legacy.get("orderNo").asText());
        assertEquals("", legacy.get("actor").asText());
        assertEquals("", legacy.get("action").asText());
        assertTrue(legacy.get("occurredAt").isNull());
    }

    private TradeOrderCreatedResult create(String sourceId, int account, String amount, String remark) {
        return commands.createOrder(TradeOrderServiceTest.request(OrderSourceType.OPEN, sourceId, account,
                "api-" + UUID.randomUUID(), remark, List.of(subscribe("F01", amount))));
    }

    private void assertNoBusinessWrite(long id, String orderNo) {
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id));
        assertNull(db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id));
        assertEquals("PENDING", db.queryForObject("SELECT item_status FROM trade_item WHERE order_id=?", String.class, id));
        assertEquals(List.of("CREATE"), actions(id));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM operation_log WHERE order_id=? AND actor='trader'", Integer.class, id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE id=? AND order_no=?", Integer.class, id, orderNo));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class));
    }

    private List<String> actions(long orderId) {
        return db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id", String.class, orderId);
    }

    private static List<String> iterableToList(Iterable<String> values) {
        List<String> result = new ArrayList<>();
        values.forEach(result::add);
        return result;
    }

    private static List<String> iterableToList(java.util.Iterator<String> values) {
        List<String> result = new ArrayList<>();
        values.forEachRemaining(result::add);
        return result;
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private ResultActions request(String token, MockHttpServletRequestBuilder builder, int expected) throws Exception {
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return mvc.perform(builder).andExpect(status().is(expected));
    }

    private String login(String name) throws Exception {
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)", name, new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?", name, name);
        return data(request(null, post("/api/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", name, "password", password))), 200)).get("token").asText();
    }
}
