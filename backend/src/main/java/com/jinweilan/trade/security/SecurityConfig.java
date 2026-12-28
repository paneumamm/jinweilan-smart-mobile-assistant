package com.jinweilan.trade.security;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.core.*;
import org.springframework.http.HttpMethod;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jinweilan.trade.common.response.ApiResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecretKey signingKey() throws Exception {
        KeyGenerator generator = KeyGenerator.getInstance("HmacSHA256");
        generator.init(256);
        return generator.generateKey();
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder decoder(SecretKey key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("jinweilan"),
                new JwtClaimValidator<java.util.List<String>>("aud", a -> a != null && a.contains("trade"))));
        return decoder;
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, Environment env, ObjectMapper json) throws Exception {
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
                .oauth2ResourceServer(o -> o.jwt(jwt -> {}).authenticationEntryPoint((req,res,ex) -> {
                    res.setStatus(401);
                    res.setContentType("application/json;charset=UTF-8");
                    json.writeValue(res.getOutputStream(), ApiResponse.error(40100, "登录已失效"));
                }))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.POST, "/api/login").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/workspace","/api/settlements","/api/settlements/**","/api/corrections","/api/corrections/**").hasAnyAuthority("SCOPE_advisor","SCOPE_trader");
                    auth.requestMatchers(HttpMethod.POST, "/api/plans","/api/corrections",
                            "/api/portfolio-plans/preview", "/api/portfolio-plans", "/api/fund-nav/import").hasAuthority("SCOPE_advisor");
                    auth.requestMatchers(HttpMethod.GET, "/api/fund-nav", "/api/fund-nav/history").hasAnyAuthority("SCOPE_advisor","SCOPE_trader");
                    auth.requestMatchers(HttpMethod.GET, "/api/orders", "/api/orders/*", "/api/orders/*/logs",
                            "/api/orders/*/rebalance-result").hasAnyAuthority("SCOPE_advisor","SCOPE_trader");
                    auth.requestMatchers(HttpMethod.GET, "/api/account-rebalances/*/preview",
                            "/api/account-rebalances/*/custom-plans").hasAnyAuthority("SCOPE_advisor","SCOPE_trader");
                    auth.requestMatchers(HttpMethod.POST, "/api/account-rebalances/*/custom-preview",
                            "/api/account-rebalances/*/custom-plans").hasAuthority("SCOPE_advisor");
                    auth.requestMatchers(HttpMethod.POST, "/api/orders").hasAuthority("SCOPE_advisor");
                    auth.requestMatchers(HttpMethod.POST, "/api/orders/*/decision").hasAuthority("SCOPE_trader");
                    auth.requestMatchers("/api/health").permitAll();
                    if (env.acceptsProfiles(org.springframework.core.env.Profiles.of("dev & !prod"))) {
                        auth.requestMatchers(HttpMethod.POST, "/api/demo/reset").hasAuthority("SCOPE_advisor");
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.anyRequest().denyAll();
                })
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    json.writeValue(response.getOutputStream(), ApiResponse.error(40100, "未认证"));
                }).accessDeniedHandler((request, response, ex) -> {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    json.writeValue(response.getOutputStream(), ApiResponse.error(40300, "禁止访问"));
                })).build();
    }
}
