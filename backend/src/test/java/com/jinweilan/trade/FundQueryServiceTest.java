package com.jinweilan.trade;

import com.jinweilan.trade.modules.fund.dto.FundQueryRequest;
import com.jinweilan.trade.modules.fund.enums.FundRiskLevel;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql(scripts = {"/cleanup-test.sql", "/demo.sql"})
class FundQueryServiceTest {
    @Autowired FundQueryService funds;

    @Test
    void readsNormalFundWithExactDecimalFields() {
        FundVO fund = funds.getByCode("F01");
        assertEquals("F01", fund.code());
        assertEquals("教学成长", fund.name());
        assertEquals("权益", fund.category());
        assertEquals(FundRiskLevel.R4, fund.riskLevel());
        assertEquals(new BigDecimal("1.2356"), fund.netValue());
        assertEquals(4, fund.netValue().scale());
        assertEquals(LocalDate.of(2026, 12, 18), fund.netValueDate());
        assertEquals(FundTradeStatus.OPEN, fund.subscriptionStatus());
        assertEquals(FundTradeStatus.OPEN, fund.redemptionStatus());
        assertEquals(FundStatus.ACTIVE, fund.status());
        assertNotNull(fund.createdAt());
        assertNotNull(fund.updatedAt());
    }

    @Test
    void missingAndInvalidCodeAreReported() {
        ResponseStatusException missing = assertThrows(ResponseStatusException.class, () -> funds.getByCode("F99"));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        assertTrue(missing.getReason().contains("F99"));
        ResponseStatusException blank = assertThrows(ResponseStatusException.class, () -> funds.getByCode(" "));
        assertEquals(HttpStatus.BAD_REQUEST, blank.getStatusCode());
    }

    @Test
    void batchLookupDeduplicatesSortsAndOmitsUnknownCodes() {
        List<FundVO> found = funds.listByCodes(Arrays.asList("F03", "F01", "F03", "F99", null));
        assertEquals(List.of("F01", "F03"), found.stream().map(FundVO::code).toList());
        assertTrue(funds.listByCodes(List.of()).isEmpty());
        assertTrue(funds.listByCodes(null).isEmpty());
    }

    @Test
    void filtersByTypeRiskStatusAndNetValueDate() {
        assertEquals(List.of("F01", "F03"), codes(funds.listByType("权益")));
        assertEquals(List.of("F02", "F04"), codes(funds.listByType("固收")));
        assertEquals(List.of("F05", "F06"), codes(funds.listByType("混合")));
        assertTrue(funds.listByType("不存在类型").isEmpty());

        List<FundVO> active = funds.listActive();
        assertEquals(8, active.size());
        assertFalse(codes(active).contains("F09"));
        assertEquals(List.of("F03", "F07", "F09"),
                codes(funds.query(new FundQueryRequest(null, null, FundRiskLevel.R5, null, null, null, null))));
        assertEquals(List.of("F08"), codes(funds.query(new FundQueryRequest(
                null, null, null, null, FundTradeStatus.SUSPENDED, null, null))));
        assertEquals(List.of("F07"), codes(funds.query(new FundQueryRequest(
                null, null, null, null, null, FundTradeStatus.SUSPENDED, null))));
        assertEquals(List.of("F09"), codes(funds.query(new FundQueryRequest(
                null, null, null, FundStatus.INACTIVE, null, null, null))));
        assertEquals(List.of("F05", "F06"), codes(funds.query(new FundQueryRequest(
                null, "混合", null, FundStatus.ACTIVE, null, null, null))));
    }

    @Test
    void subscriptionRedemptionAndNetValueDateReflectTeachingStates() {
        assertTrue(funds.isActive("F08"));
        assertFalse(funds.isActive("F09"));
        assertFalse(funds.isActive("UNKNOWN"));
        assertTrue(funds.canSubscribe("F01"));
        assertTrue(funds.canSubscribe("F07"));
        assertFalse(funds.canSubscribe("F08"));
        assertFalse(funds.canSubscribe("F09"));
        assertTrue(funds.canRedeem("F01"));
        assertTrue(funds.canRedeem("F08"));
        assertFalse(funds.canRedeem("F07"));
        assertFalse(funds.canRedeem("F09"));
        assertEquals(9, funds.listByNetValueDate(LocalDate.of(2026, 12, 18)).size());
        assertTrue(funds.listByNetValueDate(LocalDate.of(2026, 12, 19)).isEmpty());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ResponseStatusException.class, () -> funds.listByNetValueDate(null)).getStatusCode());
    }

    private static List<String> codes(List<FundVO> list) {
        return list.stream().map(FundVO::code).toList();
    }
}
