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

/**
 * 账户调仓 Phase 4 集成回归：真实 HTTP 走通 计划创建 → 交易单状态查询反馈 → 交易员执行/驳回，
 * 验证制单不改实际持仓、驳回/失败不改持仓、成功只交割一次，并且页面使用的状态查询接口同步最新状态。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts={"/cleanup-test.sql","/demo.sql"}),
        @Sql(scripts="/cleanup-test.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class AccountRebalancePhase4IntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String advisor, trader;

    JsonNode request(String token,String path,Object body,int expected) throws Exception {
        var req=body==null?get("/api/"+path):post("/api/"+path).contentType("application/json")
                .content(json.writeValueAsBytes(body));
        if (token!=null) req.header("Authorization","Bearer "+token);
        var result=mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return json.readTree(result.getResponse().getContentAsByteArray()).path("data");
    }

    String login(String role) throws Exception {
        String password=UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)",role,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)",role);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",role,role);
        return request(null,"login",Map.of("username",role,"password",password),200).get("token").asText();
    }

    @BeforeEach void setup() throws Exception {
        advisor=login("advisor");
        trader=login("trader");
    }

    Map<String,BigDecimal> holdings(int account) {
        Map<String,BigDecimal> result=new TreeMap<>();
        db.query("SELECT fund_code,amount FROM holding WHERE account_id=? AND amount>0",
                rs -> { result.put(rs.getString("fund_code"),rs.getBigDecimal("amount")); },account);
        return result;
    }

    BigDecimal cash(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?",BigDecimal.class,account);
    }

    JsonNode orderList(int account) throws Exception {
        return request(advisor,"orders?sourceType=ACCOUNT_REBALANCE&accountId="+account
                +"&page=1&size=20",null,200);
    }

    JsonNode preview(int account) throws Exception {
        return request(advisor,"account-rebalances/"+account+"/preview",null,200);
    }

    @Test void planCreationIsPendingAndSuccessUpdatesAssetsOnce() throws Exception {
        var before=holdings(102);
        var beforeCash=cash(102);
        var ids=request(advisor,"plans",Map.of("scope","ACCOUNT","subject",102,
                "requestId",UUID.randomUUID()),200);
        assertEquals(1,ids.size());
        long orderId=ids.get(0).asLong();

        assertEquals("PENDING",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,orderId));
        assertEquals("REBALANCE",db.queryForObject("SELECT kind FROM trade_order WHERE id=?",
                String.class,orderId));
        int itemCount=db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=?",
                Integer.class,orderId);
        assertTrue(itemCount>0);
        assertEquals(before,holdings(102),"计划创建不得改变实际持仓");
        assertEquals(0,beforeCash.compareTo(cash(102)),"计划创建不得改变现金");

        var pendingPreview=preview(102);
        assertTrue(pendingPreview.get("hasPendingOrder").asBoolean());
        assertFalse(pendingPreview.get("executable").asBoolean());
        assertTrue(pendingPreview.get("issues").toString().contains("账户 102 有待处理交易单"));

        var pendingOrders=orderList(102);
        assertEquals(1,pendingOrders.get("total").asInt());
        assertEquals(orderId,pendingOrders.get("items").get(0).get("id").asLong());
        assertEquals("PENDING",pendingOrders.get("items").get(0).get("status").asText());

        assertEquals("SUCCESS",request(trader,"orders/"+orderId+"/decision",
                Map.of("scenario","SUCCESS"),200).asText());
        assertEquals("SUCCESS",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,orderId));
        assertEquals(itemCount,db.queryForObject("SELECT COUNT(*) FROM settlement WHERE outcome='SUCCESS'",
                Integer.class));
        var after=holdings(102);
        assertEquals(0,after.get("F01").compareTo(new BigDecimal("4500")));
        assertEquals(0,after.get("F02").compareTo(new BigDecimal("3500")));
        assertEquals(0,after.get("F05").compareTo(new BigDecimal("2000")));
        assertFalse(after.containsKey("F03"),"调出的旧持仓应清零");
        assertEquals(0,new BigDecimal("0").compareTo(cash(102)));

        var donePreview=preview(102);
        assertFalse(donePreview.get("hasPendingOrder").asBoolean());
        assertFalse(donePreview.get("executable").asBoolean());
        assertEquals(0,donePreview.get("trades").size());
        assertTrue(donePreview.get("issues").toString().contains("无需调仓"));
        var doneOrders=orderList(102);
        assertEquals("SUCCESS",doneOrders.get("items").get(0).get("status").asText());

        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","SUCCESS"),409);
        assertEquals(after,holdings(102),"重复决策不得重复交割");
        assertEquals("SUCCESS",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,orderId));
    }

    @Test void rejectionAndFailureReleaseAccountWithoutChangingAssets() throws Exception {
        var before101=holdings(101);
        var before102=holdings(102);
        var cash101=cash(101);
        var cash102=cash(102);

        var rejected=request(advisor,"plans",Map.of("scope","ACCOUNT","subject",101,
                "requestId",UUID.randomUUID()),200).get(0).asLong();
        var pendingPreview=preview(101);
        assertTrue(pendingPreview.get("hasPendingOrder").asBoolean());
        assertFalse(pendingPreview.get("executable").asBoolean());
        assertEquals(before101,holdings(101),"驳回前制单不改持仓");
        assertEquals("REJECTED",request(trader,"orders/"+rejected+"/decision",
                Map.of("rejection","复核不通过"),200).asText());
        assertEquals(before101,holdings(101),"驳回不改持仓");
        assertEquals(0,cash101.compareTo(cash(101)),"驳回不改现金");
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM settlement",Integer.class));
        assertEquals("REJECTED",orderList(101).get("items").get(0).get("status").asText());
        var released=preview(101);
        assertFalse(released.get("hasPendingOrder").asBoolean());
        assertTrue(released.get("executable").asBoolean());
        assertTrue(released.get("trades").size()>0);

        var next=request(advisor,"plans",Map.of("scope","ACCOUNT","subject",101,
                "requestId",UUID.randomUUID()),200);
        assertEquals(1,next.size());
        assertEquals("PENDING",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,next.get(0).asLong()));

        var failed=request(advisor,"plans",Map.of("scope","ACCOUNT","subject",102,
                "requestId",UUID.randomUUID()),200).get(0).asLong();
        int failedItems=db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=?",
                Integer.class,failed);
        assertEquals("FAIL",request(trader,"orders/"+failed+"/decision",
                Map.of("scenario","FAIL"),200).asText());
        assertEquals("FAIL",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,failed));
        assertEquals(failedItems,db.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE outcome='FAIL' AND executed=0",Integer.class));
        assertEquals(before102,holdings(102),"执行失败不改持仓");
        assertEquals(0,cash102.compareTo(cash(102)),"执行失败不改现金");
        assertEquals("FAIL",orderList(102).get("items").get(0).get("status").asText());
        var released102=preview(102);
        assertFalse(released102.get("hasPendingOrder").asBoolean());
        assertTrue(released102.get("executable").asBoolean());
        assertTrue(released102.get("trades").size()>0);
    }
}
