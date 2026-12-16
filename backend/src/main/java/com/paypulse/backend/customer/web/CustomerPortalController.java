package com.paypulse.backend.customer.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.payment.web.PaymentController;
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
 * Customer self-service portal endpoints (view contracts/balances and pay anywhere via Pesepay).
 */
@RestController
@RequestMapping("/api/v1/customer")
public class CustomerPortalController {

    private final CustomerPortalService portalService;

    public CustomerPortalController(CustomerPortalService portalService) {
        this.portalService = portalService;
    }

    public record CustomerPayRequest(
            @NotNull UUID contractId,
            BigDecimal amount,
            String payerMsisdn,
            String payerEmail) {
    }

    @GetMapping("/me")
    public CustomerPortalService.PortfolioView me(@AuthenticationPrincipal AppUserPrincipal principal) {
        return portalService.portfolio(principal.id());
    }

    @PostMapping("/payments/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentController.InitiateResponse initiatePayment(@AuthenticationPrincipal AppUserPrincipal principal,
                                                              @Valid @RequestBody CustomerPayRequest request) {
        PaymentService.InitiatedPayment payment = portalService.initiatePayment(
                principal.id(), request.contractId(), request.amount(),
                request.payerMsisdn(), request.payerEmail());
        return new PaymentController.InitiateResponse(
                payment.paymentId(), payment.reference(), payment.status(),
                payment.browserUrl(), payment.pollUrl(), payment.instructions());
    }

    @GetMapping("/payments/{paymentId}/status")
    public CustomerPortalService.PaymentStatusView paymentStatus(@AuthenticationPrincipal AppUserPrincipal principal,
                                                                 @PathVariable UUID paymentId) {
        return portalService.checkPaymentStatus(principal.id(), paymentId);
    }
}
