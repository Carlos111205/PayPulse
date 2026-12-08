package com.paypulse.backend.payment.web;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.security.DevicePrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.UUID;

/**
 * The customer-facing "pay now" path, driven from the DPC app. It must always
 * remain reachable — even on a locked device the customer can initiate a
 * payment to restore service.
 */
@RestController
@RequestMapping("/api/v1/device/payments")
public class DevicePaymentController {

    private static final EnumSet<ContractStatus> LIVE = EnumSet.of(
            ContractStatus.ACTIVE, ContractStatus.WARNING, ContractStatus.LOCKED,
            ContractStatus.PENDING_PROVISIONING);

    private final PaymentService paymentService;
    private final ContractRepository contractRepository;

    public DevicePaymentController(PaymentService paymentService, ContractRepository contractRepository) {
        this.paymentService = paymentService;
        this.contractRepository = contractRepository;
    }

    public record InitiateRequest(BigDecimal amount, String payerMsisdn, String payerEmail) {
    }

    @PostMapping("/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentController.InitiateResponse initiate(@AuthenticationPrincipal DevicePrincipal principal,
                                                       @RequestBody InitiateRequest request) {
        Contract contract = contractRepository
                .findFirstByDeviceIdAndStatusIn(principal.deviceId(), LIVE)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "No active contract for this device"));

        BigDecimal amount = request.amount() == null || request.amount().signum() <= 0
                ? contract.getPrincipalBalance()
                : request.amount();

        PaymentService.InitiatedPayment payment = paymentService.initiate(contract.getId(),
                Money.of(amount, contract.getCurrency()), request.payerEmail(), request.payerMsisdn());
        return new PaymentController.InitiateResponse(payment.paymentId(), payment.reference(), payment.status(),
                payment.browserUrl(), payment.pollUrl(), payment.instructions());
    }
}
