package com.jinweilan.trade;

import com.jinweilan.trade.modules.account.Account;
import com.jinweilan.trade.modules.account_rebalance.AccountQueries;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalances;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.position.Position;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
class AccountRebalanceTest {
    @Autowired AccountQueries queries;
    @Autowired AccountRebalances rebalances;
    @Autowired FundQueryService funds;
    @Autowired JdbcTemplate db;

    @Test void queriesAccountsHoldingsAndBaseData() {
        var accounts=queries.accounts();
        assertEquals(List.of(101,102,103,104),accounts.stream().map(Account::id).toList());
        var account=queries.account(103);
        assertEquals("模拟账户 C",account.name());
        assertEquals(1,account.portfolioId());
        assertEquals(0,new BigDecimal("10000.00").compareTo(account.cash()));

        var holdings=queries.holdings(101);
        assertEquals(List.of("F01","F02","F05"),holdings.stream().map(Position::fundCode).toList());
        var first=holdings.getFirst();
        assertEquals("教学成长",first.fundName());
        assertEquals("权益",first.category());
        assertEquals(0,new BigDecimal("2000").compareTo(first.amount()));
        assertTrue(queries.holdings(103).isEmpty());

        Map<String,FundVO> fundsByCode=new HashMap<>();
        for (var fund:funds.listByCodes(List.of("F01","F02","F05"))) fundsByCode.put(fund.code(),fund);
        for (var code:List.of("F01","F02","F05")) {
            assertTrue(fundsByCode.containsKey(code),"缺少调仓依赖基金 "+code);
        }
        assertEquals("教学成长",fundsByCode.get("F01").name());
        assertEquals("权益",fundsByCode.get("F01").category());
        assertEquals("教学稳健",fundsByCode.get("F02").name());
        assertEquals("固收",fundsByCode.get("F02").category());
        assertEquals("教学均衡",fundsByCode.get("F05").name());
        assertEquals("混合",fundsByCode.get("F05").category());
        var snapshot=queries.snapshot(102);
        assertEquals(2,snapshot.holdings().size());
        assertEquals(3,snapshot.weights().size());
        assertFalse(snapshot.matches());

        var missing=assertThrows(ResponseStatusException.class,() -> queries.account(999));
        assertEquals(HttpStatus.CONFLICT,missing.getStatusCode());
        assertEquals("财富账户不存在",missing.getReason());
        assertThrows(ResponseStatusException.class,() -> queries.holdings(999));
    }

    @Test void accountSkeletonCreatesPlanWithoutChangingHoldings() {
        var before=queries.holdings(102);
        var key=UUID.randomUUID();
        var ids=rebalances.create(102,key,"advisor");
        assertEquals(1,ids.size());
        assertEquals("REBALANCE",db.queryForObject("SELECT kind FROM trade_order WHERE id=?",String.class,ids.getFirst()));
        assertEquals("ACCOUNT",db.queryForObject("SELECT scope FROM rebalance_plan WHERE id=?",String.class,key.toString()));
        assertEquals(before,queries.holdings(102));
        assertEquals(ids,rebalances.create(102,key,"advisor"));

        var openKey=UUID.randomUUID();
        var open=rebalances.create(103,openKey,"advisor");
        assertEquals(1,open.size());
        assertEquals("OPEN",db.queryForObject("SELECT kind FROM trade_order WHERE id=?",String.class,open.getFirst()));
        assertTrue(queries.holdings(103).isEmpty());

        var missing=assertThrows(ResponseStatusException.class,() -> rebalances.create(999,UUID.randomUUID(),"advisor"));
        assertEquals("财富账户不存在",missing.getReason());
    }
}
