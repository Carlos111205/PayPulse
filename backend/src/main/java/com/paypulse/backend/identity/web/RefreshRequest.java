package com.paypulse.backend.identity.web;

import jakarta.validation.constraints.NotBlank;

/** Request to exchange a refresh token for a new access token. */
public record RefreshRequest(@NotBlank String refreshToken) {
}
