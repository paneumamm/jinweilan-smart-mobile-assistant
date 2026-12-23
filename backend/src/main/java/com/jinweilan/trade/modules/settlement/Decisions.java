package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.integration.trading.TradingGateway;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.order.Leg;
import com.jinweilan.trade.modules.order.Orders;
import com.jinweilan.trade.modules.order.enums.OrderStatus;
import com.jinweilan.trade.modules.order.service.FundTradeValidator;
import com.jinweilan.trade.modules.order.service.OrderStatePolicy;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.jinweilan.trade.common.Conflict.require;

/**
 * Phase 5 集成后的唯一 HTTP 决策编排（A 负责状态/接口/锁序，D 负责回执入账与交割查询）。
 * 最外层显式 READ_COMMITTED：先无锁定位，再账户行锁、交易单 PENDING 锁定读；完成参数/数量/当前基金复核后
 * 才调用同步网关，最终把逐笔回执委托 D 的 SettlementReceipts 做幂等校验、交割写入、成功腿入账和订单汇总。
 * 同一事务提交/回滚，不在订单或决策层重复实现交割/持仓写入规则。
 */
@Service
public class Decisions {
    private final TradingGateway gateway;
    private final Orders orders;
    private final Accounts accounts;
    private final JdbcTemplate db;
    private final FundTradeValidator fundTradeValidator;
    private final SettlementReceipts receipts;

    public Decisions(TradingGateway gateway, Orders orders, Accounts accounts, JdbcTemplate db,
                     FundTradeValidator fundTradeValidator, SettlementReceipts receipts) {
        this.gateway = gateway;
        this.orders = orders;
        this.accounts = accounts;
        this.db = db;
        this.fundTradeValidator = fundTradeValidator;
        this.receipts = receipts;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String decide(long id, String actor, TradingGateway.Scenario scenario, String rejection) {
        String normalizedRejection = validateInput(scenario, rejection);
        Integer locatedAccount = orders.findAccountId(id);
        require(locatedAccount != null, "交易单不存在或已处理");

        // PR #4 锁序：定位无锁 → 账户行锁 → 订单 PENDING 锁定读；与制单/计划批次保持统一账户→订单顺序。
        accounts.lock("ACCOUNT", locatedAccount);
        int account = orders.lock(id);
        require(account == locatedAccount, "交易单账户与锁定账户不一致");

        if (scenario == null) {
            orders.finish(id, actor, OrderStatus.REJECTED.name(), normalizedRejection);
            return OrderStatus.REJECTED.name();
        }

        List<DbItem> items = loadItems(id);
        OrderStatePolicy.requireScenarioForItems(scenario, items.size());
        // 执行前按最新已提交基金状态复核；暂停时禁止执行但上面的驳回分支仍允许。
        fundTradeValidator.requireTradable(items.stream()
                .map(item -> new Leg(item.sourceCode(), item.targetCode(), item.amount())).toList());

        TradingGateway.Receipt receipt = gateway.submitOrder(new TradingGateway.Instruction(id, scenario));
        require(receipt != null && receipt.orderId() == id, "模拟受理回执与交易单不匹配");
        List<TradingGateway.Execution> results = gateway.queryExecutionResult(receipt);
        // D 的 SettlementReceipts 统一完成回执完整性/幂等/冲突校验、交割、逐笔明细状态、成功腿入账与主单汇总。
        return receipts.ingest(id, results, actor);
    }

    private List<DbItem> loadItems(long orderId) {
        List<DbItem> items = db.query("""
                SELECT id,source_code,target_code,amount FROM trade_item WHERE order_id=? ORDER BY id FOR UPDATE
                """, (rs, row) -> new DbItem(rs.getLong("id"), rs.getString("source_code"),
                rs.getString("target_code"), rs.getBigDecimal("amount")), orderId);
        require(!items.isEmpty(), "交易单无交易明细");
        return items;
    }

    /** 请求参数规范化：只允许 scenario/rejection 二选一；驳回原因 trim 后 1–200 字。 */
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

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record DbItem(long id, String sourceCode, String targetCode, BigDecimal amount) {
    }
}
