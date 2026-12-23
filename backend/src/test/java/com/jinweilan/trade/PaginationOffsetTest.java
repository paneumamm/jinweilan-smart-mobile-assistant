package com.jinweilan.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jinweilan.trade.modules.correction.CorrectionRepository;
import com.jinweilan.trade.modules.settlement.SettlementFilter;
import com.jinweilan.trade.modules.settlement.SettlementRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PaginationOffsetTest {
    @Test
    void settlementOffsetUsesLongForLargePage() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        var repository = new SettlementRepository(db);

        repository.findViews(new SettlementFilter(null, null, null, null, null, null,
                Integer.MAX_VALUE, 100));

        var args = ArgumentCaptor.forClass(Object.class);
        verify(db).query(anyString(), any(RowMapper.class), args.capture(), args.capture());
        assertEquals(100, args.getAllValues().get(0));
        assertEquals(214748364600L, args.getAllValues().get(1));
    }

    @Test
    void correctionOffsetUsesLongForLargePage() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        var repository = new CorrectionRepository(db);

        repository.findViews(null, null, Integer.MAX_VALUE, 100);

        var args = ArgumentCaptor.forClass(Object.class);
        verify(db).query(anyString(), any(RowMapper.class), args.capture(), args.capture());
        assertEquals(100, args.getAllValues().get(0));
        assertEquals(214748364600L, args.getAllValues().get(1));
    }
}
