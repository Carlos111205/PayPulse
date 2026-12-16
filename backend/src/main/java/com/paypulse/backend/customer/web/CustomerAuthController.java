package com.paypulse.backend.customer.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Customer authentication endpoint: National ID (username) + phone number (password).
 */
@RestController
@RequestMapping("/api/v1/customer/auth")
public class CustomerAuthController {

    private final CustomerPortalService portalService;

    public CustomerAuthController(CustomerPortalService portalService) {
        this.portalService = portalService;
    }

    public record CustomerLoginRequest(
            @NotBlank String nationalId,
            @NotBlank String phoneNumber) {
    }

    public record CustomerTokenResponse(
            String accessToken,
            String tokenType,
            long expiresInSeconds,
            UUID customerId,
            String fullName,
            String phoneNumber,
            String role) {
    }

    @PostMapping("/login")
    public CustomerTokenResponse login(@Valid @RequestBody CustomerLoginRequest request) {
        CustomerPortalService.LoginResult res = portalService.login(request.nationalId(), request.phoneNumber());
        return new CustomerTokenResponse(
                res.accessToken(), "Bearer", res.expiresInSeconds(),
                res.customerId(), res.fullName(), res.phoneNumber(),
                CustomerPortalService.ROLE_CUSTOMER);
    }
}
