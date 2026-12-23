package com.jinweilan.trade;

import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.account.Account;
import com.jinweilan.trade.modules.account_rebalance.AccountQueries;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalancePreviewService;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import com.jinweilan.trade.modules.fund.enums.FundRiskLevel;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 预览服务的防御性校验单元测试：用模拟快照覆盖正常 Allocation 不会产生、但契约要求兜底的
 * 缺失基金/无效净值、现金与持仓不足、金额与份额精度边界、明细数量上限等分支，不依赖数据库。
 */
class AccountRebalancePreviewServiceUnitTest {
    private AccountQueries queries;
    private TradeOrderQueryService orderQueries;
    private FundQueryService fundService;
    private FundTradeValidator validator;
    private AccountRebalancePreviewService service;

    @BeforeEach void setUp() {
        queries = mock(AccountQueries.class);
        orderQueries = mock(TradeOrderQueryService.class);
        fundService = mock(FundQueryService.class);
        validator = mock(FundTradeValidator.class);
        when(orderQueries.queryOrders(any(TradeOrderQueryRequest.class))).thenReturn(PageResult.empty(1, 1));
        when(fundService.listByCodes(any())).thenReturn(List.of());
        when(validator.requireTradable(anyList())).thenReturn(Map.of());
        service = new AccountRebalancePreviewService(queries, orderQueries, fundService, validator);
    }

    private static FundVO fund(String code, BigDecimal netValue) {
        return new FundVO(code, "基金" + code, "权益", FundRiskLevel.R4, netValue,
                LocalDate.of(2026, 12, 22), FundTradeStatus.OPEN, FundTradeStatus.OPEN,
                FundStatus.ACTIVE, null, null);
    }

    private AccountRebalancePreview previewOf(int accountId, BigDecimal cash, Map<String, BigDecimal> holdings,
                                              Map<String, BigDecimal> weights, List<Leg> legs, List<FundVO> funds) {
        when(queries.account(accountId)).thenReturn(new Account(accountId, "测试账户", 1, cash));
        Allocation snapshot = mock(Allocation.class);
        when(snapshot.cash()).thenReturn(cash);
        when(snapshot.holdings()).thenReturn(holdings);
        when(snapshot.weights()).thenReturn(weights);
        when(snapshot.trades()).thenReturn(legs);
        when(snapshot.matches()).thenReturn(false);
        when(queries.snapshot(accountId)).thenReturn(snapshot);
        when(fundService.listByCodes(any())).thenReturn(funds);
        return service.preview(accountId);
    }

    private static AccountRebalancePreview.Row row(AccountRebalancePreview preview, String code) {
        return preview.rows().stream().filter(r -> r.fundCode().equals(code)).findFirst().orElseThrow();
    }

    @Test void missingFundAndInvalidNetValueAreReported() {
        var missing = previewOf(900, new BigDecimal("100.00"), Map.of(), Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("100.00"))), List.of());
        assertFalse(missing.executable());
        assertTrue(missing.issues().contains("基金数据缺失: F01"));
        assertEquals("F01", row(missing, "F01").fundName());
        assertEquals("—", row(missing, "F01").category());
        assertNull(missing.trades().get(0).quantity());

        var noValue = previewOf(901, new BigDecimal("100.00"), Map.of(), Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("100.00"))), List.of(fund("F01", null)));
        assertFalse(noValue.executable());
        assertTrue(noValue.issues().contains("基金缺少有效参考净值: F01"));
        assertNull(noValue.trades().get(0).referenceNetValue());
        assertNull(noValue.trades().get(0).quantity());

        var zeroValue = previewOf(902, new BigDecimal("100.00"), Map.of(), Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("100.00"))),
                List.of(fund("F01", new BigDecimal("0.0000"))));
        assertFalse(zeroValue.executable());
        assertTrue(zeroValue.issues().contains("基金缺少有效参考净值: F01"));
    }

    @Test void cashAndHoldingShortagesAreReported() {
        var cashShort = previewOf(903, new BigDecimal("100.00"), Map.of(), Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("101.00"))),
                List.of(fund("F01", new BigDecimal("1.0000"))));
        assertFalse(cashShort.executable());
        assertTrue(cashShort.issues().contains("可用现金不足"));
        assertEquals(0, new BigDecimal("-1.00").compareTo(cashShort.targetCash()));

        var holdingShort = previewOf(904, BigDecimal.ZERO, Map.of("F01", new BigDecimal("50.00")),
                Map.of("F02", BigDecimal.ONE),
                List.of(new Leg("F01", "F02", new BigDecimal("60.00"))),
                List.of(fund("F01", new BigDecimal("1.0000")), fund("F02", new BigDecimal("1.0000"))));
        assertFalse(holdingShort.executable());
        assertTrue(holdingShort.issues().contains("可用持仓不足，无法调出: F01"));
        assertTrue(holdingShort.issues().stream().noneMatch(i -> i.contains("可用现金不足")));
    }

    @Test void amountAndQuantityLimitsAreReported() {
        var belowMinQuantity = previewOf(905, new BigDecimal("0.01"), Map.of(), Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("0.01"))),
                List.of(fund("F01", new BigDecimal("99999999.9999"))));
        assertFalse(belowMinQuantity.executable());
        assertTrue(belowMinQuantity.issues().contains("按参考净值折算的份额低于最小精度: F01"));

        var overMaxQuantity = previewOf(906, new BigDecimal("999999999999999.99"), Map.of(),
                Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("999999999999999.99"))),
                List.of(fund("F01", new BigDecimal("0.0001"))));
        assertFalse(overMaxQuantity.executable());
        assertTrue(overMaxQuantity.issues().contains("按参考净值折算的份额超出允许范围: F01"));

        var overMaxAmount = previewOf(907, new BigDecimal("1000000000000000000.00"), Map.of(),
                Map.of("F01", BigDecimal.ONE),
                List.of(new Leg(null, "F01", new BigDecimal("1000000000000000000.00"))),
                List.of(fund("F01", new BigDecimal("1.0000"))));
        assertFalse(overMaxAmount.executable());
        assertTrue(overMaxAmount.issues().contains("调整金额超出允许范围: F01"));
        assertTrue(overMaxAmount.issues().contains("交易单总金额超出允许范围"));
    }

    @Test void overLimitLegCountIsReported() {
        List<Leg> legs = new ArrayList<>(Collections.nCopies(201,
                new Leg("F01", "F02", BigDecimal.ONE)));
        var preview = previewOf(908, BigDecimal.ZERO, Map.of("F01", new BigDecimal("201")),
                Map.of("F02", BigDecimal.ONE), legs,
                List.of(fund("F01", new BigDecimal("1.0000")), fund("F02", new BigDecimal("1.0000"))));
        assertFalse(preview.executable());
        assertTrue(preview.issues().contains("交易明细不能超过 200 条"));
        assertTrue(preview.issues().stream().noneMatch(i -> i.contains("可用持仓不足")));
    }
}
