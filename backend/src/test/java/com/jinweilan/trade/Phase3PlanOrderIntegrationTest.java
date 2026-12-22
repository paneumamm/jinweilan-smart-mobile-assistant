package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.order.dto.CreatePlanOrdersRequest;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.dto.PlanAccountOrderRequest;
import com.jinweilan.trade.modules.order.enums.OrderKind;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.enums.PlanScope;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlGroup;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.TradeOrderServiceTest.convert;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3 T01/T03/T07 及历史无指纹兼容的真实隔离库验收。不使用测试级事务，观察提交/回滚后真实行数。
 * 每组测试独立清理+演示数据；未对开发库执行任何写入式验收。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts = {"/cleanup-test.sql", "/demo.sql"}),
        @Sql(scripts = "/cleanup-test.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class Phase3PlanOrderIntegrationTest {
    @Autowired Plans plans;
    @Autowired TradeOrderCommandService commands;
    @Autowired Decisions decisions;
    @Autowired JdbcTemplate db;

    @Test
    void t01_standardPortfolioPlanCreatesOnly101And104AndSameRequestReplaysOriginalIds() {
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        UUID key = UUID.randomUUID();
        String planId = key.toString();
        List<Long> ids = plans.create("PORTFOLIO", 1, key, "advisor");
        assertEquals(2, ids.size());
        assertEquals(List.of(101, 104), db.queryForList(
                "SELECT account_id FROM trade_order WHERE plan_id=? ORDER BY account_id", Integer.class, planId));
        assertEquals(List.of(101, 104), db.queryForList(
                "SELECT account_id FROM rebalance_plan_account WHERE plan_id=? ORDER BY account_id", Integer.class, planId));
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals(0, count("settlement"));
        List<Map<String, Object>> orders = db.queryForList("""
                SELECT id,account_id,plan_id,kind,source_type,source_id,status,total_amount,created_by,idempotency_key
                FROM trade_order ORDER BY account_id
                """);
        for (Map<String, Object> order : orders) {
            int account = ((Number) order.get("account_id")).intValue();
            assertEquals(planId, order.get("plan_id"));
            assertEquals(planId, order.get("source_id"));
            assertEquals(planId, order.get("idempotency_key"));
            assertEquals("PORTFOLIO_REBALANCE", order.get("source_type"));
            assertEquals("REBALANCE", order.get("kind"));
            assertEquals("PENDING", order.get("status"));
            assertEquals("advisor", order.get("created_by"));
            String expectedTotal = account == 101 ? "2500.00" : "4500.00";
            assertAmount(expectedTotal, (BigDecimal) order.get("total_amount"));
            assertEquals(0, new BigDecimal(expectedTotal).compareTo(db.queryForObject(
                    "SELECT SUM(amount) FROM trade_item WHERE order_id=?", BigDecimal.class, order.get("id"))));
            assertEquals(account == 101 ? 1 : 2, db.queryForObject(
                    "SELECT COUNT(*) FROM trade_item WHERE order_id=?", Integer.class, order.get("id")));
            assertEquals(1, db.queryForObject(
                    "SELECT COUNT(*) FROM operation_log WHERE order_id=? AND action='CREATE' AND actor='advisor'",
                    Integer.class, order.get("id")));
        }
        Map<String, Object> firstLeg = db.queryForMap("""
                SELECT i.source_code,i.target_code,i.amount,i.trade_direction,i.reference_net_value,
                       CAST(i.reference_net_value_date AS CHAR) nav_date,i.trade_quantity
                FROM trade_item i JOIN trade_order o ON o.id=i.order_id WHERE o.account_id=101
                """);
        assertEquals("F02", firstLeg.get("source_code"));
        assertEquals("F01", firstLeg.get("target_code"));
        assertEquals("CONVERT", firstLeg.get("trade_direction"));
        assertAmount("2500.00", (BigDecimal) firstLeg.get("amount"));
        assertAmount("1.2356", (BigDecimal) firstLeg.get("reference_net_value"));
        assertEquals("2026-12-18", firstLeg.get("nav_date"));
        assertAmount("2023.3085", (BigDecimal) firstLeg.get("trade_quantity"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());

        List<Long> replay = plans.create("PORTFOLIO", 1, key, "advisor");
        assertEquals(ids, replay);
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));

        // 同组合的 102、103 均不在原计划登记范围，不能凭 portfolio_id 相同追加。
        expect(HttpStatus.CONFLICT, "不在来源调仓计划确定的范围内", () -> commands.createOrder(request(
                OrderSourceType.PORTFOLIO_REBALANCE, planId, 102, "t01-append-102", null,
                List.of(convert("F03", "F01", "100.00")))));
        expect(HttpStatus.CONFLICT, "不在来源调仓计划确定的范围内", () -> commands.createOrder(request(
                OrderSourceType.PORTFOLIO_REBALANCE, planId, 103, "t01-append-103", null,
                List.of(subscribe("F01", "100.00")))));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id IN (102,103)", Integer.class));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());
    }

    @Test
    void t03_account102RebalanceAndAccount103CashOpeningKeepTypesPlansAmountsAndReplay() {
        List<Map<String, Object>> holdingsBefore = holdings();
        List<Map<String, Object>> cashBefore = cash();
        UUID key102 = UUID.randomUUID();
        List<Long> ids102 = plans.create("ACCOUNT", 102, key102, "advisor");
        assertEquals(1, ids102.size());
        long id102 = ids102.getFirst();
        Map<String, Object> order102 = db.queryForMap("SELECT * FROM trade_order WHERE id=?", id102);
        assertEquals(102, ((Number) order102.get("account_id")).intValue());
        assertEquals(key102.toString(), order102.get("plan_id"));
        assertEquals(key102.toString(), order102.get("source_id"));
        assertEquals("ACCOUNT_REBALANCE", order102.get("source_type"));
        assertEquals("REBALANCE", order102.get("kind"));
        assertEquals("PENDING", order102.get("status"));
        assertAmount("6500.00", (BigDecimal) order102.get("total_amount"));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=?", Integer.class, id102));
        assertEquals(0, new BigDecimal("6500.00").compareTo(db.queryForObject(
                "SELECT SUM(amount) FROM trade_item WHERE order_id=?", BigDecimal.class, id102)));
        assertEquals(List.of(102), db.queryForList(
                "SELECT account_id FROM rebalance_plan_account WHERE plan_id=? ORDER BY account_id", Integer.class, key102.toString()));
        assertEquals(ids102, plans.create("ACCOUNT", 102, key102, "advisor"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE plan_id=?", Integer.class, key102.toString()));

        UUID key103 = UUID.randomUUID();
        List<Long> ids103 = plans.create("ACCOUNT", 103, key103, "advisor");
        assertEquals(1, ids103.size());
        long id103 = ids103.getFirst();
        Map<String, Object> order103 = db.queryForMap("SELECT * FROM trade_order WHERE id=?", id103);
        assertEquals(103, ((Number) order103.get("account_id")).intValue());
        assertEquals(key103.toString(), order103.get("plan_id"));
        assertEquals(key103.toString(), order103.get("source_id"));
        assertEquals("OPEN", order103.get("kind"));
        assertEquals("OPEN", order103.get("source_type"));
        assertEquals("PENDING", order103.get("status"));
        assertAmount("10000.00", (BigDecimal) order103.get("total_amount"));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=?", Integer.class, id103));
        assertEquals(3, db.queryForObject("""
                SELECT COUNT(*) FROM trade_item WHERE order_id=? AND trade_direction='SUBSCRIBE'
                  AND source_code IS NULL AND target_code IN ('F01','F02','F05')
                """, Integer.class, id103));
        assertEquals(List.of(103), db.queryForList(
                "SELECT account_id FROM rebalance_plan_account WHERE plan_id=? ORDER BY account_id", Integer.class, key103.toString()));
        assertEquals(ids103, plans.create("ACCOUNT", 103, key103, "advisor"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE plan_id=?", Integer.class, key103.toString()));
        assertEquals(2, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(6, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());

        // 102 的单户计划不得挂入同组合 101；错误主体同样在落库前拒绝且无残留。
        expect(HttpStatus.BAD_REQUEST, "来源账户调仓计划与财富账户不匹配", () -> commands.createOrder(request(
                OrderSourceType.ACCOUNT_REBALANCE, key102.toString(), 101, "t03-wrong-account", null,
                List.of(convert("F02", "F01", "100.00")))));
        String wrongPortfolioKey = UUID.randomUUID().toString();
        expect(HttpStatus.BAD_REQUEST, "财富账户不属于来源组合调仓计划的范围", () -> commands.createPlanOrders(
                new CreatePlanOrdersRequest(PlanScope.PORTFOLIO, 2, "advisor", UUID.fromString(wrongPortfolioKey),
                        List.of(new PlanAccountOrderRequest(101, OrderKind.REBALANCE, List.of(convert("F02", "F01", "100.00")))))));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM rebalance_plan WHERE id=?", Integer.class, wrongPortfolioKey));
        assertEquals(2, count("rebalance_plan"));
        assertEquals(2, count("trade_order"));
        assertEquals(6, count("trade_item"));
        assertEquals(holdingsBefore, holdings());
        assertEquals(cashBefore, cash());
    }

    @Test
    void t07_rejectedPlanReplaysOriginalAndNewKeyCannotAppendButNewPlanIsIndependent() {
        UUID oldKey = UUID.randomUUID();
        String oldPlan = oldKey.toString();
        List<Long> oldIds = plans.create("PORTFOLIO", 1, oldKey, "advisor");
        assertEquals(2, oldIds.size());
        long id101 = db.queryForObject("SELECT id FROM trade_order WHERE plan_id=? AND account_id=101", Long.class, oldPlan);
        long id104 = db.queryForObject("SELECT id FROM trade_order WHERE plan_id=? AND account_id=104", Long.class, oldPlan);
        assertEquals("REJECTED", decisions.decide(id101, "trader", null, "重新评估组合配置"));
        assertEquals("REJECTED", decisions.decide(id104, "trader", null, "风险等级不匹配"));
        assertEquals("REJECTED", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id101));
        assertEquals("REJECTED", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id104));
        assertEquals("重新评估组合配置", db.queryForObject("SELECT rejection FROM trade_order WHERE id=?", String.class, id101));

        List<Long> replay = plans.create("PORTFOLIO", 1, oldKey, "advisor");
        assertEquals(oldIds, replay);
        assertEquals(1, count("rebalance_plan"));
        assertEquals(2, count("rebalance_plan_account"));
        assertEquals(2, count("trade_order"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE status='PENDING'", Integer.class));
        assertEquals("REJECTED", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id101));
        assertEquals("REJECTED", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id104));

        // 已驳回终态不再 PENDING，但原计划该账户已有单：换新键也不能追加/重建。
        expect(HttpStatus.CONFLICT, "来源计划已为该账户制单，不能重复追加", () -> commands.createOrder(request(
                OrderSourceType.PORTFOLIO_REBALANCE, oldPlan, 101, "t07-new-key-old-plan", null,
                List.of(convert("F02", "F01", "2500.00")))));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(1, count("rebalance_plan"));

        // 新 requestId 是独立计划：原两单仍保留且已驳回，新计划重新匹配原持仓并生成两张新 PENDING 单。
        UUID newKey = UUID.randomUUID();
        List<Long> newIds = plans.create("PORTFOLIO", 1, newKey, "advisor");
        assertEquals(2, newIds.size());
        assertTrue(newIds.stream().noneMatch(oldIds::contains));
        assertEquals(2, count("rebalance_plan"));
        assertEquals(4, count("rebalance_plan_account"));
        assertEquals(4, count("trade_order"));
        assertEquals(6, count("trade_item"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE plan_id=? AND status='PENDING'",
                Integer.class, newKey.toString()));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE plan_id=? AND status='REJECTED'",
                Integer.class, oldPlan));
        assertEquals(newIds, plans.create("PORTFOLIO", 1, newKey, "advisor"));
        assertEquals(4, count("trade_order"));
    }

    @Test
    void historicalPlanOrdersWithoutFingerprintReplaySameContentAndRejectDifferentContent() {
        UUID key = UUID.randomUUID();
        String planId = key.toString();
        List<Long> ids = plans.create("PORTFOLIO", 1, key, "advisor");
        long id101 = db.queryForObject("SELECT id FROM trade_order WHERE plan_id=? AND account_id=101", Long.class, planId);
        db.update("UPDATE trade_order SET idempotency_hash=NULL WHERE id=?", id101);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE id=? AND idempotency_hash IS NULL",
                Integer.class, id101));

        assertEquals(ids, plans.create("PORTFOLIO", 1, key, "advisor"));
        TradeOrderCreatedResult replay = commands.createOrder(request(OrderSourceType.PORTFOLIO_REBALANCE, planId,
                101, planId, null, List.of(convert("F02", "F01", "2500.00"))));
        assertTrue(replay.duplicate());
        assertEquals(id101, replay.orderId());
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));

        expect(HttpStatus.CONFLICT, "幂等标识已用于不同的创建请求", () -> commands.createOrder(request(
                OrderSourceType.PORTFOLIO_REBALANCE, planId, 101, planId, null,
                List.of(convert("F02", "F01", "2600.00")))));
        assertEquals(2, count("trade_order"));
        assertEquals(3, count("trade_item"));
        assertEquals(2, count("operation_log"));
        assertEquals("PENDING", db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, id101));
    }

    private List<Map<String, Object>> holdings() {
        return db.queryForList("SELECT account_id,fund_code,amount FROM holding ORDER BY account_id,fund_code");
    }

    private List<Map<String, Object>> cash() {
        return db.queryForList("SELECT id,cash FROM wealth_account ORDER BY id");
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertNotNull(actual, "amount should exist");
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private static ResponseStatusException expect(HttpStatus status, String reasonPart, Executable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, error.getStatusCode(), () -> "unexpected status, reason=" + error.getReason());
        assertNotNull(error.getReason());
        assertTrue(error.getReason().contains(reasonPart),
                () -> "expected reason containing [" + reasonPart + "] but was [" + error.getReason() + "]");
        return error;
    }
}
