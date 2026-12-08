package com.paypulse.backend.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Staff login credentials. */
public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password) {
}
