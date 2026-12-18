package com.jinweilan.trade.modules.system.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import jakarta.validation.constraints.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    public record Health(String status, String database) {}

    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/health")
    public ResponseEntity<ApiResponse<Health>> check(
            @RequestParam(defaultValue = "ready") @Pattern(regexp = "live|ready") String probe) {
        if ("live".equals(probe)) {
            return ResponseEntity.ok(ApiResponse.ok(new Health("UP", "SKIPPED")));
        }
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            return ResponseEntity.ok(ApiResponse.ok(new Health("UP", "UP")));
        } catch (DataAccessException ex) {
            return ResponseEntity.status(503).body(new ApiResponse<>(50300, "数据库不可用",
                    new Health("DOWN", "DOWN")));
        }
    }
}
