package com.jinweilan.trade;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalancePreviewService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
 * 账户调仓 Phase 6 回归：资金不足/持仓异常事务回滚、无差异与零资产账户、精度与尾差、
 * 交易限制与金额上限口径、预览只读与权限。全部使用隔离测试库与真实 HTTP 链路。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@SqlGroup({
        @Sql(scripts={"/cleanup-test.sql","/demo.sql"}),
        @Sql(scripts="/cleanup-test.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
})
class AccountRebalancePhase6Test {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999.99");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired AccountRebalancePreviewService previews;
    String advisor, trader;

    private String raw(String token, String path, Object body, int expected) throws Exception {
        var req = body == null ? get("/api/" + path) : post("/api/" + path).contentType("application/json")
                .content(json.writeValueAsBytes(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        var result = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private JsonNode request(String token, String path, Object body, int expected) throws Exception {
        return json.readTree(raw(token, path, body, expected)).path("data");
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

    @BeforeEach void setup() throws Exception {
        advisor = login("advisor");
        trader = login("trader");
    }

    private Map<String, BigDecimal> holdings(int account) {
        Map<String, BigDecimal> result = new TreeMap<>();
        db.query("SELECT fund_code,amount FROM holding WHERE account_id=? AND amount>0",
                rs -> { result.put(rs.getString("fund_code"), rs.getBigDecimal("amount")); }, account);
        return result;
    }

    private BigDecimal cash(int account) {
        return db.queryForObject("SELECT cash FROM wealth_account WHERE id=?", BigDecimal.class, account);
    }

    private long plan(int account) throws Exception {
        return request(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", account,
                "requestId", UUID.randomUUID()), 200).get(0).asLong();
    }

    private JsonNode preview(int account) throws Exception {
        return request(advisor, "account-rebalances/" + account + "/preview", null, 200);
    }

    private JsonNode row(JsonNode preview, String code) {
        for (JsonNode row : preview.get("rows")) {
            if (code.equals(row.get("fundCode").asText())) return row;
        }
        throw new AssertionError("缺少行: " + code);
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private String orderStatus(long orderId) {
        return db.queryForObject("SELECT status FROM trade_order WHERE id=?", String.class, orderId);
    }

    private int pendingItems(long orderId) {
        return db.queryForObject("SELECT COUNT(*) FROM trade_item WHERE order_id=? AND item_status='PENDING'",
                Integer.class, orderId);
    }

    @Test void noDifferenceAndZeroAssetAccountsReportIssuesWithoutOrders() throws Exception {
        db.update("UPDATE holding SET amount=4500 WHERE account_id=104 AND fund_code='F01'");
        db.update("UPDATE holding SET amount=3500 WHERE account_id=104 AND fund_code='F02'");
        db.update("UPDATE holding SET amount=2000 WHERE account_id=104 AND fund_code='F05'");
        var same = preview(104);
        assertEquals("NONE", same.get("kind").asText());
        assertFalse(same.get("executable").asBoolean());
        assertTrue(same.get("issues").toString().contains("当前持仓与目标配置无差异，无需调仓"));
        assertTrue(same.get("trades").isEmpty());
        String noDiffBody = raw(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 104,
                "requestId", UUID.randomUUID()), 409);
        assertTrue(noDiffBody.contains("没有匹配且需要调整的账户"));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("trade_order"));

        db.update("UPDATE wealth_account SET cash=0 WHERE id=103");
        var empty = preview(103);
        assertEquals("NONE", empty.get("kind").asText());
        assertFalse(empty.get("executable").asBoolean());
        assertTrue(empty.get("issues").toString().contains("账户资产为 0，无需调仓"));
        assertEquals(0, BigDecimal.ZERO.compareTo(empty.get("cashWeight").decimalValue()));
        for (String code : List.of("F01", "F02", "F05")) {
            JsonNode row = row(empty, code);
            assertEquals("MISSING", row.get("status").asText(), "零资产目标基金不应显示为已平衡: " + code);
            assertEquals(0, BigDecimal.ZERO.compareTo(row.get("actualAmount").decimalValue()));
            assertEquals(0, BigDecimal.ZERO.compareTo(row.get("targetAmount").decimalValue()));
        }
        String zeroBody = raw(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 103,
                "requestId", UUID.randomUUID()), 409);
        assertTrue(zeroBody.contains("没有匹配且需要调整的账户"));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("trade_order"));
    }

    @Test void insufficientCashAfterPlanRollsBackAndOrderCanRetry() throws Exception {
        Map<String, BigDecimal> before = holdings(103);
        long orderId = plan(103);
        assertEquals("PENDING", orderStatus(orderId));
        db.update("UPDATE wealth_account SET cash=100 WHERE id=103");

        String body = raw(trader, "orders/" + orderId + "/decision", Map.of("scenario", "SUCCESS"), 409);
        assertTrue(body.contains("可用现金不足"));
        assertEquals("PENDING", orderStatus(orderId));
        assertEquals(0, count("settlement"));
        assertEquals(3, pendingItems(orderId));
        assertEquals(1, count("operation_log"));
        assertEquals(0, new BigDecimal("100").compareTo(cash(103)));
        assertEquals(before, holdings(103));

        db.update("UPDATE wealth_account SET cash=10000 WHERE id=103");
        assertEquals("SUCCESS", request(trader, "orders/" + orderId + "/decision",
                Map.of("scenario", "SUCCESS"), 200).asText());
        assertEquals("SUCCESS", orderStatus(orderId));
        assertEquals(3, count("settlement"));
        var after = holdings(103);
        assertEquals(0, new BigDecimal("4500").compareTo(after.get("F01")));
        assertEquals(0, new BigDecimal("3500").compareTo(after.get("F02")));
        assertEquals(0, new BigDecimal("2000").compareTo(after.get("F05")));
        assertEquals(0, BigDecimal.ZERO.compareTo(cash(103)));
    }

    @Test void insufficientHoldingAfterPlanRollsBackAllLegsAndCanRetry() throws Exception {
        long orderId = plan(102);
        db.update("DELETE FROM holding WHERE account_id=102 AND fund_code='F03'");

        String body = raw(trader, "orders/" + orderId + "/decision", Map.of("scenario", "SUCCESS"), 409);
        assertTrue(body.contains("持仓已变化，无法划出"));
        assertEquals("PENDING", orderStatus(orderId));
        assertEquals(0, count("settlement"));
        assertEquals(3, pendingItems(orderId));
        assertEquals(1, count("operation_log"));
        var rolledBack = holdings(102);
        assertEquals(0, new BigDecimal("5000").compareTo(rolledBack.get("F02")));
        assertFalse(rolledBack.containsKey("F01"), "先前已成功的转入也必须随事务回滚");
        assertFalse(rolledBack.containsKey("F03"));
        assertFalse(rolledBack.containsKey("F05"));
        assertEquals(0, BigDecimal.ZERO.compareTo(cash(102)));

        db.update("INSERT INTO holding(account_id,fund_code,amount) VALUES (102,'F03',5000)");
        assertEquals("SUCCESS", request(trader, "orders/" + orderId + "/decision",
                Map.of("scenario", "SUCCESS"), 200).asText());
        var after = holdings(102);
        assertFalse(after.containsKey("F03"));
        assertEquals(0, new BigDecimal("4500").compareTo(after.get("F01")));
        assertEquals(0, new BigDecimal("3500").compareTo(after.get("F02")));
        assertEquals(0, new BigDecimal("2000").compareTo(after.get("F05")));
    }

    @Test void precisionUsesFloorAndLastFundAbsorbsResidue() throws Exception {
        db.update("UPDATE portfolio_component SET weight=0.3333333333 WHERE portfolio_id=1 AND fund_code='F01'");
        db.update("UPDATE portfolio_component SET weight=0.3333333333 WHERE portfolio_id=1 AND fund_code='F02'");
        db.update("UPDATE portfolio_component SET weight=0.3333333334 WHERE portfolio_id=1 AND fund_code='F05'");
        db.update("UPDATE wealth_account SET cash=100.01 WHERE id=103");

        int plansBefore = count("rebalance_plan");
        int ordersBefore = count("trade_order");
        int itemBefore = count("trade_item");
        int logsBefore = count("operation_log");
        var preview = preview(103);
        assertTrue(preview.get("executable").asBoolean());
        assertEquals("OPEN", preview.get("kind").asText());
        assertEquals(0, new BigDecimal("100.01").compareTo(preview.get("totalAssets").decimalValue()));
        assertTrue(preview.get("issues").isEmpty());

        BigDecimal f01 = row(preview, "F01").get("targetAmount").decimalValue();
        BigDecimal f02 = row(preview, "F02").get("targetAmount").decimalValue();
        BigDecimal f05 = row(preview, "F05").get("targetAmount").decimalValue();
        assertEquals(0, new BigDecimal("33.33").compareTo(f01));
        assertEquals(0, new BigDecimal("33.33").compareTo(f02));
        assertEquals(0, new BigDecimal("33.35").compareTo(f05), "最后一只基金吸收尾差");
        assertEquals(0, new BigDecimal("100.01").compareTo(f01.add(f02).add(f05)));
        // JSON 树默认按 DoubleNode 读取浮点数，会丢失 BigDecimal 精度尾零；金额精度直接校验服务返回值。
        var direct = previews.preview(103);
        var directF01 = direct.rows().stream().filter(r -> "F01".equals(r.fundCode())).findFirst().orElseThrow();
        var directF02 = direct.rows().stream().filter(r -> "F02".equals(r.fundCode())).findFirst().orElseThrow();
        var directF05 = direct.rows().stream().filter(r -> "F05".equals(r.fundCode())).findFirst().orElseThrow();
        assertEquals(2, directF01.targetAmount().scale());
        assertEquals(2, directF02.targetAmount().scale());
        assertEquals(2, directF05.targetAmount().scale());
        assertEquals(6, directF01.actualWeight().scale());
        assertEquals(6, directF01.deviationWeight().scale());

        assertEquals(3, preview.get("trades").size());
        assertEquals(3, direct.trades().size());
        BigDecimal tradeSum = BigDecimal.ZERO;
        for (JsonNode trade : preview.get("trades")) {
            assertTrue(!trade.has("source") || trade.get("source").isNull(), "空仓建仓只能使用现金");
            assertTrue(trade.get("quantity").decimalValue().signum() > 0);
            tradeSum = tradeSum.add(trade.get("amount").decimalValue());
        }
        for (var trade : direct.trades()) {
            assertEquals(2, trade.amount().scale());
            assertEquals(4, trade.quantity().scale());
        }
        assertEquals(0, new BigDecimal("100.01").compareTo(tradeSum));
        assertEquals(plansBefore, count("rebalance_plan"), "预览不得创建计划");
        assertEquals(ordersBefore, count("trade_order"), "预览不得创建交易单");
        assertEquals(itemBefore, count("trade_item"));
        assertEquals(logsBefore, count("operation_log"));

        db.update("UPDATE portfolio_component SET weight=0.45 WHERE portfolio_id=1 AND fund_code='F01'");
        db.update("UPDATE portfolio_component SET weight=0.35 WHERE portfolio_id=1 AND fund_code='F02'");
        db.update("UPDATE portfolio_component SET weight=0.20 WHERE portfolio_id=1 AND fund_code='F05'");
        db.update("UPDATE wealth_account SET cash=0.01 WHERE id=103");
        var tiny = preview(103);
        assertEquals("OPEN", tiny.get("kind").asText());
        assertTrue(tiny.get("executable").asBoolean());
        assertEquals(1, tiny.get("trades").size());
        assertEquals(0, new BigDecimal("0.01").compareTo(tiny.get("trades").get(0).get("amount").decimalValue()));
        for (String code : List.of("F01", "F02", "F05")) {
            assertEquals("MISSING", row(tiny, code).get("status").asText(),
                    "目标权重非零但金额舍入为零时不应显示为已平衡: " + code);
        }
    }

    @Test void restrictedFundsAndOrderAmountLimitAreReportedBeforeConfirm() throws Exception {
        db.update("UPDATE fund SET redemption_status='SUSPENDED' WHERE code='F03'");
        var suspended = preview(102);
        assertFalse(suspended.get("executable").asBoolean());
        assertTrue(suspended.get("issues").toString().contains("来源基金当前不可赎回: F03 (SUSPENDED)"));
        String suspendedBody = raw(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 102,
                "requestId", UUID.randomUUID()), 409);
        assertTrue(suspendedBody.contains("来源基金当前不可赎回: F03"));
        assertEquals(0, count("rebalance_plan"));
        assertEquals(0, count("trade_order"));
        db.update("UPDATE fund SET redemption_status='OPEN' WHERE code='F03'");

        db.update("UPDATE fund SET status='INACTIVE' WHERE code='F01'");
        var inactive = preview(102);
        assertFalse(inactive.get("executable").asBoolean());
        assertTrue(inactive.get("issues").toString().contains("基金已停用: F01"));
        String inactiveBody = raw(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 102,
                "requestId", UUID.randomUUID()), 409);
        assertTrue(inactiveBody.contains("基金已停用: F01"));
        db.update("UPDATE fund SET status='ACTIVE' WHERE code='F01'");

        db.update("DELETE FROM holding WHERE account_id=102");
        db.update("INSERT INTO holding(account_id,fund_code,amount) VALUES (102,'F03',?)", MAX_AMOUNT);
        db.update("INSERT INTO holding(account_id,fund_code,amount) VALUES (102,'F04',?)", MAX_AMOUNT);
        db.update("UPDATE fund SET net_value=99999999.9999 WHERE code IN ('F01','F02','F05')");
        var huge = preview(102);
        assertFalse(huge.get("executable").asBoolean(), "总金额超限的预览不得标记为可执行");
        assertEquals(List.of("交易单总金额超出允许范围"),
                json.convertValue(huge.get("issues"), json.getTypeFactory().constructCollectionType(List.class, String.class)));
        assertEquals(4, huge.get("trades").size());
        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode trade : huge.get("trades")) {
            assertTrue(trade.get("quantity").decimalValue().signum() > 0);
            total = total.add(trade.get("amount").decimalValue());
        }
        assertTrue(total.compareTo(MAX_AMOUNT) > 0);
        Map<String, BigDecimal> hugeHoldings = holdings(102);
        String limitBody = raw(advisor, "plans", Map.of("scope", "ACCOUNT", "subject", 102,
                "requestId", UUID.randomUUID()), 400);
        assertTrue(limitBody.contains("交易单总金额超出允许范围"));
        assertEquals(0, count("rebalance_plan"), "金额超限时计划不得落库");
        assertEquals(0, count("trade_order"), "金额超限时交易单不得落库");
        assertEquals(hugeHoldings, holdings(102));
    }

    @Test void previewIsReadOnlyAndRoleProtected() throws Exception {
        Map<Integer, Map<String, BigDecimal>> beforeHoldings = new TreeMap<>();
        Map<Integer, BigDecimal> beforeCash = new TreeMap<>();
        for (int account = 101; account <= 104; account++) {
            beforeHoldings.put(account, holdings(account));
            beforeCash.put(account, cash(account));
        }
        int plans = count("rebalance_plan");
        int orders = count("trade_order");
        int items = count("trade_item");
        int settlements = count("settlement");
        int logs = count("operation_log");

        request(null, "account-rebalances/102/preview", null, 401);
        var traderPreview = request(trader, "account-rebalances/102/preview", null, 200);
        assertEquals(102, traderPreview.get("accountId").asInt());
        request(advisor, "account-rebalances/102/preview", null, 200);
        request(advisor, "account-rebalances/103/preview", null, 200);
        request(advisor, "account-rebalances/104/preview", null, 200);
        request(advisor, "account-rebalances/101/preview", null, 200);

        assertEquals(plans, count("rebalance_plan"));
        assertEquals(orders, count("trade_order"));
        assertEquals(items, count("trade_item"));
        assertEquals(settlements, count("settlement"));
        assertEquals(logs, count("operation_log"));
        for (int account = 101; account <= 104; account++) {
            assertEquals(beforeHoldings.get(account), holdings(account));
            assertEquals(0, beforeCash.get(account).compareTo(cash(account)));
        }

        request(trader, "plans", Map.of("scope", "ACCOUNT", "subject", 103,
                "requestId", UUID.randomUUID()), 403);
        assertEquals(plans, count("rebalance_plan"));
        assertEquals(orders, count("trade_order"));
    }
}
