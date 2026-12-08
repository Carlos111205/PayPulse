package com.paypulse.backend.identity.web;

import com.paypulse.backend.security.AppUserPrincipal;

import java.util.UUID;

/** Public representation of the authenticated staff user. */
public record UserResponse(UUID id, String email, String fullName, String role) {

    public static UserResponse from(AppUserPrincipal principal) {
        return new UserResponse(principal.id(), principal.getUsername(), principal.fullName(), principal.role());
    }
}
