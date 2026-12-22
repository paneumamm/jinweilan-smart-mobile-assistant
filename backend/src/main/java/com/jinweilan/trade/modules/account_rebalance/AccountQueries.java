package com.jinweilan.trade.modules.account_rebalance;

import com.jinweilan.trade.modules.account.Account;
import com.jinweilan.trade.modules.account.Accounts;
import com.jinweilan.trade.modules.portfolio.Portfolios;
import com.jinweilan.trade.modules.portfolio_rebalance.Allocation;
import com.jinweilan.trade.modules.position.Position;
import com.jinweilan.trade.modules.position.Positions;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 账户调仓对外查询服务：财富账户、持仓明细及标准配置快照。 */
@Service
public class AccountQueries {
    private final Accounts accounts;
    private final Positions positions;
    private final Portfolios portfolios;

    public AccountQueries(Accounts accounts, Positions positions, Portfolios portfolios) {
        this.accounts = accounts;
        this.positions = positions;
        this.portfolios = portfolios;
    }

    @Transactional(readOnly = true)
    public List<Account> accounts() {
        return accounts.list();
    }

    @Transactional(readOnly = true)
    public Account account(int id) {
        return accounts.find(id);
    }

    @Transactional(readOnly = true)
    public List<Position> holdings(int account) {
        accounts.find(account);
        return positions.list(account);
    }

    @Transactional(readOnly = true)
    public Allocation snapshot(int account) {
        accounts.find(account);
        return portfolios.snapshot(account);
    }
}
