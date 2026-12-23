package com.jinweilan.trade.modules.correction;

import com.jinweilan.trade.common.PageResult;
import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.settlement.SettlementView;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/corrections")
public class CorrectionController {
    private final CorrectionQueries queries;

    public CorrectionController(CorrectionQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    public ApiResponse<PageResult<CorrectionView>> list(
            @RequestParam(required = false) @Positive Integer account,
            @RequestParam(required = false) @Pattern(regexp = "PENDING|SUCCESS|PARTIAL|FAIL|REJECTED") String status,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(queries.list(account, status, page, size));
    }

    @GetMapping("/failed")
    public ApiResponse<PageResult<SettlementView>> failed(
            @RequestParam(required = false) @Positive Integer account,
            @RequestParam(required = false) @Size(max = 32) String category,
            @RequestParam(required = false) @Pattern(regexp = "ALL|UNRETRIED|RETRIED") String state,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(queries.failed(account, category, state, page, size));
    }

    @GetMapping("/{settlementId}")
    public ApiResponse<CorrectionView> detail(@PathVariable @Positive long settlementId) {
        return ApiResponse.ok(queries.detail(settlementId));
    }

    @GetMapping("/{settlementId}/alternatives")
    public ApiResponse<List<AlternativeFund>> alternatives(@PathVariable @Positive long settlementId) {
        return ApiResponse.ok(queries.alternatives(settlementId));
    }
}
