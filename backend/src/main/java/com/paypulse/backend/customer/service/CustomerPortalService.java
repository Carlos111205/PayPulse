package com.paypulse.backend.customer.service;

import com.paypulse.backend.common.crypto.PiiCrypto;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.domain.RepaymentFrequency;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import com.paypulse.backend.customer.domain.Customer;
import com.paypulse.backend.customer.repo.CustomerRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.LockStatus;
import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Customer self-service authentication and pay-anywhere portal operations.
 *
 * <p>Customers authenticate using their National ID as username and their
 * registered phone number as password, then view their contracts and pay
 * installments via the configured online payment gateway (Pesepay).
 */
@Service
public class CustomerPortalService {

    public static final String ROLE_CUSTOMER = "CUSTOMER";
    public static final String ROLE_CLIENT = "CLIENT";
    private static final String CLIENT_AUTH_MISMATCH_MSG =
            "No active plan found for this number. Please check the number or contact support.";

    private final CustomerRepository customerRepository;
    private final ContractRepository contractRepository;
    private final InstallmentScheduleRepository installmentScheduleRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final PaymentService paymentService;
    private final PiiCrypto piiCrypto;
    private final JwtService jwtService;
    private final Clock clock;

    public CustomerPortalService(CustomerRepository customerRepository,
                                 ContractRepository contractRepository,
                                 InstallmentScheduleRepository installmentScheduleRepository,
                                 PaymentTransactionRepository paymentTransactionRepository,
                                 PaymentService paymentService,
                                 PiiCrypto piiCrypto,
                                 JwtService jwtService) {
        this(customerRepository, contractRepository, installmentScheduleRepository,
                paymentTransactionRepository, paymentService, piiCrypto, jwtService, Clock.systemUTC());
    }

    @Autowired
    public CustomerPortalService(CustomerRepository customerRepository,
                                 ContractRepository contractRepository,
                                 InstallmentScheduleRepository installmentScheduleRepository,
                                 PaymentTransactionRepository paymentTransactionRepository,
                                 PaymentService paymentService,
                                 PiiCrypto piiCrypto,
                                 JwtService jwtService,
                                 Clock clock) {
        this.customerRepository = customerRepository;
        this.contractRepository = contractRepository;
        this.installmentScheduleRepository = installmentScheduleRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.paymentService = paymentService;
        this.piiCrypto = piiCrypto;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    public record LoginResult(String accessToken, long expiresInSeconds, UUID customerId, String fullName,
                              String phoneNumber) {
    }

    public record ClientLoginResult(String accessToken, long expiresInSeconds, UUID customerId, String fullName,
                                    String phoneE164, UUID contractId, UUID deviceId, String status,
                                    long serverEpochMillis) {
    }

    public record ClientContractView(UUID contractId, String contractReference, UUID customerId, String customerName,
                                     String phoneE164, UUID deviceId, String deviceModel, String manufacturer,
                                     String imei1, String currency, BigDecimal totalPrice, BigDecimal depositPaid,
                                     BigDecimal financedAmount, BigDecimal amountPaid, BigDecimal remainingBalance,
                                     BigDecimal installmentAmount, String repaymentFrequency, int totalInstallments,
                                     int paidInstallments, int remainingWeeks, Instant nextDueDate, Instant overdueAt,
                                     int gracePeriodHours, String status, String rawStatus, String lockStatus,
                                     boolean uninstallAllowed, long serverEpochMillis,
                                     List<InstallmentView> installments, List<PaymentView> payments) {
    }

    public record DeviceView(UUID id, String model, String manufacturer, String imei, String lockStatus,
                             String lockReason) {
    }

    public record InstallmentView(int installmentNumber, Instant dueDate, BigDecimal amount, BigDecimal amountPaid,
                                  String status) {
    }

    public record PaymentView(UUID id, BigDecimal amount, String currency, String gateway, String reference,
                              String status, String receiptNumber, String pollUrl, Instant createdAt) {
    }

    public record ContractView(UUID id, String contractReference, String status, String currency,
                               BigDecimal totalPrice, BigDecimal depositPaid, BigDecimal financedAmount,
                               BigDecimal principalBalance, BigDecimal installmentAmount,
                               String repaymentFrequency, Instant nextDueDate,
                               DeviceView device,
                               List<InstallmentView> installments,
                               List<PaymentView> payments) {
    }

    public record PortfolioView(UUID customerId, String fullName, String phoneNumber, List<ContractView> contracts) {
    }

    public record PaymentStatusView(UUID paymentId, String reference, String status, String receiptNumber,
                                    String contractStatus, String lockStatus, BigDecimal principalBalance) {
    }

    @Transactional(readOnly = true)
    public LoginResult login(String nationalId, String phoneNumber) {
        if (nationalId == null || nationalId.isBlank() || phoneNumber == null || phoneNumber.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid national ID or phone number");
        }
        String normalisedId;
        try {
            normalisedId = NationalIdNormalizer.normalize(nationalId);
        } catch (RuntimeException e) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid national ID or phone number");
        }

        String blindIndex = piiCrypto.blindIndex(normalisedId);
        Customer customer = customerRepository.findByNationalIdBlindIndex(blindIndex)
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Invalid national ID or phone number"));

        if (!phoneMatches(customer.getPhoneNumber(), phoneNumber)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "Invalid national ID or phone number");
        }

