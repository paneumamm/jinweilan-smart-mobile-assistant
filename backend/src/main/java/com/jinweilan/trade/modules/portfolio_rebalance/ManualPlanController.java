package com.jinweilan.trade.modules.portfolio_rebalance;

import com.jinweilan.trade.common.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/portfolio-plans")
public class ManualPlanController {
    public record Draft(@Positive int portfolio,
                        @NotEmpty Map<String, @NotNull @Positive @DecimalMax("1")
                                @Digits(integer=1, fraction=10) BigDecimal> weights,
                        @NotEmpty Map<String, @NotNull @Positive @DecimalMax("1")
                                @Digits(integer=1, fraction=10) BigDecimal> original) {}
    public record Confirmation(@NotNull @Valid Draft draft, @NotNull UUID requestId,
                               @NotBlank @Size(max=64) String previewHash) {}

    private final ManualPlans plans;

    public ManualPlanController(ManualPlans plans) {
        this.plans = plans;
    }

    @PostMapping("/preview")
    public ApiResponse<ManualPlans.Preview> preview(@Valid @RequestBody Draft draft) {
        return ApiResponse.ok(plans.preview(draft));
    }

    @PostMapping
    public ApiResponse<List<Long>> confirm(@Valid @RequestBody Confirmation input, Principal principal) {
        return ApiResponse.ok(plans.confirm(input, principal.getName()));
    }
}
