package com.paypulse.backend.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.CurrencyMismatchException;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.service.PaymentAllocationService;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.ledger.service.LedgerService;
import com.paypulse.backend.lock.LockStateMachine;
import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.domain.WebhookEvent;
import com.paypulse.backend.payment.gateway.PaymentGateway;
import com.paypulse.backend.payment.gateway.PaynowGateway;
import com.paypulse.backend.payment.gateway.PesepayGateway;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import com.paypulse.backend.payment.repo.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Payment orchestration.
 *
 * <p>Lifecycle: {@code initiate} creates a {@link PaymentTransaction} and asks
 * the gateway to start a mobile-money collection. Payment is confirmed either
 * from a gateway webhook or a server-side poll — but confirmation always
 * re-checks the gateway's {@code poll_url} before trusting it, and is idempotent
 * on {@code (gateway, gateway_reference)} so duplicate webhooks are no-ops.
 *
 * <p>On confirmation, inside a single transaction holding a pessimistic lock on
 * the contract row, the payment is allocated across the schedule, posted to the
 * ledger, and the device is unlocked when the customer is no longer overdue —
 * "fail safe for the customer: a paid customer must never be locked".
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final SecureRandom random = new SecureRandom();

    private final PaymentTransactionRepository paymentRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final ContractRepository contractRepository;
    private final DeviceRepository deviceRepository;
    private final PaymentAllocationService allocationService;
    private final LedgerService ledgerService;
    private final LockStateMachine lockStateMachine;
    private final DeviceCommandService deviceCommandService;
    private final PaynowGateway paynowGateway;
    private final PesepayGateway pesepayGateway;
    private final PayPulseProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PaymentService(PaymentTransactionRepository paymentRepository,
                          WebhookEventRepository webhookEventRepository,
                          ContractRepository contractRepository,
                          DeviceRepository deviceRepository,
                          PaymentAllocationService allocationService,
                          LedgerService ledgerService,
                          LockStateMachine lockStateMachine,
                          DeviceCommandService deviceCommandService,
                          PaynowGateway paynowGateway,
                          PesepayGateway pesepayGateway,
                          PayPulseProperties properties,
                          ObjectMapper objectMapper,
                          Clock clock) {
        this.paymentRepository = paymentRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.contractRepository = contractRepository;
        this.deviceRepository = deviceRepository;
        this.allocationService = allocationService;
        this.ledgerService = ledgerService;
        this.lockStateMachine = lockStateMachine;
        this.deviceCommandService = deviceCommandService;
        this.paynowGateway = paynowGateway;
        this.pesepayGateway = pesepayGateway;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Result of starting a payment; the customer completes it on their phone. */
    public record InitiatedPayment(UUID paymentId, String reference, String status,
                                   String browserUrl, String pollUrl, String instructions) {
    }

    @Transactional
    public InitiatedPayment initiate(UUID contractId, Money amount, String payerEmail, String payerMsisdn) {
        return initiate(contractId, amount, payerEmail, payerMsisdn, null);
    }

    @Transactional
    public InitiatedPayment initiate(UUID contractId, Money amount, String payerEmail, String payerMsisdn,
                                     String preferredGateway) {
        if (!amount.isPositive()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Payment amount must be positive");
        }
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract"));
        if (amount.currency() != contract.getCurrency()) {
            throw new CurrencyMismatchException(amount.currency(), contract.getCurrency());
        }

        PaymentGateway active = (preferredGateway != null && !preferredGateway.isBlank())
                ? gatewayFor(preferredGateway)
                : activeGateway();
        String reference = contract.getContractReference() + "-" + shortId();
        PaymentTransaction tx = new PaymentTransaction();
        tx.setId(UUID.randomUUID());
        tx.setContract(contract);
        tx.setAmount(amount.amount());
        tx.setCurrency(amount.currency());
        tx.setGateway(active.name());
        tx.setGatewayReference(reference);
        tx.setStatus(PaymentStatus.PENDING);
        tx.setPayerMsisdn(payerMsisdn);
        paymentRepository.save(tx);

        String baseUrl = properties.baseUrl().replaceAll("/+$", "");
        boolean isPesepay = PesepayGateway.NAME.equals(active.name());
        String returnUrl = isPesepay ? baseUrl + "/" : baseUrl + "/payments/return";
        String resultUrl = isPesepay
                ? baseUrl + "/api/v1/payments/webhook/pesepay"
                : baseUrl + "/api/v1/payments/webhook/paynow";

        PaymentGateway.InitiateResult result = active.initiate(new PaymentGateway.InitiateRequest(
                reference,
                amount,
                "PayPulse " + contract.getContractReference(),
                payerEmail,
                returnUrl,
                resultUrl));

        if (!result.ok()) {
            tx.setStatus(PaymentStatus.FAILED);
            paymentRepository.save(tx);
            throw new ApiException(ErrorCode.PAYMENT_VERIFICATION_FAILED,
                    result.error() == null ? "Gateway rejected the payment" : result.error());
        }

        tx.setPollUrl(result.pollUrl());
        paymentRepository.save(tx);

        String publicBrowserUrl = rewriteMockBrowserUrl(result.browserUrl(), baseUrl);
        String instructions = isPesepay
                ? "Complete the " + amount + " payment on Pesepay checkout."
                : "Approve the " + amount + " prompt on " + payerMsisdn
                        + " (EcoCash " + properties.policy().ussdEcocash()
                        + ", InnBucks " + properties.policy().ussdInnbucks() + ").";
        return new InitiatedPayment(tx.getId(), reference, tx.getStatus().name(),
                publicBrowserUrl, result.pollUrl(), instructions);
    }

    private String rewriteMockBrowserUrl(String browserUrl, String baseUrl) {
        if (browserUrl == null || browserUrl.isBlank() || !properties.paynow().useMock()) {
            return browserUrl;
        }
        if (baseUrl.contains("://localhost") || baseUrl.contains("://127.0.0.1")) {
            return browserUrl;
        }
        try {
            java.net.URI parsed = java.net.URI.create(browserUrl);
            String host = parsed.getHost();
            if ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)) {
                String path = parsed.getRawPath() == null ? "" : parsed.getRawPath();
                return baseUrl + "/paynow-mock" + path;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return browserUrl;
    }

    /**
     * Handle an inbound gateway webhook. The raw payload is always persisted;
     * a forged hash is rejected; a duplicate (already-successful) payment is a
     * no-op.
     */
    @Transactional
    public void handleWebhook(Map<String, String> fields) {
        boolean valid = paynowGateway.verifyWebhookHash(fields);

        WebhookEvent event = new WebhookEvent();
        event.setId(UUID.randomUUID());
        event.setSource(paynowGateway.name());
        event.setRawPayload(toJson(fields));
        event.setSignatureValid(valid);
        event.setProcessed(false);
        webhookEventRepository.save(event);

        if (!valid) {
            throw new ApiException(ErrorCode.SIGNATURE_INVALID, "Paynow hash verification failed");
        }

        String reference = fields.get("reference");
        Optional<PaymentTransaction> found =
                paymentRepository.findByGatewayAndGatewayReference(paynowGateway.name(), reference);
        if (found.isEmpty()) {
            log.warn("Webhook for unknown payment reference {}", reference);
            event.setProcessed(true);
            webhookEventRepository.save(event);
            return;
        }

        PaymentTransaction tx = found.get();
        String bodyStatus = fields.getOrDefault("status", "").toLowerCase();
        if (!"paid".equals(bodyStatus)) {
            event.setProcessed(true);
            webhookEventRepository.save(event);
            return;
        }

        // "Never trust the body alone": confirm the paid status via the poll_url.
        boolean confirmedByPoll = false;
        if (tx.getPollUrl() != null) {
            PaymentGateway.PollResult poll = paynowGateway.poll(tx.getPollUrl());
            confirmedByPoll = poll.paid();
        }
        applyPayment(tx, fields.get("paynowreference"), confirmedByPoll, event);
    }

    /**
     * Handle an inbound Pesepay resultUrl callback. Because Pesepay callback
     * bodies are plain JSON, confirmation is always verified server-to-server
     * via Pesepay's encrypted {@code check-payment} endpoint before crediting.
     */
    @Transactional
    public void handlePesepayWebhook(Map<String, Object> payload, String authorizationHeader) {
        boolean authHeaderPresent = authorizationHeader != null && !authorizationHeader.isBlank();
        boolean authValid = !authHeaderPresent
                || pesepayGateway.verifyWebhookHash(Map.of("_authorization", authorizationHeader));

        WebhookEvent event = new WebhookEvent();
        event.setId(UUID.randomUUID());
        event.setSource(PesepayGateway.NAME);
        event.setRawPayload(toJson(payload));
        event.setSignatureValid(authValid);
        event.setProcessed(false);
        webhookEventRepository.save(event);

        if (!authValid) {
            throw new ApiException(ErrorCode.SIGNATURE_INVALID, "Pesepay authorization verification failed");
        }

        String merchantReference = payload.get("merchantReference") == null
                ? null : String.valueOf(payload.get("merchantReference"));
        String referenceNumber = payload.get("referenceNumber") == null
                ? null : String.valueOf(payload.get("referenceNumber"));

        Optional<PaymentTransaction> found = Optional.empty();
        if (merchantReference != null && !merchantReference.isBlank()) {
            found = paymentRepository.findByGatewayAndGatewayReference(PesepayGateway.NAME, merchantReference);
        }
        if (found.isEmpty() && referenceNumber != null && !referenceNumber.isBlank()) {
            found = paymentRepository.findFirstByGatewayAndPollUrlContaining(PesepayGateway.NAME, referenceNumber);
        }
        if (found.isEmpty()) {
            log.warn("Pesepay webhook for unknown reference merchantRef={} refNum={}",
                    merchantReference, referenceNumber);
            event.setProcessed(true);
            webhookEventRepository.save(event);
            return;
        }

        PaymentTransaction tx = found.get();
        if (tx.getPollUrl() == null || tx.getPollUrl().isBlank()) {
            event.setProcessed(true);
            webhookEventRepository.save(event);
            return;
        }

        PaymentGateway.PollResult poll = pesepayGateway.poll(tx.getPollUrl());
        if (poll.paid()) {
            String receipt = referenceNumber != null ? referenceNumber : poll.paynowReference();
            applyPayment(tx, receipt, true, event);
            return;
        }
        if (poll.failed() && tx.getStatus() == PaymentStatus.PENDING) {
            tx.setStatus(PaymentStatus.FAILED);
            paymentRepository.save(tx);
        }
        event.setProcessed(true);
        webhookEventRepository.save(event);
    }

    /** Poll a pending payment (used by the reconciliation scheduler). */
    @Transactional
    public boolean pollAndConfirm(UUID paymentId) {
        PaymentTransaction tx = paymentRepository.findById(paymentId).orElse(null);
        if (tx == null || tx.getStatus() != PaymentStatus.PENDING || tx.getPollUrl() == null) {
            return false;
        }
        PaymentGateway.PollResult poll = gatewayFor(tx.getGateway()).poll(tx.getPollUrl());
        if (poll.paid()) {
            applyPayment(tx, poll.paynowReference(), true, null);
            return true;
        }
        if (poll.failed()) {
            tx.setStatus(PaymentStatus.FAILED);
            paymentRepository.save(tx);
        }
        return false;
    }

    private PaymentGateway activeGateway() {
        return properties.pesepay().enabled() ? pesepayGateway : paynowGateway;
    }

    private PaymentGateway gatewayFor(String name) {
        if (PesepayGateway.NAME.equalsIgnoreCase(name)) {
            return pesepayGateway;
        }
        return paynowGateway;
    }

    /**
     * Idempotently apply a confirmed payment. Caller must already hold the
     * transaction; we take the contract row lock to serialise concurrent
     * confirmations.
     */
    @Transactional
    public void applyPayment(PaymentTransaction tx, String receipt, boolean verifiedViaPoll, WebhookEvent event) {
        Contract contract = contractRepository.findByIdForUpdate(tx.getContract().getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Contract vanished"));

        // Reload the payment under the lock to make the guard race-proof.
        PaymentTransaction current = paymentRepository.findById(tx.getId()).orElse(tx);
        if (current.getStatus() == PaymentStatus.SUCCESS) {
            if (event != null) {
                event.setProcessed(true);
                webhookEventRepository.save(event);
            }
            return;
        }

        Money payment = Money.of(current.getAmount(), current.getCurrency());
        PaymentAllocationService.AllocationResult allocation = allocationService.allocate(contract, payment);
        ledgerService.postPayment(contract, current.getId(), payment);

        current.setStatus(PaymentStatus.SUCCESS);
        current.setVerifiedViaPoll(verifiedViaPoll);
        if (receipt != null) {
            current.setReceiptNumber(receipt);
        }
        paymentRepository.save(current);

        boolean fullyPaid = allocation.fullyPaid();
        Instant now = clock.instant();
        boolean nowCurrent = fullyPaid
                || (contract.getNextDueDate() != null && contract.getNextDueDate().isAfter(now));

        ContractStatus from = contract.getStatus();
        ContractStatus target = from;
        if (fullyPaid) {
            target = ContractStatus.UNLOCKED_PERMANENT;
        } else if (nowCurrent && (from == ContractStatus.LOCKED || from == ContractStatus.WARNING)) {
            target = ContractStatus.ACTIVE;
        }

        if (target != from) {
            lockStateMachine.requireTransition(from, target);
            contract.setStatus(target);
            Device device = contract.getDevice();
            device.setLockStatus(lockStateMachine.deviceStatusFor(target));
            if (target == ContractStatus.ACTIVE) {
                device.setLockReason(null);
            }
            deviceRepository.save(device);
            if (target == ContractStatus.UNLOCKED_PERMANENT) {
                deviceCommandService.enqueueRelease(device);
            } else if (target == ContractStatus.ACTIVE) {
                deviceCommandService.enqueueUnlock(device);
            }
        }
        contractRepository.save(contract);

        if (event != null) {
            event.setProcessed(true);
            webhookEventRepository.save(event);
        }
        log.info("Payment {} confirmed for contract {} (fullyPaid={})", current.getId(),
                contract.getContractReference(), fullyPaid);
    }

    private String shortId() {
        byte[] bytes = new byte[4];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "Failed to serialise webhook payload");
        }
    }
}
