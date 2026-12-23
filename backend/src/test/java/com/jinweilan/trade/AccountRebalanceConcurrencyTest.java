package com.jinweilan.trade;

import com.jinweilan.trade.modules.account_rebalance.AccountQueries;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalances;
import com.jinweilan.trade.modules.position.Position;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

/** 账户调仓真实并发回归：每个请求使用独立连接和事务，需隔离 MySQL 8.x 可重复读库。 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL", matches="jdbc:mysql://127[.]0[.]0[.]1:3306/jinweilan_test[?].*")
@Sql(scripts={"/cleanup-test.sql","/demo.sql"}, executionPhase=Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(scripts="/cleanup-test.sql", executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AccountRebalanceConcurrencyTest {
    @Autowired AccountQueries queries;
    @Autowired AccountRebalances rebalances;
    @Autowired JdbcTemplate db;
    @Autowired DataSource dataSource;

    record Attempt(List<Long> ids, Throwable error) {
        boolean succeeded() { return error == null; }
    }

    Attempt attempt(int account, UUID key) {
        try {
            return new Attempt(rebalances.create(account,key,"advisor"),null);
        } catch (Throwable error) {
            return new Attempt(null,error);
        }
    }

    Connection lockAccount(int account) throws Exception {
        var lock = dataSource.getConnection();
        lock.setAutoCommit(false);
        try {
            try (PreparedStatement statement=lock.prepareStatement(
                    "SELECT id FROM wealth_account WHERE id=? FOR UPDATE")) {
                statement.setInt(1,account);
                try (ResultSet rows=statement.executeQuery()) {
                    assertTrue(rows.next(),"账户 "+account+" 不存在");
                }
            }
            return lock;
        } catch (Exception error) {
            lock.rollback();
            lock.close();
            throw error;
        }
    }

    void release(Connection lock) throws Exception {
        lock.rollback();
        lock.setAutoCommit(true);
        lock.close();
    }

    /** 两个请求都已开始执行，但持有账户锁期间必须仍未完成（即进入等待）。 */
    void awaitBlocked(Future<Attempt> first, Future<Attempt> second) throws Exception {
        Thread.sleep(1000);
        assertFalse(first.isDone(),"第一个并发请求未等待账户锁");
        assertFalse(second.isDone(),"第二个并发请求未等待账户锁");
    }

    int pending(int account) {
        return db.queryForObject(
                "SELECT COUNT(*) FROM trade_order WHERE account_id=? AND status='PENDING'",
                Integer.class,account);
    }

    int planCount() {
        return db.queryForObject("SELECT COUNT(*) FROM rebalance_plan",Integer.class);
    }

    @Test void differentRequestsForSameAccountLeaveOnePendingOrder() throws Exception {
        var before=queries.holdings(101);
        var firstKey=UUID.randomUUID();
        var secondKey=UUID.randomUUID();
        var pool=Executors.newFixedThreadPool(2);
        var lock=lockAccount(101);
        try {
            Future<Attempt> first;
            Future<Attempt> second;
            try {
                first=pool.submit(() -> attempt(101,firstKey));
                second=pool.submit(() -> attempt(101,secondKey));
                awaitBlocked(first,second);
            } finally {
                release(lock);
            }
            var firstResult=first.get(30,TimeUnit.SECONDS);
            var secondResult=second.get(30,TimeUnit.SECONDS);
            var attempts=List.of(firstResult,secondResult);
            assertEquals(1,attempts.stream().filter(Attempt::succeeded).count());
            var failed=attempts.stream().filter(item -> !item.succeeded()).findFirst().orElseThrow();
            assertInstanceOf(ResponseStatusException.class,failed.error());
            var conflict=(ResponseStatusException)failed.error();
            assertEquals(HttpStatus.CONFLICT,conflict.getStatusCode());
            assertEquals("账户 101 有待处理交易单",conflict.getReason());
            assertEquals(1,pending(101));
            assertEquals(1,planCount());
            assertEquals(before,queries.holdings(101));

            var successKey=firstResult.succeeded()?firstKey:secondKey;
            var failedKey=firstResult.succeeded()?secondKey:firstKey;
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM rebalance_plan WHERE id=?",
                    Integer.class,successKey.toString()));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rebalance_plan WHERE id=?",
                    Integer.class,failedKey.toString()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentSameRequestReturnsSameOrder() throws Exception {
        var before=queries.holdings(101);
        var key=UUID.randomUUID();
        var pool=Executors.newFixedThreadPool(2);
        var lock=lockAccount(101);
        try {
            Future<Attempt> first;
            Future<Attempt> second;
            try {
                first=pool.submit(() -> attempt(101,key));
                second=pool.submit(() -> attempt(101,key));
                awaitBlocked(first,second);
            } finally {
                release(lock);
            }
            var firstResult=first.get(30,TimeUnit.SECONDS);
            var secondResult=second.get(30,TimeUnit.SECONDS);
            assertTrue(firstResult.succeeded(),() -> "重试请求异常: "+firstResult.error());
            assertTrue(secondResult.succeeded(),() -> "重试请求异常: "+secondResult.error());
            assertEquals(firstResult.ids(),secondResult.ids());
            assertEquals(1,firstResult.ids().size());
            assertEquals(1,pending(101));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=101",Integer.class));
            assertEquals(1,planCount());
            assertEquals(before,queries.holdings(101));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void otherAccountIsNotBlockedByAccountLock() throws Exception {
        List<Position> before;
        var lock=lockAccount(101);
        var pool=Executors.newSingleThreadExecutor();
        try {
            before=queries.holdings(102);
            Future<Attempt> other=pool.submit(() -> attempt(102,UUID.randomUUID()));
            var result=other.get(10,TimeUnit.SECONDS);
            assertTrue(result.succeeded(),() -> "独立账户调仓异常: "+result.error());
            assertEquals(1,result.ids().size());
            assertEquals(1,pending(102));
            assertEquals(before,queries.holdings(102));
        } finally {
            release(lock);
            pool.shutdownNow();
        }
    }

    @Test void rejectsMissingAndPendingRequestsWithoutChangingHoldings() throws Exception {
        var before101=queries.holdings(101);
        var before102=queries.holdings(102);
        var before103=queries.holdings(103);
        var emptyPlans=planCount();

        var missing=assertThrows(ResponseStatusException.class,
                () -> rebalances.create(999,UUID.randomUUID(),"advisor"));
        assertEquals(HttpStatus.CONFLICT,missing.getStatusCode());
        assertEquals("财富账户不存在",missing.getReason());
        assertEquals(emptyPlans,planCount());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM trade_order WHERE account_id=999",Integer.class));

        var ids102=rebalances.create(102,UUID.randomUUID(),"advisor");
        assertEquals(1,ids102.size());
        assertEquals("REBALANCE",db.queryForObject("SELECT kind FROM trade_order WHERE id=?",
                String.class,ids102.getFirst()));
        var ids103=rebalances.create(103,UUID.randomUUID(),"advisor");
        assertEquals(1,ids103.size());
        assertEquals("OPEN",db.queryForObject("SELECT kind FROM trade_order WHERE id=?",
                String.class,ids103.getFirst()));
        assertEquals(before102,queries.holdings(102));
        assertEquals(before103,queries.holdings(103));

        var plansAfter=planCount();
        var duplicateKey=UUID.randomUUID();
        var pending=assertThrows(ResponseStatusException.class,
                () -> rebalances.create(102,duplicateKey,"advisor"));
        assertEquals(HttpStatus.CONFLICT,pending.getStatusCode());
        assertEquals("账户 102 有待处理交易单",pending.getReason());
        assertEquals(plansAfter,planCount());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM rebalance_plan WHERE id=?",
                Integer.class,duplicateKey.toString()));
        assertEquals(1,pending(102));
        assertEquals(before101,queries.holdings(101));
        assertEquals(before102,queries.holdings(102));
    }
}
