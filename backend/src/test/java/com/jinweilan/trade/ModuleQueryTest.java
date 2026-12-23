package com.jinweilan.trade;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jinweilan.trade.common.PageResult;
import com.jinweilan.trade.modules.correction.AlternativeFund;
import com.jinweilan.trade.modules.correction.CorrectionQueries;
import com.jinweilan.trade.modules.correction.CorrectionRepository;
import com.jinweilan.trade.modules.correction.CorrectionStatus;
import com.jinweilan.trade.modules.settlement.SettlementFilter;
import com.jinweilan.trade.modules.settlement.SettlementOutcome;
import com.jinweilan.trade.modules.settlement.SettlementRepository;
import com.jinweilan.trade.modules.settlement.SettlementView;
import com.jinweilan.trade.modules.settlement.Settlements;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class ModuleQueryTest {
    @Mock SettlementRepository settlementRepository;
    @Mock CorrectionRepository correctionRepository;
    @Mock Settlements settlementService;

    @Test
    void settlementListValidatesPageBeforeQuerying() {
        var service = new Settlements(settlementRepository);
        var filter = new SettlementFilter(null, null, null, null, null, null, 0, 20);
        var error = assertThrows(ResponseStatusException.class, () -> service.list(filter));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(settlementRepository);
    }

    @Test
    void settlementListReturnsEmptyPageWithoutQueryingRows() {
        var service = new Settlements(settlementRepository);
        var filter = new SettlementFilter(101, "FAIL", null, null, null, null, 1, 20);
        when(settlementRepository.count(filter)).thenReturn(0L);
        var result = service.list(filter);
        assertEquals(0, result.total());
        assertTrue(result.items().isEmpty());
        verify(settlementRepository, never()).findViews(any());
    }

    @Test
    void settlementDetailMissingIsNotFound() {
        var service = new Settlements(settlementRepository);
        when(settlementRepository.findViewById(9)).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () -> service.detail(9));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void failedListMapsStateToRetriedFilter() {
        var service = new CorrectionQueries(correctionRepository, settlementService);
        when(settlementService.list(any())).thenReturn(new PageResult<>(List.of(), 1, 20, 0));
        service.failed(101, "混合类", "UNRETRIED", 1, 20);
        var captor = ArgumentCaptor.forClass(SettlementFilter.class);
        verify(settlementService).list(captor.capture());
        var filter = captor.getValue();
        assertEquals(101, filter.account());
        assertEquals("FAIL", filter.outcome());
        assertEquals("混合类", filter.category());
        assertFalse(filter.retried());
    }

    @Test
    void failedListRejectsUnknownState() {
        var service = new CorrectionQueries(correctionRepository, settlementService);
        var error = assertThrows(ResponseStatusException.class,
                () -> service.failed(null, null, "DONE", 1, 20));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(settlementService, correctionRepository);
    }

    @Test
    void correctionDetailMissingIsNotFound() {
        var service = new CorrectionQueries(correctionRepository, settlementService);
        when(correctionRepository.findBySettlementId(7)).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () -> service.detail(7));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void alternativesForSuccessfulSettlementAreRejected() {
        var service = new CorrectionQueries(correctionRepository, settlementService);
        when(settlementService.detail(3)).thenReturn(view(3L, SettlementOutcome.SUCCESS));
        var error = assertThrows(ResponseStatusException.class, () -> service.alternatives(3));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verifyNoInteractions(correctionRepository);
    }

    @Test
    void alternativesUseOriginalCategoryAndSkipSourceAndTarget() {
        var service = new CorrectionQueries(correctionRepository, settlementService);
        var failed = view(4L, SettlementOutcome.FAIL);
        when(settlementService.detail(4)).thenReturn(failed);
        when(correctionRepository.findAlternatives("混合类", "F02", "F01"))
                .thenReturn(List.of(new AlternativeFund("F06", "成长混合", "混合类")));
        var result = service.alternatives(4);
        assertEquals(1, result.size());
        assertEquals("F06", result.getFirst().code());
        verify(correctionRepository).findAlternatives("混合类", "F02", "F01");
    }

    @Test
    void retryStatusMapsOrderStatus() {
        assertEquals(CorrectionStatus.PENDING, CorrectionStatus.fromOrderStatus("PENDING"));
        assertEquals(CorrectionStatus.FAIL, CorrectionStatus.fromOrderStatus("FAIL"));
        assertThrows(IllegalStateException.class, () -> CorrectionStatus.fromOrderStatus("UNKNOWN"));
    }

    private static SettlementView view(long id, SettlementOutcome outcome) {
        return new SettlementView(id, "SIM-4", 4, 2, "REBALANCE", 104, "稳健账户",
                "F01", "稳健债券", "F02", "成长股票", "混合类", new BigDecimal("1000.00"),
                outcome, new BigDecimal(outcome == SettlementOutcome.FAIL ? "0.00" : "1000.00"),
                outcome == SettlementOutcome.FAIL ? "模拟失败" : null,
                OffsetDateTime.now(), null, null, null, null);
    }
}
