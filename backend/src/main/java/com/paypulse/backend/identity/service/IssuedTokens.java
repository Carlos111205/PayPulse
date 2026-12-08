package com.paypulse.backend.identity.service;

/** Internal result of a successful authentication: an access + refresh pair. */
public record IssuedTokens(String accessToken, String refreshToken, long expiresInSeconds) {
}
