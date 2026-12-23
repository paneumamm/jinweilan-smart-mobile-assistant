package com.jinweilan.trade;

import com.jinweilan.trade.modules.account_rebalance.AccountRebalancePreviewService;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalances;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Transactional
@Sql("/demo.sql")
class AccountRebalancePreviewTest {
    @Autowired AccountRebalancePreviewService previews;
    @Autowired AccountRebalances rebalances;
    @Autowired JdbcTemplate db;

    @Test void previewShowsComparisonAndExecutableTrades() {
        var preview=previews.preview(102);
        assertEquals(102,preview.accountId());
        assertEquals("模拟账户 B",preview.accountName());
        assertEquals(0,new BigDecimal("10000").compareTo(preview.totalAssets()));
        assertEquals(3,preview.trades().size());
        assertEquals("REBALANCE",preview.kind());
        assertTrue(preview.executable());
        assertFalse(preview.hasPendingOrder());
        assertTrue(preview.issues().isEmpty());
        assertFalse(preview.matches());

        assertEquals(Set.of("F01","F02","F03","F05"),
                preview.rows().stream().map(AccountRebalancePreview.Row::fundCode).collect(java.util.stream.Collectors.toSet()));
        var f01=row(preview,"F01");
        assertEquals("MISSING",f01.status());
        assertEquals(0,new BigDecimal("4500").compareTo(f01.targetAmount()));
        assertEquals(0,new BigDecimal("4500").compareTo(f01.deviationAmount()));
        assertEquals(0,new BigDecimal("0.45").compareTo(f01.targetWeight()));
        var f02=row(preview,"F02");
        assertEquals("OVER",f02.status());
        assertEquals(0,new BigDecimal("3500").compareTo(f02.targetAmount()));
        assertEquals(0,new BigDecimal("-1500").compareTo(f02.deviationAmount()));
        var f03=row(preview,"F03");
        assertEquals("EXTRA",f03.status());
        assertEquals(0,new BigDecimal("0").compareTo(f03.targetAmount()));
        assertEquals(0,new BigDecimal("-5000").compareTo(f03.deviationAmount()));
        var f05=row(preview,"F05");
        assertEquals("MISSING",f05.status());
        assertEquals(0,new BigDecimal("2000").compareTo(f05.targetAmount()));

        BigDecimal total=preview.trades().stream().map(AccountRebalancePreview.Trade::amount)
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        assertEquals(0,new BigDecimal("6500").compareTo(total));
        assertTrue(preview.trades().stream().allMatch(t -> t.quantity()!=null && t.quantity().signum()>0));
        assertEquals(0,new BigDecimal("0").compareTo(preview.targetCash()));
    }

    @Test void previewOpenAccountUsesCashAndShowsTargetRows() {
        var preview=previews.preview(103);
        assertEquals("OPEN",preview.kind());
        assertTrue(preview.executable());
        assertEquals(3,preview.trades().size());
        assertTrue(preview.trades().stream().allMatch(t -> t.source()==null));
        assertEquals(0,new BigDecimal("0").compareTo(preview.targetCash()));
        assertEquals(0,new BigDecimal("10000").compareTo(preview.cash()));
        assertEquals(0,new BigDecimal("1").compareTo(preview.cashWeight()));
        assertTrue(preview.rows().stream().allMatch(r -> "MISSING".equals(r.status())));
        assertEquals(0,new BigDecimal("4500").compareTo(row(preview,"F01").targetAmount()));
        assertEquals(0,new BigDecimal("3500").compareTo(row(preview,"F02").targetAmount()));
        assertEquals(0,new BigDecimal("2000").compareTo(row(preview,"F05").targetAmount()));
    }

    @Test void previewReportsPendingOrderAndBlocksConfirm() {
        var key=UUID.randomUUID();
        assertEquals(1,rebalances.create(102,key,"advisor").size());
        var preview=previews.preview(102);
        assertTrue(preview.hasPendingOrder());
        assertFalse(preview.executable());
        assertTrue(preview.issues().stream().anyMatch(i -> i.contains("有待处理交易单")));
    }

    @Test void previewReportsFundRestrictionAndInvalidWeights() {
        db.update("UPDATE fund SET subscription_status='SUSPENDED' WHERE code='F01'");
        var restricted=previews.preview(102);
        assertFalse(restricted.executable());
        assertTrue(restricted.issues().stream().anyMatch(i -> i.contains("当前不可申购") || i.contains("不可申购")));

        db.update("UPDATE fund SET subscription_status='OPEN' WHERE code='F01'");
        db.update("UPDATE portfolio_component SET weight=0.50 WHERE portfolio_id=1 AND fund_code='F01'");
        var invalid=previews.preview(102);
        assertFalse(invalid.executable());
        assertEquals("NONE",invalid.kind());
        assertTrue(invalid.issues().contains("组合权重合计必须为 1"));
    }

    @Test void previewUnknownAccountIsConflict() {
        var missing=assertThrows(ResponseStatusException.class,() -> previews.preview(999));
        assertEquals(HttpStatus.CONFLICT,missing.getStatusCode());
        assertEquals("财富账户不存在",missing.getReason());
    }

    private static AccountRebalancePreview.Row row(AccountRebalancePreview preview, String code) {
        return preview.rows().stream().filter(r -> r.fundCode().equals(code)).findFirst().orElseThrow();
    }
}
