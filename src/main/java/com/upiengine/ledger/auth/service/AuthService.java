package com.upiengine.ledger.auth.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.upiengine.ledger.auth.domain.RefreshToken;
import com.upiengine.ledger.auth.repo.RefreshTokenRepository;
import com.upiengine.ledger.auth.web.AuthDtos.AuthResponse;
import com.upiengine.ledger.auth.web.AuthDtos.LoginRequest;
import com.upiengine.ledger.auth.web.AuthDtos.LogoutRequest;
import com.upiengine.ledger.auth.web.AuthDtos.RefreshRequest;
import com.upiengine.ledger.auth.web.AuthDtos.RegisterRequest;
import com.upiengine.ledger.user.web.UserDtos.UserResponse;
import com.upiengine.ledger.common.error.ApiException;
import com.upiengine.ledger.common.error.ErrorCode;
import com.upiengine.ledger.security.SecurityProperties;
import com.upiengine.ledger.security.JwtService;
import com.upiengine.ledger.user.domain.User;
import com.upiengine.ledger.user.domain.UserStatus;
import com.upiengine.ledger.user.repo.UserRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";
    // Dummy hash used when user does not exist to keep login timing/behavior closer and avoid user enumeration.
    private static final String DUMMY_PASSWORD_HASH =
            "$argon2id$v=19$m=16384,t=2,p=1$4m0qfY0u2m3Jr2v8S4a2sA$7g7Jv9Yxv0M0aJm7c7Y9n3QmJ6m2m3o0q8m5f8n8n4M";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenHashService tokenHashService;
    private final SecurityProperties properties;
    private final Clock clock;
    private final TransactionTemplate requiresNewTx;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
            JwtService jwtService, TokenHashService tokenHashService, SecurityProperties properties, Clock clock,
            PlatformTransactionManager txManager) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenHashService = tokenHashService;
        this.properties = properties;
        this.clock = clock;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        Instant now = Instant.now(clock);
        String email = normalizeEmail(request.email());
        UUID userId = UUID.randomUUID();
        User user = new User(userId, email, passwordEncoder.encode(request.password()), UserStatus.ACTIVE,
                0, null, now, now, 0);
        try {
            users.insert(user);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Email already registered");
        }
        users.assignRole(userId, "ROLE_USER", now);
        return issueTokens(userId, email, List.of("ROLE_USER"), now);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        Instant now = Instant.now(clock);
        String email = normalizeEmail(request.email());
        User user = users.findByEmail(email).orElse(null);

        if (user == null) {
            // Perform dummy verification so unknown-user path is not trivially distinguishable.
            passwordEncoder.matches(request.password(), DUMMY_PASSWORD_HASH);
            throw invalidCredentials();
        }

        if (user.isLocked(now)) {
            throw new ApiException(HttpStatus.LOCKED, ErrorCode.ACCOUNT_LOCKED, "Account is temporarily locked");
        }
        if (user.status() == UserStatus.LOCKED && user.lockedUntil() != null && !user.lockedUntil().isAfter(now)) {
            users.unlockIfExpired(user.id(), now);
            user = users.findById(user.id()).orElseThrow();
        }
        if (user.status() == UserStatus.DISABLED) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED, "Account is disabled");
        }

        if (!passwordEncoder.matches(request.password(), user.passwordHash())) {
            final Instant lockedUntil = now.plus(properties.lockout().duration());
            final UUID userId = user.id();
            User after = requiresNewTx.execute(status -> {
                users.recordFailedLogin(userId, properties.lockout().maxFailures(), now, lockedUntil);
                return users.findById(userId).orElseThrow();
            });
            if (after.status() == UserStatus.LOCKED) {
                throw new ApiException(HttpStatus.LOCKED, ErrorCode.ACCOUNT_LOCKED, "Account is temporarily locked");
            }
            throw invalidCredentials();
        }

        final UUID userId = user.id();
        requiresNewTx.executeWithoutResult(status -> users.resetFailures(userId, now));
        List<String> roles = users.findRoleNames(user.id());
        return issueTokens(user.id(), user.email(), roles, now);
    }

    public AuthResponse refresh(RefreshRequest request) {
        final Instant now = Instant.now(clock);
        final String hash = tokenHashService.sha256Hex(request.refreshToken());

        record Result(AuthResponse response, UUID familyToRevoke, boolean reuse) {}

        Result result = requiresNewTx.execute(status -> {
            RefreshToken existing = refreshTokens.findByHashForUpdate(hash)
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_INVALID,
                            "Refresh token is invalid"));

            if (existing.isExpired(now)) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_INVALID, "Refresh token is expired");
            }
            if (existing.isRevoked()) {
                // mark for family revocation after this tx commits
                return new Result(null, existing.familyId(), true);
            }

            User user = users.findById(existing.userId())
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_INVALID,
                            "Refresh token is invalid"));
            if (user.status() != UserStatus.ACTIVE) {
                throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED, "Account is not active");
            }

            List<String> roles = users.findRoleNames(user.id());
            UUID newId = UUID.randomUUID();
            String newRaw = tokenHashService.newOpaqueToken();
            String newHash = tokenHashService.sha256Hex(newRaw);
            Instant refreshExpiry = now.plus(properties.refresh().ttl());

            // Insert replacement first (FK target), then atomically revoke the presented token.
            refreshTokens.insert(new RefreshToken(newId, user.id(), existing.familyId(), newHash, now, refreshExpiry,
                    null, null, null));
            int revoked = refreshTokens.revokeActiveById(existing.id(), now, newId);
            if (revoked != 1) {
                return new Result(null, existing.familyId(), true);
            }

            String access = jwtService.issueAccessToken(user.id(), user.email(), roles);
            Instant accessExpiry = now.plus(properties.jwt().accessTokenTtl());
            AuthResponse response = new AuthResponse(access, "Bearer", accessExpiry, newRaw, refreshExpiry,
                    new UserResponse(user.id(), user.email(), user.status().name(), roles));
            return new Result(response, null, false);
        });

        if (result.reuse()) {
            // Commit revocation in a separate transaction so it persists regardless.
            requiresNewTx.executeWithoutResult(status -> refreshTokens.revokeFamily(result.familyToRevoke(), now, now));
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_REUSED,
                    "Refresh token reuse detected; session family revoked");
        }
        return result.response();
    }

    @Transactional
    public void logout(LogoutRequest request) {
        Instant now = Instant.now(clock);
        String hash = tokenHashService.sha256Hex(request.refreshToken());
        refreshTokens.findByHashForUpdate(hash).ifPresent(token -> {
            if (!token.isRevoked()) {
                refreshTokens.revokeById(token.id(), now);
            }
        });
    }

    private AuthResponse issueTokens(UUID userId, String email, List<String> roles, Instant now) {
        UUID familyId = UUID.randomUUID();
        UUID refreshId = UUID.randomUUID();
        String rawRefresh = tokenHashService.newOpaqueToken();
        String refreshHash = tokenHashService.sha256Hex(rawRefresh);
        Instant refreshExpiry = now.plus(properties.refresh().ttl());
        refreshTokens.insert(new RefreshToken(refreshId, userId, familyId, refreshHash, now, refreshExpiry,
                null, null, null));

        String access = jwtService.issueAccessToken(userId, email, roles);
        Instant accessExpiry = now.plus(properties.jwt().accessTokenTtl());
        User user = users.findById(userId).orElseThrow();
        return new AuthResponse(access, "Bearer", accessExpiry, rawRefresh, refreshExpiry,
                new UserResponse(user.id(), user.email(), user.status().name(), roles));
    }

    private ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.INVALID_CREDENTIALS, INVALID_CREDENTIALS_MESSAGE);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
