package com.paypulse.backend.identity.service;

import com.paypulse.backend.common.crypto.Hashing;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.identity.domain.RefreshToken;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.RefreshTokenRepository;
import com.paypulse.backend.identity.repo.UserRepository;
import com.paypulse.backend.security.AppUserPrincipal;
import com.paypulse.backend.security.JwtService;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

/**
 * Staff authentication: password login, rotating refresh tokens and logout.
 *
 * <p>Access tokens are short-lived JWTs ({@link JwtService}); refresh tokens are
 * opaque 256-bit random strings stored only as a SHA-256 hash. Each refresh
 * rotates the token (the previous one is revoked and linked via
 * {@code replacedBy}) so a stolen refresh token is single-use and detectable.
 */
@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AuthService(AuthenticationManager authenticationManager,
                       JwtService jwtService,
                       RefreshTokenRepository refreshTokenRepository,
                       UserRepository userRepository,
                       Clock clock) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional
    public IssuedTokens login(String email, String password) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(normalizedEmail, password));
        } catch (AuthenticationException e) {
            // Never reveal whether the email exists.
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid email or password");
        }
        AppUserPrincipal principal = (AppUserPrincipal) authentication.getPrincipal();
        User user = userRepository.findById(principal.id())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Unknown user"));
        String accessToken = jwtService.issueAccessToken(
                principal.id(), principal.getUsername(), principal.fullName(), principal.role());
        String refreshToken = issueRefreshToken(user);
        return new IssuedTokens(accessToken, refreshToken, jwtService.accessTtlSeconds());
    }

    @Transactional
    public IssuedTokens refresh(String rawRefreshToken) {
        RefreshToken existing = refreshTokenRepository.findByTokenHash(Hashing.sha256Hex(rawRefreshToken))
                .orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID, "Unknown refresh token"));
        if (existing.isRevoked()) {
            // Re-use of a rotated token: treat the whole family as compromised.
            throw new ApiException(ErrorCode.TOKEN_INVALID, "Refresh token has been revoked");
        }
        if (existing.getExpiresAt().isBefore(Instant.now(clock))) {
            throw new ApiException(ErrorCode.TOKEN_EXPIRED, "Refresh token expired");
        }
        User user = existing.getUser();
        if (!user.isActive()) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Account is disabled");
        }

        String newRaw = newRefreshTokenValue();
        RefreshToken replacement = buildToken(user, newRaw);
        refreshTokenRepository.save(replacement);
        existing.setRevoked(true);
        existing.setReplacedBy(replacement.getId());
        refreshTokenRepository.save(existing);

        AppUserPrincipal principal = AppUserPrincipal.from(user);
        String accessToken = jwtService.issueAccessToken(
                principal.id(), principal.getUsername(), principal.fullName(), principal.role());
        return new IssuedTokens(accessToken, newRaw, jwtService.accessTtlSeconds());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenRepository.findByTokenHash(Hashing.sha256Hex(rawRefreshToken)).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
    }

    private String issueRefreshToken(User user) {
        String raw = newRefreshTokenValue();
        refreshTokenRepository.save(buildToken(user, raw));
        return raw;
    }

    private RefreshToken buildToken(User user, String rawValue) {
        RefreshToken token = new RefreshToken();
        token.setId(UUID.randomUUID());
        token.setUser(user);
        token.setTokenHash(Hashing.sha256Hex(rawValue));
        token.setExpiresAt(Instant.now(clock).plusSeconds(jwtService.refreshTtlSeconds()));
        token.setRevoked(false);
        return token;
    }

    private static String newRefreshTokenValue() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
