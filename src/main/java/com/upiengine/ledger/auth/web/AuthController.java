package com.upiengine.ledger.auth.web;

import com.upiengine.ledger.auth.service.AuthRateLimiter;
import com.upiengine.ledger.auth.service.AuthService;
import com.upiengine.ledger.auth.web.AuthDtos.AuthResponse;
import com.upiengine.ledger.auth.web.AuthDtos.LoginRequest;
import com.upiengine.ledger.auth.web.AuthDtos.LogoutRequest;
import com.upiengine.ledger.auth.web.AuthDtos.RefreshRequest;
import com.upiengine.ledger.auth.web.AuthDtos.RegisterRequest;
import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.security.SecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimiter rateLimiter;
    private final SecurityProperties properties;

    public AuthController(AuthService authService, AuthRateLimiter rateLimiter, SecurityProperties properties) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        enforceRateLimit(http, "register");
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        enforceRateLimit(http, "login");
        return authService.login(request);
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        enforceRateLimit(http, "refresh");
        return authService.refresh(request);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request, HttpServletRequest http) {
        enforceRateLimit(http, "logout");
        authService.logout(request);
        return ResponseEntity.noContent().build();
    }

    private void enforceRateLimit(HttpServletRequest request, String action) {
        String ip = clientIp(request);
        if (!rateLimiter.allow("auth:" + action + ":" + ip)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.RATE_LIMITED,
                    "Too many authentication requests. Please retry later.");
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (properties.rateLimit().trustForwardedFor()) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }
}
