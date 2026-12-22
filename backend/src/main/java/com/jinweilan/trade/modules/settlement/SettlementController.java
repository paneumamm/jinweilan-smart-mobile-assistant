package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.common.PageResult;
import com.jinweilan.trade.common.response.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settlements")
public class SettlementController {
    private final Settlements settlements;

    public SettlementController(Settlements settlements) {
        this.settlements = settlements;
    }

    @GetMapping
    public ApiResponse<PageResult<SettlementView>> list(
            @RequestParam(required = false) @Positive Integer account,
            @RequestParam(required = false) @Pattern(regexp = "SUCCESS|FAIL") String outcome,
            @RequestParam(required = false) @Pattern(regexp = "OPEN|REBALANCE|CORRECTION") String kind,
            @RequestParam(required = false) @Size(max = 16) String fund,
            @RequestParam(required = false) @Size(max = 32) String category,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var filter = new SettlementFilter(account, outcome, kind, fund, category, null, page, size);
        return ApiResponse.ok(settlements.list(filter));
    }

    @GetMapping("/{id}")
    public ApiResponse<SettlementView> detail(@PathVariable @Positive long id) {
        return ApiResponse.ok(settlements.detail(id));
    }
}
