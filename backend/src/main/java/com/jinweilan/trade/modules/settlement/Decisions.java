package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.order.service.OrderStatePolicy;
import com.jinweilan.trade.modules.position.Positions;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.common.Conflict.require;

/**
 * 交易员决策共享编排（A 状态与决策接口，D 交割与记账）：账户 → 订单固定加锁顺序，先验证请求/状态/数量/基金，
 * 再调用同步模拟网关；对回报按数据库明细 ID 做完整性、唯一性和金额校验，全部通过才在同一事务写入。
 * 任一异常由 Spring 事务整体回滚，订单/明细保持 PENDING，可重新决策。
 */
@Service
public class Decisions {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Positions positions;
    private final Accounts accounts;
    private final JdbcTemplate db;
    private final FundTradeValidator fundTradeValidator;

    public Decisions(TradingGateway gateway, Orders orders, Positions positions, Accounts accounts, JdbcTemplate db,
                     FundTradeValidator fundTradeValidator) {
        this.gateway = gateway;
        this.orders = orders;
        this.positions = positions;
        this.accounts = accounts;
        this.db = db;
        this.fundTradeValidator = fundTradeValidator;
    }

    /**
     * PR #4：最外层执行事务显式 READ_COMMITTED。先无锁定位归属账户，再按账户行锁→交易单锁定读复核；
     * 等待账户锁后订单状态、持仓和基金复核均读取最新已提交版本，不依赖内层隔离覆盖外层事务。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String decide(long id, String actor, TradingGateway.Scenario scenario, String rejection) {
        String normalizedRejection = validateInput(scenario, rejection);
        Integer account = orders.findAccountId(id);
        require(account != null, "交易单不存在或已处理");

        // 与制单一致的锁顺序：先账户行锁、后交易单行锁。已终态或重复请求在网关调用前被拒绝。
        accounts.lock("ACCOUNT", account);
        int lockedAccount = orders.lock(id);
        require(lockedAccount == account, "交易单账户与锁定账户不一致");

        if (scenario == null) {
            orders.finish(id, actor, OrderStatus.REJECTED.name(), normalizedRejection);
            return OrderStatus.REJECTED.name();
        }

        List<DbItem> items = loadItems(id);
        OrderStatePolicy.requireScenarioForItems(scenario, items.size());
        // 执行前按当前基金状态复核；暂停时禁止执行但上面的驳回分支仍允许。
        fundTradeValidator.requireTradable(items.stream()
                .map(item -> new Leg(item.sourceCode(), item.targetCode(), item.amount())).toList());

        TradingGateway.Receipt receipt = gateway.submitOrder(new TradingGateway.Instruction(id, scenario));
        require(receipt != null && receipt.orderId() == id, "模拟受理回执与交易单不匹配");
        List<TradingGateway.Execution> results = gateway.queryExecutionResult(receipt);
        Map<Long, TradingGateway.Execution> byItem = validateResults(items, results);

        int successes = 0;
        for (DbItem item : items) {
            TradingGateway.Execution execution = byItem.get(item.id());
            String outcome = execution.success() ? "SUCCESS" : "FAIL";
            db.update("""
                    INSERT INTO settlement(execution_id,item_id,outcome,executed,reason) VALUES (?,?,?,?,?)
                    """, execution.executionId(), item.id(), outcome, execution.amount(), execution.reason());
            db.update("UPDATE trade_item SET item_status=? WHERE id=?", outcome, item.id());
            if (execution.success()) {
                positions.transfer(account, new Leg(item.sourceCode(), item.targetCode(), item.amount()));
                successes++;
            }
        }
        OrderStatus finalStatus = OrderStatePolicy.summarize(items.size(), successes);
        orders.finish(id, actor, finalStatus.name(), null);
        return finalStatus.name();
    }

    private static String validateInput(TradingGateway.Scenario scenario, String rejection) {
        if (scenario != null && rejection != null) {
            throw bad("下单与驳回不能同时提交");
        }
        if (scenario == null && rejection == null) {
            throw bad("请提供模拟场景或驳回原因");
        }
        if (scenario != null) {
            return null;
        }
        String trimmed = rejection.trim();
        if (trimmed.isEmpty()) {
            throw bad("驳回原因不能为空");
        }
        if (trimmed.length() > 200) {
            throw bad("驳回原因长度不能超过 200");
        }
        return trimmed;
    }

    private List<DbItem> loadItems(long orderId) {
        List<DbItem> items = db.query("""
                SELECT id,source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id FOR UPDATE
                """, (rs, row) -> new DbItem(rs.getLong("id"), rs.getString("source_code"),
                rs.getString("target_code"), rs.getBigDecimal("amount")), orderId);
        require(!items.isEmpty(), "交易单无交易明细");
        return items;
    }

    /**
     * 以数据库全部明细为基准校验回报：乱序按 itemId 归属；缺失、重复明细、重复执行号、跨单明细、
     * 成功金额不符、失败金额非零或无原因都作为非法回执整批拒绝（尚未写库，事务回滚保持 PENDING）。
     */
    private static Map<Long, TradingGateway.Execution> validateResults(List<DbItem> items,
                                                                       List<TradingGateway.Execution> results) {
        if (results == null || results.isEmpty()) {
            throw conflict("无交割结果");
        }
        Map<Long, DbItem> itemsById = new LinkedHashMap<>();
        for (DbItem item : items) {
            itemsById.put(item.id(), item);
        }
        Map<Long, TradingGateway.Execution> byItem = new LinkedHashMap<>();
        Map<String, Long> seenExecutions = new HashMap<>();
        for (TradingGateway.Execution raw : results) {
            if (raw == null) {
                throw conflict("交割回报不能为空");
            }
            String executionId = raw.executionId() == null ? null : raw.executionId().trim();
            if (executionId == null || executionId.isEmpty()) {
                throw conflict("执行编号不能为空");
            }
            if (executionId.length() > 80) {
                throw conflict("执行编号长度不能超过 80");
            }
            DbItem item = itemsById.get(raw.itemId());
            if (item == null) {
                throw conflict("交割回报明细不属于该交易单: " + raw.itemId());
            }
            if (byItem.containsKey(item.id())) {
                throw conflict("同一交割明细存在重复回报: " + item.id());
            }
            if (seenExecutions.putIfAbsent(executionId, item.id()) != null) {
                throw conflict("同一执行编号存在重复回报: " + executionId);
            }
            BigDecimal amount = raw.amount();
            if (amount == null || amount.signum() < 0) {
                throw conflict("交割执行金额无效");
            }
            try {
                amount = amount.setScale(2, RoundingMode.UNNECESSARY);
            } catch (ArithmeticException e) {
                throw conflict("交割执行金额最多保留两位小数");
            }
            String reason = raw.reason() == null ? null : raw.reason().trim();
            if (reason != null && reason.isEmpty()) {
                reason = null;
            }
            if (reason != null && reason.length() > 200) {
                throw conflict("交割失败原因长度不能超过 200");
            }
            TradingGateway.Execution normalized;
            if (raw.success()) {
                if (amount.compareTo(item.amount()) != 0) {
                    throw conflict("执行金额不符");
                }
                normalized = new TradingGateway.Execution(executionId, item.id(), true, amount, null);
            } else {
                if (amount.signum() != 0) {
                    throw conflict("失败回报的执行金额应为 0");
                }
                if (reason == null) {
                    throw conflict("失败回报必须提供原因");
                }
                normalized = new TradingGateway.Execution(executionId, item.id(), false, BigDecimal.ZERO.setScale(2), reason);
            }
            byItem.put(item.id(), normalized);
        }
        if (byItem.size() != items.size()) {
            throw conflict("交割回报不完整：需覆盖交易单全部 " + items.size() + " 笔明细，实际有效 " + byItem.size() + " 笔");
        }
        return byItem;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private record DbItem(long id, String sourceCode, String targetCode, BigDecimal amount) {
    }
}
