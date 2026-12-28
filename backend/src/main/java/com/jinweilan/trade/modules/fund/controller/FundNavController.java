package com.jinweilan.trade.modules.fund.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.fund.service.FundNavHistory;
import com.jinweilan.trade.modules.fund.service.FundNavImport;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/fund-nav")
public class FundNavController {
    private final FundNavHistory history;
    private final FundNavImport importer;

    public FundNavController(FundNavHistory history, FundNavImport importer) {
        this.history = history;
        this.importer = importer;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> byDate(@RequestParam LocalDate date) {
        return ApiResponse.ok(history.catalog(date));
    }

    @GetMapping("/history")
    public ApiResponse<List<FundNavHistory.Quote>> range(@RequestParam String code,
            @RequestParam LocalDate start, @RequestParam LocalDate end) {
        if (code.isBlank() || code.length() > 16 || start.isAfter(end)
                || start.getYear() < 1000 || end.getYear() > 9999) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "基金代码或日期范围无效");
        }
        return ApiResponse.ok(history.range(code, start, end));
    }

    @PostMapping("/import")
    public ApiResponse<FundNavImport.Result> apply(@Valid @RequestBody FundNavImport.Batch batch) {
        return ApiResponse.ok(importer.apply(batch));
    }
}
