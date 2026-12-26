package com.jinweilan.trade;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:330[67]/jinweilan_test[?].*")
@Transactional
@Sql("/demo.sql")
class WorkflowTest {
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

    String login(String name) throws Exception {
        String password=UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)",name,
                new BCryptPasswordEncoder().encode(password));
        db.update("INSERT INTO sys_role(role_code) VALUES (?)",name);
        db.update("INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u,sys_role r WHERE username=? AND role_code=?",name,name);
        return request(null,"login",Map.of("username",name,"password",password),200).get("token").asText();
    }

    @BeforeEach void setup() throws Exception {
        advisor=login("advisor");
        trader=login("trader");
    }

    @Test void manualPortfolioChange() throws Exception {
        var original = Map.of("F01","0.45","F02","0.35","F05","0.20");
        var target = Map.of("F01","0.3","F02","0.4","F03","0.3");
        var draft = Map.of("portfolio",1,"weights",target,"original",original);
        String path = "portfolio-plans";
        request(trader,path+"/preview",draft,403);
        request(advisor,path+"/preview",Map.of("portfolio",1,"original",original,"weights",Map.of("F01","0.9")),409);
        request(advisor,path+"/preview",Map.of("portfolio",1,"original",original,"weights",Map.of("FAKE","1")),409);
        var preview = request(advisor,path+"/preview",draft,200);
        assertEquals("[102,103]",preview.get("excluded").toString());
        assertEquals(2,preview.get("rows").size());
        assertEquals(3000,preview.at("/rows/0/after/F03").asInt());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM trade_order",Integer.class));
        var body = Map.of("draft",draft,"requestId",UUID.randomUUID(),"previewHash",preview.get("previewHash").asText());
        request(trader,path,body,403);
        var ids = request(advisor,path,body,200);
        assertEquals(2,ids.size());
        assertEquals(ids,request(advisor,path,body,200));
        assertEquals(List.of(101,104),db.queryForList("SELECT account_id FROM trade_order ORDER BY account_id",Integer.class));
        assertEquals(List.of("F01","F02","F03"),db.queryForList("SELECT fund_code FROM portfolio_component ORDER BY fund_code",String.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM holding WHERE account_id=101 AND fund_code='F03'",Integer.class));
        for (var id : ids) {
            request(trader,"orders/"+id+"/decision",Map.of("scenario","SUCCESS"),200);
            var result = request(advisor,"orders/"+id+"/rebalance-result",null,200);
            assertEquals(0, result.get("remaining").asInt());
            assertEquals(3000, result.at("/rows/2/target").asInt());
            assertEquals(3000, result.at("/rows/2/actual").asInt());
        }
        for (int account : List.of(101,104)) {
            assertEquals(3000,db.queryForObject("SELECT amount FROM holding WHERE account_id=? AND fund_code='F03'",Integer.class,account));
            assertEquals(10000,db.queryForObject("SELECT SUM(amount) FROM holding WHERE account_id=?",Integer.class,account));
        }
    }

    @Test void staleManualPreview() throws Exception {
        var draft = Map.of("portfolio",1,"weights",Map.of("F01","1"),
                "original",Map.of("F01","0.45","F02","0.35","F05","0.20"));
        var preview = request(advisor,"portfolio-plans/preview",draft,200);
        db.update("UPDATE wealth_account SET cash=1 WHERE id=104");
        request(advisor,"portfolio-plans",Map.of("draft",draft,"requestId",UUID.randomUUID(),
                "previewHash",preview.get("previewHash").asText()),409);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rebalance_plan",Integer.class));
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM portfolio_component",Integer.class));
    }

    @Test void permissionsAndExecution() throws Exception {
        request(null,"workspace",null,401);
        request(advisor,"workspace",null,200);
        var plan=Map.of("scope","PORTFOLIO","subject",1,"requestId",UUID.randomUUID());
        request(trader,"plans",plan,403);
        var orders=request(advisor,"plans",plan,200);
        assertEquals(2,orders.size());
        assertEquals(orders,request(advisor,"plans",plan,200));
        assertEquals(List.of(101,104),db.queryForList("SELECT account_id FROM trade_order ORDER BY account_id",Integer.class));
        String first="orders/"+orders.get(0)+"/decision";
        request(advisor,first,Map.of("scenario","SUCCESS"),403);
        request(trader,first,Map.of("scenario","TIMEOUT"),409);
        request(trader,first,Map.of("scenario","SUCCESS"),200);
        request(trader,first,Map.of("scenario","SUCCESS"),409);
        assertEquals(4500,db.queryForObject("SELECT amount FROM holding WHERE account_id=101 AND fund_code='F01'",Integer.class));
        request(trader,"orders/"+orders.get(1)+"/decision",Map.of("scenario","PARTIAL"),200);
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM settlement",Integer.class));
        long failed=db.queryForObject("SELECT id FROM settlement WHERE outcome='FAIL'",Long.class);
        request(advisor,"corrections",Map.of("settlement",failed,"target","F02"),409);
        var correction=Map.of("settlement",failed,"target","F06");
        long resend=request(advisor,"corrections",correction,200).asLong();
        request(trader,"orders/"+resend+"/decision",Map.of("scenario","SUCCESS"),200);
        request(advisor,"corrections",correction,409);
        assertEquals(1000,db.queryForObject("SELECT amount FROM holding WHERE account_id=104 AND fund_code='F06'",Integer.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM correction_record",Integer.class));
    }

    @Test void isolatedAccountAndRejection() throws Exception {
        var plan=Map.of("scope","ACCOUNT","subject",103,"requestId",UUID.randomUUID());
        var ids=request(advisor,"plans",plan,200);
        assertEquals(1,ids.size());
        assertEquals("OPEN",db.queryForObject("SELECT kind FROM trade_order",String.class));
        request(trader,"orders/"+ids.get(0)+"/decision",Map.of("rejection","review"),200);
        var rejected = request(advisor,"orders/"+ids.get(0)+"/rebalance-result",null,200);
        assertEquals("现金", rejected.at("/rows/0/name").asText());
        assertEquals(10000, rejected.at("/rows/0/actual").asInt());
        assertEquals(10000, rejected.get("remaining").asInt());
        assertEquals(0, rejected.get("executed").asInt());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM settlement",Integer.class));
        var next=request(advisor,"plans",Map.of("scope","ACCOUNT","subject",102,"requestId",UUID.randomUUID()),200);
        request(trader,"orders/"+next.get(0)+"/decision",Map.of("scenario","FAIL"),200);
        assertEquals(5000,db.queryForObject("SELECT amount FROM holding WHERE account_id=102 AND fund_code='F03'",Integer.class));
    }
}

