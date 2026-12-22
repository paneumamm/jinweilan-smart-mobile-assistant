package com.jinweilan.trade;

import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderItemVO;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.TradeOrderServiceTest.request;
import static com.jinweilan.trade.TradeOrderServiceTest.subscribe;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class TradeOrderHistoryIntegrationTest {
    @Autowired TradeOrderCommandService commands;
    @Autowired TradeOrderQueryService queries;
    @Autowired FundQueryService funds;
    @Autowired Plans plans;
    @Autowired JdbcTemplate db;

    @Test
    void directCreatedItemKeepsReferenceNetValueAndDateSnapshotAfterFundChanges() {
        db.update("UPDATE fund SET net_value=2.3456, net_value_date='2026-12-18' WHERE code='F01'");
        TradeOrderCreatedResult created = commands.createOrder(request(OrderSourceType.OPEN, "HISTORY-DIRECT-1",
                103, "history-direct-key", "历史净值快照", List.of(subscribe("F01", "1000.00"))));
        TradeOrderDetailVO original = queries.getOrderById(created.orderId());
        TradeOrderItemVO item = original.getItems().getFirst();
        assertEquals(0, new BigDecimal("2.3456").compareTo(item.getReferenceNetValue()));
        assertEquals(4, item.getReferenceNetValue().scale());
        assertEquals(LocalDate.of(2026, 12, 18), item.getReferenceNetValueDate());
        assertEquals("2026-12-18", db.queryForObject(
                "SELECT CAST(reference_net_value_date AS CHAR) FROM trade_item WHERE order_id=?", String.class, created.orderId()));
        assertEquals(0, new BigDecimal("2.3456").compareTo(db.queryForObject(
                "SELECT reference_net_value FROM trade_item WHERE order_id=?", BigDecimal.class, created.orderId())));

        // 基金后续净值与日期变化不能回写历史明细；查询从明细快照读取而不是从 fund 当前值联表读取。
        db.update("UPDATE fund SET net_value=3.0000, net_value_date='2026-12-21' WHERE code='F01'");
        assertEquals(0, new BigDecimal("3.0000").compareTo(funds.getByCode("F01").netValue()));
        assertEquals(LocalDate.of(2026, 12, 21), funds.getByCode("F01").netValueDate());
        for (TradeOrderDetailVO detail : List.of(queries.getOrderById(created.orderId()), queries.getOrderByNo(created.orderNo()))) {
            assertEquals(0, new BigDecimal("2.3456").compareTo(detail.getItems().getFirst().getReferenceNetValue()));
            assertEquals(LocalDate.of(2026, 12, 18), detail.getItems().getFirst().getReferenceNetValueDate());
        }
        assertEquals("2026-12-18", db.queryForObject(
                "SELECT CAST(reference_net_value_date AS CHAR) FROM trade_item WHERE order_id=?", String.class, created.orderId()));
    }

    @Test
    void legacyPlanCreationAlsoSnapshotsDateForEachItem() {
        db.update("UPDATE fund SET net_value=2.3456, net_value_date='2026-12-18' WHERE code='F01'");
        List<Long> ids = plans.create("PORTFOLIO", 1, UUID.randomUUID(), "advisor");
        assertEquals(2, ids.size());
        for (Long id : ids) {
            TradeOrderDetailVO detail = queries.getOrderById(id);
            TradeOrderItemVO f01 = detail.getItems().stream().filter(i -> "F01".equals(i.getFundCode())).findFirst().orElseThrow();
            assertEquals(0, new BigDecimal("2.3456").compareTo(f01.getReferenceNetValue()));
            assertEquals(LocalDate.of(2026, 12, 18), f01.getReferenceNetValueDate());
            assertEquals(OrderSourceType.PORTFOLIO_REBALANCE, detail.getSourceType());
            assertFalse(detail.getItems().isEmpty());
        }
        db.update("UPDATE fund SET net_value=3.0000, net_value_date='2026-12-21' WHERE code='F01'");
        for (Long id : ids) {
            TradeOrderItemVO f01 = queries.getOrderById(id).getItems().stream()
                    .filter(i -> "F01".equals(i.getFundCode())).findFirst().orElseThrow();
            assertEquals(0, new BigDecimal("2.3456").compareTo(f01.getReferenceNetValue()));
            assertEquals(LocalDate.of(2026, 12, 18), f01.getReferenceNetValueDate());
        }
    }

    @Test
    void legacyItemWithoutConfirmableDateReturnsNullNotCurrentFundDate() {
        TradeOrderCreatedResult created = commands.createOrder(request(OrderSourceType.OPEN, "HISTORY-UNKNOWN-1",
                103, "history-unknown-key", null, List.of(subscribe("F01", "1000.00"))));
        // 模拟 V6 之前保存的既有历史明细：参考净值已保存，但无法确认当时对应的净值日期。
        db.update("UPDATE trade_item SET reference_net_value_date=NULL WHERE order_id=?", created.orderId());
        TradeOrderItemVO item = queries.getOrderById(created.orderId()).getItems().getFirst();
        assertNull(item.getReferenceNetValueDate());
        assertEquals(0, new BigDecimal("1.2356").compareTo(item.getReferenceNetValue()));
        // fund 当前有日期也不得被查询 XML 冒用。
        assertEquals(LocalDate.of(2026, 12, 18), funds.getByCode("F01").netValueDate());
    }
}
