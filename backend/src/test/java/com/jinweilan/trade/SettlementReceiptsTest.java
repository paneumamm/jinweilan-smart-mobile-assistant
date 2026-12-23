package com.jinweilan.trade;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.position.Positions;
import com.jinweilan.trade.modules.settlement.Settlement;
import com.jinweilan.trade.modules.settlement.SettlementItem;
import com.jinweilan.trade.modules.settlement.SettlementOutcome;
import com.jinweilan.trade.modules.settlement.SettlementReceipts;
import com.jinweilan.trade.modules.settlement.SettlementRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SettlementReceiptsTest {
    private final TradingGateway gateway = mock(TradingGateway.class);
    private final Orders orders = mock(Orders.class);
    private final Accounts accounts = mock(Accounts.class);
    private final Positions positions = mock(Positions.class);
    private final SettlementRepository repository = mock(SettlementRepository.class);
    private final SettlementReceipts receipts =
            new SettlementReceipts(gateway, orders, accounts, positions, repository);
    private final List<Settlement> recorded = new ArrayList<>();
    private final List<SettlementItem> items = List.of(
            new SettlementItem(11L, "F01", "F05", new BigDecimal("1000.00")),
            new SettlementItem(12L, "F02", "F05", new BigDecimal("2000.00")));
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        // Phase 5 / PR #4：D 回执服务也先按订单定位账户并取得账户锁，再锁定读订单。
        when(orders.findAccountId(101L)).thenReturn(104);
        when(repository.findItems(101L)).thenReturn(items);
        when(repository.findByOrderId(101L)).thenAnswer(invocation -> List.copyOf(recorded));
        doAnswer(invocation -> {
            recorded.add(new Settlement(nextId++, invocation.getArgument(0), invocation.getArgument(1),
                    invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4), null));
            return null;
        }).when(repository).insert(anyString(), anyLong(), any(), any(), any());
    }

    private static TradingGateway.Execution success(long item) {
        return new TradingGateway.Execution("E-" + item, item, true,
                item == 11L ? new BigDecimal("1000.00") : new BigDecimal("2000.00"), null);
    }

    private static void conflict(org.junit.jupiter.api.function.Executable call) {
        var error = assertThrows(ResponseStatusException.class, call);
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    private static void conflict(org.junit.jupiter.api.function.Executable call, String message) {
        var error = assertThrows(ResponseStatusException.class, call);
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertTrue(error.getReason() != null && error.getReason().contains(message),
                () -> "unexpected reason: " + error.getReason());
    }

    private void pending() {
        when(orders.lockForResult(101L)).thenReturn(new Orders.OrderState(104, "PENDING"));
    }

    @Test
    void replaysSameReceiptWithoutRepeatingSettlementOrPosition() {
        when(orders.lockForResult(101L)).thenReturn(new Orders.OrderState(104, "SUCCESS"));
        recorded.add(new Settlement(1, "E-11", 11L, SettlementOutcome.SUCCESS,
                new BigDecimal("1000.00"), null, null));
        recorded.add(new Settlement(2, "E-12", 12L, SettlementOutcome.SUCCESS,
                new BigDecimal("2000.00"), null, null));

        assertEquals("SUCCESS", receipts.ingest(101L, List.of(
                new TradingGateway.Execution(" E-11 ", 11L, true, new BigDecimal("1000"), " "),
                success(12L)), "trader"));

        verify(repository, never()).insert(anyString(), anyLong(), any(), any(), any());
        verify(positions, never()).transfer(anyInt(), any());
        verify(orders, never()).finish(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void appliesCompleteReceiptOnceAndFinishesPendingOrder() {
        pending();

        assertEquals("SUCCESS", receipts.ingest(101L, List.of(success(11L), success(12L)), "trader"));

        verify(repository, times(2)).insert(anyString(), anyLong(), any(), any(), any());
        verify(positions, times(2)).transfer(eq(104), any());
        verify(orders).finish(101L, "trader", "SUCCESS", null);
    }

    @Test
    void rejectsPartialBatchBeforeFinishingOrder() {
        pending();

        conflict(() -> receipts.ingest(101L, List.of(success(11L)), "trader"), "回执不完整");

        verify(orders, never()).finish(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void rejectsConflictingExecutionIdAndDuplicateItem() {
        when(orders.lockForResult(101L)).thenReturn(new Orders.OrderState(104, "PARTIAL"));
        recorded.add(new Settlement(1, "E-11", 11L, SettlementOutcome.SUCCESS,
                new BigDecimal("1000.00"), null, null));

        conflict(() -> receipts.ingest(101L, List.of(
                new TradingGateway.Execution("E-11", 11L, true, new BigDecimal("1000.00"), "changed")), "trader"),
                "内容冲突");
        conflict(() -> receipts.ingest(101L, List.of(
                new TradingGateway.Execution("E-OTHER", 11L, true, new BigDecimal("1000.00"), null)), "trader"),
                "已有交割记录");
        conflict(() -> receipts.ingest(101L, List.of(
                new TradingGateway.Execution("E-NEW-1", 11L, true, new BigDecimal("1000.00"), null),
                new TradingGateway.Execution("E-NEW-2", 11L, true, new BigDecimal("1000.00"), null)), "trader"),
                "已有交割记录");
        verify(repository, never()).insert(anyString(), anyLong(), any(), any(), any());
    }

    @Test
    void rejectsMalformedOrMismatchedReceiptPayload() {
        pending();
        List<TradingGateway.Execution> invalid = List.of(
                new TradingGateway.Execution("E-A", 11L, true, new BigDecimal("999.00"), null),
                new TradingGateway.Execution("E-B", 11L, false, BigDecimal.ONE, "暂停申购"),
                new TradingGateway.Execution("E-C", 11L, false, BigDecimal.ZERO, "  "),
                new TradingGateway.Execution("E-D", 11L, false, BigDecimal.ZERO, "x".repeat(201)),
                new TradingGateway.Execution("E-E", 999L, true, new BigDecimal("1000.00"), null),
                new TradingGateway.Execution(" ", 11L, true, new BigDecimal("1000.00"), null));
        for (TradingGateway.Execution execution : invalid) {
            conflict(() -> receipts.ingest(101L, List.of(execution), "trader"));
        }
        verify(repository, never()).insert(anyString(), anyLong(), any(), any(), any());
    }

    @Test
    void rejectsTerminalOrderWithDifferentStatus() {
        when(orders.lockForResult(101L)).thenReturn(new Orders.OrderState(104, "FAIL"));
        recorded.add(new Settlement(1, "E-11", 11L, SettlementOutcome.SUCCESS,
                new BigDecimal("1000.00"), null, null));
        recorded.add(new Settlement(2, "E-12", 12L, SettlementOutcome.SUCCESS,
                new BigDecimal("2000.00"), null, null));

        conflict(() -> receipts.ingest(101L, List.of(success(11L), success(12L)), "trader"), "状态与交割记录不一致");
        verify(orders, never()).finish(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void rejectsRejectedOrder() {
        when(orders.lockForResult(101L)).thenReturn(new Orders.OrderState(104, "REJECTED"));

        conflict(() -> receipts.ingest(101L, List.of(success(11L), success(12L)), "trader"), "已驳回");
        verify(repository, never()).findItems(anyLong());
        verify(accounts).lock("ACCOUNT", 104);
        verify(repository, never()).insert(anyString(), anyLong(), any(), any(), any());
        verify(orders, never()).finish(anyLong(), anyString(), anyString(), any());
        verify(positions, never()).transfer(anyInt(), any());
    }

    @Test
    void queryDelegatesWithoutWriting() {
        var reference = new TradingGateway.Receipt(101L, TradingGateway.Scenario.SUCCESS);
        var expected = List.of(success(11L));
        when(gateway.queryExecutionResult(reference)).thenReturn(expected);

        assertSame(expected, receipts.query(reference));
        verifyNoInteractions(orders, accounts, positions, repository);
    }
}
