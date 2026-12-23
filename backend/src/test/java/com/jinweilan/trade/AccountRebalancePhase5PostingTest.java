package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 账户调仓 Phase 5 记账回归：持仓/现金只能由唯一执行入账路径在成功回执上划转一次。
 * 验证全成功、部分成功、重复决策和并发重复决策下资产不重复变动；并发回执由 D 的
 * SettlementReceipts 与数据库唯一约束统一拦截，数据库兜底失败时不得留下第二次资产变动。
 * 本类只依赖当前已合入的 A Phase 3 决策契约，A Phase 5 合并后同一组断言继续适用。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts={"/cleanup-test.sql","/demo.sql"}),
        @Sql(scripts="/cleanup-test.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class AccountRebalancePhase5PostingTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired Decisions decisions;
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

    long plan(int account) throws Exception {
        return request(advisor,"plans",Map.of("scope","ACCOUNT","subject",account,
                "requestId",UUID.randomUUID()),200).get(0).asLong();
    }

    int settlementCount() {
        return db.queryForObject("SELECT COUNT(*) FROM settlement",Integer.class);
    }

    List<String> actions(long orderId) {
        return db.queryForList("SELECT action FROM operation_log WHERE order_id=? ORDER BY id",String.class,orderId);
    }

    private record Item(long id,String source,String target,BigDecimal amount) {}

    List<Item> items(long orderId) {
        return db.query("SELECT id,source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id",
                (rs,i)->new Item(rs.getLong("id"),rs.getString("source_code"),rs.getString("target_code"),
                        rs.getBigDecimal("amount")),orderId);
    }

    @Test void successPostsEveryLegOnceAndRepeatDecisionCannotPostAgain() throws Exception {
        var before=holdings(102);
        assertEquals(0,BigDecimal.ZERO.compareTo(cash(102)));
        long orderId=plan(102);
        int itemCount=items(orderId).size();
        assertEquals(3,itemCount);

        assertEquals("SUCCESS",request(trader,"orders/"+orderId+"/decision",
                Map.of("scenario","SUCCESS"),200).asText());
        assertEquals("SUCCESS",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,orderId));
        assertEquals(itemCount,settlementCount());
        assertEquals(itemCount,db.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE outcome='SUCCESS' AND executed>0",Integer.class));
        var posted=holdings(102);
        assertAmount("4500",posted.get("F01"));
        assertAmount("3500",posted.get("F02"));
        assertAmount("2000",posted.get("F05"));
        assertFalse(posted.containsKey("F03"),"调出的旧持仓应清零");
        assertAmount("0",cash(102));
        assertNotEquals(before,posted);

        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","SUCCESS"),409);
        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","FAIL"),409);
        assertEquals(posted,holdings(102),"重复决策不得重复划转持仓");
        assertAmount("0",cash(102));
        assertEquals(itemCount,settlementCount(),"重复决策不得新增交割记录");
        assertEquals(List.of("CREATE","SUCCESS"),actions(orderId));
    }

    @Test void partialSuccessPostsOnlySuccessfulLegAndReplayCannotPostAgain() throws Exception {
        Map<String,BigDecimal> before=holdings(102);
        BigDecimal beforeCash=cash(102);
        long orderId=plan(102);
        List<Item> legs=items(orderId);
        assertEquals(3,legs.size());

        assertEquals("PARTIAL",request(trader,"orders/"+orderId+"/decision",
                Map.of("scenario","PARTIAL"),200).asText());
        assertEquals("PARTIAL",db.queryForObject("SELECT status FROM trade_order WHERE id=?",
                String.class,orderId));
        assertEquals(3,settlementCount());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM settlement WHERE outcome='SUCCESS'",Integer.class));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM settlement WHERE outcome='FAIL' AND executed=0",Integer.class));
        assertEquals("SUCCESS",db.queryForObject("SELECT item_status FROM trade_item WHERE id=?",
                String.class,legs.get(0).id()));
        assertEquals("FAIL",db.queryForObject("SELECT item_status FROM trade_item WHERE id=?",
                String.class,legs.get(1).id()));

        Map<String,BigDecimal> expected=new TreeMap<>(before);
        BigDecimal expectedCash=beforeCash;
        Item first=legs.get(0);
        if (first.source()==null) {
            expectedCash=expectedCash.subtract(first.amount());
        } else {
            BigDecimal left=expected.get(first.source()).subtract(first.amount());
            if (left.signum()<=0) expected.remove(first.source()); else expected.put(first.source(),left);
        }
        expected.merge(first.target(),first.amount(),BigDecimal::add);
        assertEquals(expected,holdings(102),"部分成功只应划转第一条成功回执");
        assertEquals(0,expectedCash.compareTo(cash(102)),"失败腿不得扣减现金");

        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","PARTIAL"),409);
        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","SUCCESS"),409);
        assertEquals(expected,holdings(102),"重复回执不得再次划转");
        assertEquals(0,expectedCash.compareTo(cash(102)));
        assertEquals(3,settlementCount());
        assertEquals(List.of("CREATE","PARTIAL"),actions(orderId));
    }

    @Test void concurrentDuplicateDecisionsPostOnceAndLoseSideIsConflict() throws Exception {
        Map<String,BigDecimal> before=holdings(103);
        assertTrue(before.isEmpty(),"103 应为空仓现金账户");
        assertAmount("10000",cash(103));
        long orderId=plan(103);

        List<Object> outcomes=runTogether(
                () -> decisions.decide(orderId,"trader",TradingGateway.Scenario.SUCCESS,null),
                () -> decisions.decide(orderId,"trader",TradingGateway.Scenario.SUCCESS,null));
        assertEquals(1,outcomes.stream().filter("SUCCESS"::equals).count(),
                "同一交易单仅允许一次成功决策: "+describe(outcomes));
        ResponseStatusException loser=outcomes.stream().filter(ResponseStatusException.class::isInstance)
                .map(ResponseStatusException.class::cast).findFirst().orElseThrow();
        assertEquals(HttpStatus.CONFLICT,loser.getStatusCode());

        var posted=holdings(103);
        assertAmount("4500",posted.get("F01"));
        assertAmount("3500",posted.get("F02"));
        assertAmount("2000",posted.get("F05"));
        assertAmount("0",cash(103));
        assertEquals(3,settlementCount(),"并发重复决策只允许一套交割记录");
        assertEquals(List.of("CREATE","SUCCESS"),actions(orderId));
        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","SUCCESS"),409);
        assertEquals(posted,holdings(103));
        assertEquals(3,settlementCount());
    }

    @Test void duplicateReceiptRowIsRejectedByUniqueConstraintWithoutAssetChange() throws Exception {
        long orderId=plan(103);
        request(trader,"orders/"+orderId+"/decision",Map.of("scenario","SUCCESS"),200);
        var posted=holdings(103);
        assertAmount("0",cash(103));
        assertEquals(3,settlementCount());
        Map<String,Object> receipt=db.queryForMap("""
                SELECT execution_id,item_id,outcome,executed,reason FROM settlement ORDER BY id LIMIT 1
                """);

        assertThrows(DataIntegrityViolationException.class, () -> db.update("""
                INSERT INTO settlement(execution_id,item_id,outcome,executed,reason) VALUES (?,?,?,?,?)
                """,receipt.get("execution_id"),receipt.get("item_id"),receipt.get("outcome"),
                receipt.get("executed"),receipt.get("reason")));
        assertEquals(3,settlementCount(),"重复回执必须被数据库唯一约束拒绝");
        assertEquals(posted,holdings(103),"重复回执失败后不得再次划转持仓");
        assertAmount("0",cash(103));
    }

    private List<Object> runTogether(Callable<?> first,Callable<?> second) throws Exception {
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch go=new CountDownLatch(1);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<Object> a=pool.submit(wrapped(ready,go,first));
            Future<Object> b=pool.submit(wrapped(ready,go,second));
            assertTrue(ready.await(10,TimeUnit.SECONDS),"both workers should be ready");
            go.countDown();
            return List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5,TimeUnit.SECONDS);
        }
    }

    private static Callable<Object> wrapped(CountDownLatch ready,CountDownLatch go,Callable<?> action) {
        return () -> {
            ready.countDown();
            if (!go.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("start gate timeout");
            try {
                return action.call();
            } catch (ResponseStatusException e) {
                return e;
            }
        };
    }

    private static List<String> describe(List<Object> outcomes) {
        List<String> result=new ArrayList<>();
        for (Object outcome : outcomes) {
            if (outcome instanceof ResponseStatusException e) result.add("冲突: "+e.getReason());
            else result.add(String.valueOf(outcome));
        }
        return result;
    }

    private static void assertAmount(String expected,BigDecimal actual) {
        assertNotNull(actual,"asset amount should exist");
        assertEquals(0,new BigDecimal(expected).compareTo(actual),
                () -> "expected "+expected+" but was "+actual);
    }
}
