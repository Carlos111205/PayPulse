package com.paypulse.backend.payment.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Unified mobile-money payment endpoints for client DPC devices and staff apps.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class UnifiedPaymentController {

    private final CustomerPortalService portalService;

    public UnifiedPaymentController(CustomerPortalService portalService) {
        this.portalService = portalService;
    }

    public record UnifiedInitiateRequest(
            @NotNull UUID contractId,
            BigDecimal amount,
            String payerMsisdn,
            String payerEmail,
            String gateway) {
    }

    @PostMapping("/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentController.InitiateResponse initiate(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @Valid @RequestBody UnifiedInitiateRequest request) {
        PaymentService.InitiatedPayment payment = portalService.initiateUnifiedPayment(
                principal.id(),
                principal.role(),
                request.contractId(),
                request.amount(),
                request.payerMsisdn(),
                request.payerEmail(),
                request.gateway());
        return new PaymentController.InitiateResponse(
                payment.paymentId(),
                payment.reference(),
                payment.status(),
                payment.browserUrl(),
                payment.pollUrl(),
                payment.instructions());
    }

    @GetMapping("/{paymentId:[0-9a-fA-F-]+}/status")
    public CustomerPortalService.PaymentStatusView status(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable UUID paymentId) {
        return portalService.checkUnifiedPaymentStatus(principal.id(), principal.role(), paymentId);
    }
}
