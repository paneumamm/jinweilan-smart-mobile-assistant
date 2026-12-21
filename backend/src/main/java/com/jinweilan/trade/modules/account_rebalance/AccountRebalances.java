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

    public AccountRebalances(Accounts accounts, Plans plans) {
        this.accounts = accounts;
        this.plans = plans;
    }

    @Transactional
    public List<Long> create(int account, UUID key, String actor) {
        accounts.find(account);
        return plans.create("ACCOUNT", account, key, actor);
    }
}
