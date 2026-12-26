package com.jinweilan.trade.modules.system.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.modules.system.DemoData;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("dev & !prod")
public class DemoResetController {
    public record ResetRequest(String confirmation, Long latestOrderId) {}

    private final DemoData demo;

    public DemoResetController(DemoData demo) {
        this.demo = demo;
    }

    @PostMapping("/api/demo/reset")
    public ApiResponse<String> reset(@RequestBody ResetRequest request) {
        if (!"RESET_DEMO".equals(request.confirmation()) || request.latestOrderId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请确认重置教学数据");
        }
        demo.reset(request.latestOrderId());
        return ApiResponse.ok("教学数据已重置");
    }
}
