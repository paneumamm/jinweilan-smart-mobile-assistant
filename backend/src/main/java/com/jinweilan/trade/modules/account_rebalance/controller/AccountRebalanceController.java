package com.jinweilan.trade.modules.account_rebalance.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalancePreviewService;
import com.jinweilan.trade.modules.account_rebalance.CustomAccountPlans;
import com.jinweilan.trade.modules.account_rebalance.vo.AccountRebalancePreview;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

/** 标准预览保持原有契约；自定义目标使用独立的预览和确认入口。 */
@RestController
@RequestMapping("/api/account-rebalances")
public class AccountRebalanceController {
    public record CustomDraft(
            @NotEmpty @Size(max = 200)
            Map<@NotBlank @Size(max = 16) String,
                    @NotNull @Positive @DecimalMax("1") @Digits(integer = 1, fraction = 10) BigDecimal> weights) {}

    public record CustomConfirmation(
            @NotNull @Valid CustomDraft draft,
            @NotNull UUID requestId,
            @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String previewHash) {}

    private final AccountRebalancePreviewService previews;
    private final CustomAccountPlans customPlans;

    public AccountRebalanceController(AccountRebalancePreviewService previews, CustomAccountPlans customPlans) {
        this.previews = previews;
        this.customPlans = customPlans;
    }

    @GetMapping("/{account}/preview")
    public ApiResponse<AccountRebalancePreview> preview(@PathVariable int account) {
        return ApiResponse.ok(previews.preview(account));
    }

    @PostMapping("/{account}/custom-preview")
    public ApiResponse<CustomAccountPlans.CustomPreview> customPreview(
            @PathVariable int account, @Valid @RequestBody CustomDraft draft) {
        return ApiResponse.ok(customPlans.preview(account, draft));
    }

    @PostMapping("/{account}/custom-plans")
    public ApiResponse<List<Long>> confirmCustom(@PathVariable int account,
            @Valid @RequestBody CustomConfirmation input, Principal principal) {
        return ApiResponse.ok(customPlans.confirm(account, input, principal.getName()));
    }

    @GetMapping("/{account}/custom-plans")
    public ApiResponse<List<CustomAccountPlans.History>> customHistory(@PathVariable int account) {
        return ApiResponse.ok(customPlans.history(account));
    }
}
