package com.jinweilan.trade.modules.account_rebalance;

import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 单户调仓入口：校验账户并委托共享计划服务制单。 */
@Service
public class AccountRebalances {
    private final Accounts accounts;
    private final Plans plans;
    private final CustomAccountPlans customPlans;

    public AccountRebalances(Accounts accounts, Plans plans, CustomAccountPlans customPlans) {
        this.accounts = accounts;
        this.plans = plans;
        this.customPlans = customPlans;
    }

    @Transactional
    public List<Long> create(int account, UUID key, String actor) {
        // 先取得目标账户行锁，再建立普通读快照，避免可重复读下等待锁后仍用旧快照漏判待处理单。
        accounts.lock("ACCOUNT", account);
        accounts.find(account);
        customPlans.requireStandardRequest(key);
        return plans.create("ACCOUNT", account, key, actor);
    }
}
