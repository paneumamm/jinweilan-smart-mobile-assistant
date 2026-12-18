package com.jinweilan.trade;

import com.jinweilan.trade.common.exception.ApiErrors;
import com.jinweilan.trade.modules.system.controller.HealthController;
import com.jinweilan.trade.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(HealthController.class)
@ActiveProfiles("test")
@Import({SecurityConfig.class, ApiErrors.class})
class HealthTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;

    @Test
    void readiness() throws Exception {
        when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.database").value("UP"));
        verify(jdbc).queryForObject("SELECT 1", Integer.class);
    }

    @Test
    void unavailable() throws Exception {
        when(jdbc.queryForObject("SELECT 1", Integer.class))
                .thenThrow(new CannotGetJdbcConnectionException("offline"));
        mvc.perform(get("/api/health")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(50300));
    }

    @Test
    void liveness() throws Exception {
        mvc.perform(get("/api/health?probe=live")).andExpect(status().isOk());
        verifyNoInteractions(jdbc);
    }

    @Test
    void invalidProbe() throws Exception {
        mvc.perform(get("/api/health?probe=bad")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void privateRoute() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40100));
    }
}
