package com.jinweilan.trade.modules.system.controller;

import java.security.Principal;
import java.util.*;
import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.integration.trading.TradingGateway.Scenario;
import com.jinweilan.trade.modules.account_rebalance.AccountRebalances;
import com.jinweilan.trade.modules.correction.Corrections;
import com.jinweilan.trade.modules.portfolio_rebalance.Plans;
import com.jinweilan.trade.modules.settlement.Decisions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class TradeController {
    public record Plan(@NotNull @Pattern(regexp="ACCOUNT|PORTFOLIO") String scope,
                       @Positive int subject, @NotNull UUID requestId) {}
    // 驳回原因由决策服务 trim 后校验非空及最长 200 字；同时提供/均未提供/非法原因返回参数错误 400。
    public record Decision(Scenario scenario,String rejection) {}
    public record Correction(@Positive long settlement,@NotBlank @Size(max=16) String target) {}

    private final Plans plans;
    private final AccountRebalances accountRebalances;
    private final Decisions decisions;
    private final Corrections corrections;

    public TradeController(Plans plans, AccountRebalances accountRebalances, Decisions decisions, Corrections corrections) {
        this.plans=plans;
        this.accountRebalances=accountRebalances;
        this.decisions=decisions;
        this.corrections=corrections;
    }

    @PostMapping("/plans")
    public ApiResponse<List<Long>> plan(@Valid @RequestBody Plan plan, Principal principal) {
        List<Long> ids = "ACCOUNT".equals(plan.scope())
                ? accountRebalances.create(plan.subject(),plan.requestId(),principal.getName())
                : plans.create(plan.scope(),plan.subject(),plan.requestId(),principal.getName());
        return ApiResponse.ok(ids);
    }

    @PostMapping("/orders/{id}/decision")
    public ApiResponse<String> decide(@PathVariable long id,@Valid @RequestBody Decision decision,Principal principal) {
        return ApiResponse.ok(decisions.decide(id,principal.getName(),decision.scenario(),decision.rejection()));
    }

    @PostMapping("/corrections")
    public ApiResponse<Long> resend(@Valid @RequestBody Correction input, Principal principal) {
        return ApiResponse.ok(corrections.resend(input.settlement(),input.target(),principal.getName()));
    }
}