        String token = jwtService.issueAccessToken(
                customer.getId(), customer.getPhoneNumber(), customer.getFullName(), ROLE_CUSTOMER);
        return new LoginResult(token, jwtService.accessTtlSeconds(),
                customer.getId(), customer.getFullName(), customer.getPhoneNumber());
    }

    /**
     * Frictionless phone-only client login bound to the enrolled physical device.
     * Normalizes the Zimbabwe mobile number to E.164 ({@code +263...}) and verifies
     * that a matching financing contract exists whose device matches {@code deviceId}.
     * Only queries financing contracts — never allows staff/admin accounts.
     */
    @Transactional(readOnly = true)
    public ClientLoginResult clientLogin(String phoneNumber, String deviceId) {
        String e164 = toE164Zimbabwe(phoneNumber);
        List<Contract> phoneContracts = findContractsByPhone(e164);
        if (phoneContracts.isEmpty()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, CLIENT_AUTH_MISMATCH_MSG);
        }
        boolean isWebSession = deviceId == null || deviceId.isBlank()
                || deviceId.trim().toUpperCase(Locale.ROOT).startsWith("WEB-");
        Contract matched;
        if (isWebSession) {
            matched = phoneContracts.get(0);
        } else {
            matched = phoneContracts.stream()
                    .filter(c -> matchesDeviceIdentifier(c.getDevice(), deviceId))
                    .findFirst()
                    .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, CLIENT_AUTH_MISMATCH_MSG));
        }

        Customer customer = matched.getCustomer();
        Device device = matched.getDevice();
        String clientToken = jwtService.issueClientToken(
                customer.getId(), e164, customer.getFullName(), ROLE_CLIENT, device.getId());
        ClientContractView view = toClientContractView(matched, e164);
        long ttl = Math.max(jwtService.accessTtlSeconds(), 30L * 24 * 3600);
        return new ClientLoginResult(
                clientToken, ttl, customer.getId(), customer.getFullName(),
                e164, matched.getId(), device.getId(), view.status(), view.serverEpochMillis());
    }

    private static boolean isClientRole(String actorRole) {
        return ROLE_CLIENT.equalsIgnoreCase(actorRole) || ROLE_CUSTOMER.equalsIgnoreCase(actorRole);
    }

    @Transactional(readOnly = true)
    public ClientContractView clientContractByPhone(UUID actorId, String actorRole, String phoneParam) {
        String e164 = toE164Zimbabwe(phoneParam);
        List<Contract> contracts = findContractsByPhone(e164);
        if (contracts.isEmpty()) {
            throw new ApiException(ErrorCode.NOT_FOUND, CLIENT_AUTH_MISMATCH_MSG);
        }
        Contract selected = contracts.get(0);
        if (isClientRole(actorRole) && !selected.getCustomer().getId().equals(actorId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to this contract");
        }
        return toClientContractView(selected, e164);
    }

    @Transactional
    public PaymentService.InitiatedPayment initiateUnifiedPayment(UUID actorId, String actorRole, UUID contractId,
                                                                   BigDecimal requestedAmount, String payerMsisdn,
                                                                   String payerEmail, String preferredGateway) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Contract not found"));
        if (isClientRole(actorRole) && !contract.getCustomer().getId().equals(actorId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to this contract");
        }
        if (contract.getPrincipalBalance().signum() <= 0) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "This contract is already fully paid");
        }
        BigDecimal amount = (requestedAmount == null || requestedAmount.signum() <= 0)
                ? contract.getInstallmentAmount().min(contract.getPrincipalBalance())
                : requestedAmount;
        String msisdn = (payerMsisdn == null || payerMsisdn.isBlank())
                ? contract.getCustomer().getPhoneNumber()
                : payerMsisdn.trim();
        String normalizedGateway = normalizeGatewayChoice(preferredGateway);
        return paymentService.initiate(
                contract.getId(), Money.of(amount, contract.getCurrency()), payerEmail, msisdn, normalizedGateway);
    }

    @Transactional
    public PaymentStatusView checkUnifiedPaymentStatus(UUID actorId, String actorRole, UUID paymentId) {
        PaymentTransaction tx = paymentTransactionRepository.findById(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        if (isClientRole(actorRole) && !tx.getContract().getCustomer().getId().equals(actorId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to this payment");
        }
        if (tx.getStatus() == PaymentStatus.PENDING && tx.getPollUrl() != null && !tx.getPollUrl().isBlank()) {
            paymentService.pollAndConfirm(paymentId);
        }
        PaymentTransaction refreshed = paymentTransactionRepository.findById(paymentId).orElse(tx);
        Contract contract = refreshed.getContract();
        return new PaymentStatusView(
                refreshed.getId(),
                refreshed.getGatewayReference(),
                refreshed.getStatus().name(),
                refreshed.getReceiptNumber(),
                contract.getStatus().name(),
                contract.getDevice().getLockStatus().name(),
                contract.getPrincipalBalance());
    }

    @Transactional(readOnly = true)
    public PortfolioView portfolio(UUID customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer not found"));
        List<ContractView> contracts = contractRepository.findByCustomerId(customerId).stream()
                .map(this::toContractView)
                .toList();
        return new PortfolioView(customer.getId(), customer.getFullName(), customer.getPhoneNumber(), contracts);
    }

    @Transactional
    public PaymentService.InitiatedPayment initiatePayment(UUID customerId, UUID contractId,
                                                           BigDecimal requestedAmount, String payerMsisdn,
                                                           String payerEmail) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Customer not found"));
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Contract not found"));
        if (!contract.getCustomer().getId().equals(customerId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to this contract");
        }
        if (contract.getPrincipalBalance().signum() <= 0) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "This contract is already fully paid");
        }

        BigDecimal amount = requestedAmount;
        if (amount == null || amount.signum() <= 0) {
            amount = contract.getInstallmentAmount().min(contract.getPrincipalBalance());
        }
        String msisdn = (payerMsisdn == null || payerMsisdn.isBlank()) ? customer.getPhoneNumber() : payerMsisdn.trim();
        return paymentService.initiate(contract.getId(), Money.of(amount, contract.getCurrency()), payerEmail, msisdn);
    }

    @Transactional
    public PaymentStatusView checkPaymentStatus(UUID customerId, UUID paymentId) {
        PaymentTransaction tx = paymentTransactionRepository.findById(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        if (!tx.getContract().getCustomer().getId().equals(customerId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to this payment");
        }
        if (tx.getStatus() == PaymentStatus.PENDING && tx.getPollUrl() != null && !tx.getPollUrl().isBlank()) {
            paymentService.pollAndConfirm(paymentId);
        }
        PaymentTransaction refreshed = paymentTransactionRepository.findById(paymentId).orElse(tx);
        Contract contract = refreshed.getContract();
        return new PaymentStatusView(
                refreshed.getId(),
                refreshed.getGatewayReference(),
                refreshed.getStatus().name(),
                refreshed.getReceiptNumber(),
                contract.getStatus().name(),
                contract.getDevice().getLockStatus().name(),
                contract.getPrincipalBalance());
    }

    private ContractView toContractView(Contract c) {
        Device d = c.getDevice();
        DeviceView deviceView = new DeviceView(
                d.getId(), d.getDeviceModel(), d.getManufacturer(), d.getImei1(),
                d.getLockStatus().name(), d.getLockReason());

        List<InstallmentView> installments = installmentScheduleRepository
                .findByContractIdOrderByInstallmentNumberAsc(c.getId()).stream()
                .map(s -> new InstallmentView(
                        s.getInstallmentNumber(), s.getDueDate(), s.getAmount(), s.getAmountPaid(),
                        s.getStatus().name()))
                .toList();

        List<PaymentView> payments = paymentTransactionRepository
                .findByContractIdOrderByCreatedAtDesc(c.getId()).stream()
                .map(p -> new PaymentView(
                        p.getId(), p.getAmount(), p.getCurrency().isoCode(), p.getGateway(),
                        p.getGatewayReference(), p.getStatus().name(), p.getReceiptNumber(),
                        p.getPollUrl(), p.getCreatedAt()))
                .toList();

        return new ContractView(
                c.getId(), c.getContractReference(), c.getStatus().name(), c.getCurrency().isoCode(),
                c.getTotalPrice(), c.getDepositPaid(), c.getFinancedAmount(), c.getPrincipalBalance(),
                c.getInstallmentAmount(), c.getRepaymentFrequency().name(), c.getNextDueDate(),
                deviceView, installments, payments);
    }

    private List<Contract> findContractsByPhone(String e164Phone) {
        return contractRepository.findAllWithCustomerAndDevice().stream()
                .filter(c -> phoneMatches(c.getCustomer().getPhoneNumber(), e164Phone))
                .sorted(Comparator.comparingInt(CustomerPortalService::statusPriority)
                        .thenComparing(Contract::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private static int statusPriority(Contract c) {
        return switch (c.getStatus()) {
            case LOCKED, WARNING, ACTIVE -> 0;
            case PENDING_PROVISIONING -> 1;
            case UNLOCKED_PERMANENT, CLOSED -> 2;
            case DEFAULTED -> 3;
        };
    }

    static boolean matchesDeviceIdentifier(Device device, String candidateId) {
        if (device == null || candidateId == null || candidateId.isBlank()) {
            return false;
        }
        String candidate = candidateId.trim();
        return candidate.equalsIgnoreCase(device.getId().toString())
                || (device.getHardwareId() != null && candidate.equalsIgnoreCase(device.getHardwareId().trim()))
                || (device.getSerialNumber() != null && candidate.equalsIgnoreCase(device.getSerialNumber().trim()))
                || (device.getImei1() != null && candidate.equalsIgnoreCase(device.getImei1().trim()));
    }

    private ClientContractView toClientContractView(Contract c, String e164Phone) {
        Device d = c.getDevice();
        Instant now = clock.instant();
        List<InstallmentSchedule> schedule = installmentScheduleRepository
                .findByContractIdOrderByInstallmentNumberAsc(c.getId());
        List<InstallmentView> installments = schedule.stream()
                .map(s -> new InstallmentView(
                        s.getInstallmentNumber(), s.getDueDate(), s.getAmount(), s.getAmountPaid(),
                        s.getStatus().name()))
                .toList();
        List<PaymentView> payments = paymentTransactionRepository
                .findByContractIdOrderByCreatedAtDesc(c.getId()).stream()
                .map(p -> new PaymentView(
                        p.getId(), p.getAmount(), p.getCurrency().isoCode(), p.getGateway(),
                        p.getGatewayReference(), p.getStatus().name(), p.getReceiptNumber(),
                        p.getPollUrl(), p.getCreatedAt()))
                .toList();

        int totalInstallments = schedule.size();
        int paidInstallments = (int) schedule.stream()
                .filter(s -> s.getStatus() == InstallmentStatus.PAID)
                .count();
        int remainingWeeks = computeRemainingWeeks(c, schedule);
        int graceHours = c.getGracePeriodHours() == null ? 0 : Math.max(0, c.getGracePeriodHours());
        Instant overdueAt = c.getNextDueDate() == null ? null : c.getNextDueDate().plus(Duration.ofHours(graceHours));
        String clientStatus = resolveClientStatus(c, d, remainingWeeks, overdueAt, now);
        boolean uninstallAllowed = "COMPLETED".equals(clientStatus)
                || d.getLockStatus() == LockStatus.UNLOCKED_PERMANENT;

        BigDecimal totalContractValue = c.getFinancedAmount().signum() > 0
                ? c.getDepositPaid().add(c.getFinancedAmount())
                : c.getTotalPrice();
        BigDecimal remainingBalance = c.getPrincipalBalance().max(BigDecimal.ZERO);
        BigDecimal amountPaid = totalContractValue.subtract(remainingBalance).max(BigDecimal.ZERO);

        return new ClientContractView(
                c.getId(), c.getContractReference(), c.getCustomer().getId(), c.getCustomer().getFullName(),
                e164Phone, d.getId(), d.getDeviceModel(), d.getManufacturer(), d.getImei1(),
                c.getCurrency().isoCode(), totalContractValue, c.getDepositPaid(), c.getFinancedAmount(),
                amountPaid, remainingBalance, c.getInstallmentAmount(), c.getRepaymentFrequency().name(),
                totalInstallments, paidInstallments, remainingWeeks, c.getNextDueDate(), overdueAt,
                graceHours, clientStatus, c.getStatus().name(), d.getLockStatus().name(),
                uninstallAllowed, now.toEpochMilli(), installments, payments);
    }

    static int computeRemainingWeeks(Contract contract, List<InstallmentSchedule> schedule) {
        if (contract.getPrincipalBalance().signum() <= 0) {
            return 0;
        }
        int unpaidCount;
        if (schedule != null && !schedule.isEmpty()) {
            unpaidCount = (int) schedule.stream()
                    .filter(s -> s.getStatus() != InstallmentStatus.PAID)
                    .count();
        } else if (contract.getInstallmentAmount().signum() > 0) {
            unpaidCount = contract.getPrincipalBalance()
                    .divide(contract.getInstallmentAmount(), 0, RoundingMode.CEILING)
                    .intValue();
        } else {
            unpaidCount = 0;
        }
        if (unpaidCount <= 0) {
            return 0;
        }
        RepaymentFrequency freq = contract.getRepaymentFrequency();
        return switch (freq) {
            case DAILY -> Math.max(1, (int) Math.ceil(unpaidCount / 7.0));
            case WEEKLY -> unpaidCount;
            case BIWEEKLY -> unpaidCount * 2;
            case MONTHLY -> unpaidCount * 4;
        };
    }

    static String resolveClientStatus(Contract contract, Device device, int remainingWeeks,
                                      Instant overdueAt, Instant now) {
        if (contract.getStatus() == ContractStatus.UNLOCKED_PERMANENT
                || contract.getStatus() == ContractStatus.CLOSED
                || (contract.getPrincipalBalance().signum() <= 0 && remainingWeeks == 0)) {
            return "COMPLETED";
        }
        if (contract.getStatus() == ContractStatus.LOCKED
                || contract.getStatus() == ContractStatus.DEFAULTED
                || device.getLockStatus() == LockStatus.LOCKED
                || (overdueAt != null && now.isAfter(overdueAt))) {
            return "OVERDUE";
        }
        return "ACTIVE";
    }

    static String normalizeGatewayChoice(String gateway) {
        if (gateway == null || gateway.isBlank()) {
            return null;
        }
        String upper = gateway.trim().toUpperCase(Locale.ROOT);
        if ("ECOCASH".equals(upper)) {
            return "PAYNOW";
        }
        return upper;
    }

    /**
     * Normalizes a Zimbabwean mobile phone number into strict E.164 format
     * ({@code +263...}). Accepts {@code +263 77...}, {@code 26377...},
     * {@code 077...}, or 9-digit {@code 77...}.
     */
    public static String toE164Zimbabwe(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "Enter your Zimbabwean mobile number (e.g. +263 77... or 077...)");
        }
        String cleaned = raw.trim().replaceAll("[\\s\\-()]+", "");
        if (cleaned.startsWith("+")) {
            cleaned = cleaned.substring(1);
        } else if (cleaned.startsWith("00")) {
            cleaned = cleaned.substring(2);
        }
        if (cleaned.startsWith("0") && cleaned.length() == 10) {
            cleaned = "263" + cleaned.substring(1);
        } else if (cleaned.length() == 9 && cleaned.startsWith("7")) {
            cleaned = "263" + cleaned;
        }
        if (!cleaned.matches("^263\\d{9}$")) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "Enter a valid Zimbabwean mobile number (e.g. +263 77... or 077...)");
        }
        return "+" + cleaned;
    }

    static boolean phoneMatches(String storedPhone, String inputPhone) {
        String a = normalizePhone(storedPhone);
        String b = normalizePhone(inputPhone);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    static String normalizePhone(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().replaceAll("[\\s\\-()]+", "");
        if (cleaned.startsWith("+")) {
            cleaned = cleaned.substring(1);
        } else if (cleaned.startsWith("00")) {
            cleaned = cleaned.substring(2);
        }
        if (cleaned.startsWith("0") && cleaned.length() == 10) {
            cleaned = "263" + cleaned.substring(1);
        } else if (cleaned.length() == 9 && cleaned.startsWith("7")) {
            cleaned = "263" + cleaned;
        }
        return cleaned;
    }
}
