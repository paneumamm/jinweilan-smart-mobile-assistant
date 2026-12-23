package com.jinweilan.trade.modules.account_rebalance.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalancePreviewService;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 账户调仓只读预览接口；实际制单仍走既有 POST /api/plans（scope=ACCOUNT）。 */
@RestController
@RequestMapping("/api/account-rebalances")
public class AccountRebalanceController {
    private final AccountRebalancePreviewService previews;

    public AccountRebalanceController(AccountRebalancePreviewService previews) {
        this.previews = previews;
    }

    @GetMapping("/{account}/preview")
    public ApiResponse<AccountRebalancePreview> preview(@PathVariable int account) {
        return ApiResponse.ok(previews.preview(account));
    }
}
