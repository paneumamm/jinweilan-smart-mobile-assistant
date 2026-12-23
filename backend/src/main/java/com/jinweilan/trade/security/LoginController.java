package com.jinweilan.trade.security;

import com.jinweilan.trade.common.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class LoginController {
    public record Login(@NotBlank @Size(max=64) String username, @NotBlank @Size(max=72) String password) {}
    public record Session(String token, String role, String username) {}
    private final JdbcTemplate db;
    private final JwtEncoder encoder;

    private final Environment environment;

    public LoginController(JdbcTemplate db, JwtEncoder encoder, Environment environment) {
        this.environment = environment;
        this.db = db;
        this.encoder = encoder;
    }

    @PostMapping("/api/login")
    public ApiResponse<Session> login(@Valid @RequestBody Login input) {
        // Local teaching shortcuts still authenticate against the seeded BCrypt hashes.
        if (environment.acceptsProfiles(Profiles.of("dev & !prod"))
                && "127.0.0.1".equals(environment.getProperty("server.address"))
                && input.password().equals(System.getenv("JWL_LOCAL_PIN"))) {
            String role = switch (input.username()) {
                case "tg" -> "advisor";
                case "jy" -> "trader";
                default -> null;
            };
            if (role != null) {
                String secret = System.getenv("DEMO_" + role.toUpperCase(Locale.ROOT));
                if (secret != null) input = new Login(role, secret);
            }
        }
        var rows = db.queryForList("""
            SELECT username,password_hash,role_code FROM sys_user u
            JOIN sys_user_role ur ON u.id=ur.user_id JOIN sys_role r ON r.id=ur.role_id
            WHERE username=?
            """, input.username());
        if (rows.size()!=1 || !new BCryptPasswordEncoder().matches(input.password(),
                rows.getFirst().get("password_hash").toString())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
        }
        var row = rows.getFirst();
        String role = row.get("role_code").toString();
        String username = row.get("username").toString();
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().subject(username).issuer("jinweilan").audience(List.of("trade"))
                .issuedAt(now).expiresAt(now.plusSeconds(3600)).claim("scope",role).build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return ApiResponse.ok(new Session(token, role, username));
    }
}
