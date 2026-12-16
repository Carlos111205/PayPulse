package com.paypulse.backend.lifecycle;

import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.crypto.PemUtil;
import com.paypulse.backend.common.crypto.ServerSigningService;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import com.paypulse.backend.contract.service.ContractProvisioningService;
import com.paypulse.backend.customer.service.CustomerKycService;
import com.paypulse.backend.customer.service.CustomerPortalService;
import com.paypulse.backend.security.JwtService;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceCommand;
import com.paypulse.backend.device.domain.LockStatus;
import com.paypulse.backend.device.repo.DeviceCommandRepository;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.service.DeviceCommandService;
import com.paypulse.backend.device.service.DeviceHeartbeatService;
import com.paypulse.backend.identity.domain.Role;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import com.paypulse.backend.ledger.domain.LedgerEntry;
import com.paypulse.backend.ledger.repo.LedgerEntryRepository;
import com.paypulse.backend.ledger.service.LedgerReconciliationService;
import com.paypulse.backend.ledger.service.LedgerService;
import com.paypulse.backend.onboarding.service.EnrollmentService;
import com.paypulse.backend.payment.domain.PaymentStatus;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.gateway.PaynowGateway;
import com.paypulse.backend.payment.gateway.PaynowHash;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The §13 end-to-end scenario, driven entirely through the real service layer on
 * a real PostgreSQL database:
 *
 * <pre>
 *   provision (PENDING_PROVISIONING)
 *     → enroll device (ACTIVE)
 *       → account falls overdue (LOCKED)
 *         → customer pays via a signed Paynow webhook
 *           → device unlocks (ACTIVE)
 * </pre>
 *
 * The "money is sacred" invariants are asserted at the ledger boundary and the
 * "fail safe for the customer" guarantee is asserted at the lock boundary.
 */
@AutoConfigureMockMvc
class FullLifecycleIT extends AbstractIntegrationTest {

    private static final UUID STARTER_PLAN_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final String AGENT_EMAIL = "it-agent@paypulse.test";

    @Autowired ContractProvisioningService provisioningService;
    @Autowired EnrollmentService enrollmentService;
    @Autowired PaymentService paymentService;
    @Autowired DeviceHeartbeatService heartbeatService;
    @Autowired ServerSigningService signingService;
    @Autowired LedgerService ledgerService;
    @Autowired LedgerReconciliationService ledgerReconciliationService;
    @Autowired CustomerPortalService customerPortalService;
    @Autowired CustomerKycService customerKycService;
    @Autowired JwtService jwtService;
    @Autowired MockMvc mockMvc;
    @Autowired PayPulseProperties properties;

    @Autowired ContractRepository contractRepository;
    @Autowired DeviceRepository deviceRepository;
    @Autowired InstallmentScheduleRepository installmentScheduleRepository;
    @Autowired LedgerEntryRepository ledgerEntryRepository;
    @Autowired PaymentTransactionRepository paymentTransactionRepository;
    @Autowired DeviceCommandRepository deviceCommandRepository;
    @Autowired UserRepository userRepository;

    @Test
    void fullLifecycle_paymentUnlocksAnOverdueDevice() throws Exception {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        UUID contractId = provision(imei, agentId);
        UUID deviceId = deviceRepository.findByImei1(imei).orElseThrow().getId();

        // -- enroll ------------------------------------------------------------
        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(contractId);
        EnrollmentService.EnrolledDevice enrolled = enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                issued.token(), ecPublicKeyPem(), "{\"attest\":\"test\"}", "fcm-test", "Android 13", "1.0.0"));

        assertThat(enrolled.lease()).isNotNull();
        assertThat(signingService.verify(
                enrolled.lease().kid(),
                enrolled.lease().payloadJson().getBytes(StandardCharsets.UTF_8),
                enrolled.lease().signature())).as("enrollment lease signature").isTrue();
        assertThat(contractRepository.findById(contractId).orElseThrow().getStatus())
                .isEqualTo(ContractStatus.ACTIVE);
        assertThat(deviceRepository.findById(deviceId).orElseThrow().getLockStatus())
                .isEqualTo(LockStatus.ACTIVE);

        // -- account falls overdue and the device is locked --------------------
        Contract locked = contractRepository.findById(contractId).orElseThrow();
        locked.setStatus(ContractStatus.LOCKED);
        contractRepository.save(locked);
        Device lockedDevice = deviceRepository.findById(deviceId).orElseThrow();
        lockedDevice.setLockStatus(LockStatus.LOCKED);
        lockedDevice.setLockReason("OVERDUE");
        deviceRepository.save(lockedDevice);

        // -- customer pays one installment via a signed Paynow webhook ---------
        BigDecimal installment = contractRepository.findById(contractId).orElseThrow().getInstallmentAmount();
        String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        createPendingPayment(contractId, reference, installment);
        paymentService.handleWebhook(paidWebhook(reference, installment));

        // -- the paid customer is never left locked ---------------------------
        assertThat(paymentTransactionRepository
                .findByGatewayAndGatewayReference(PaynowGateway.NAME, reference).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.SUCCESS);
        assertThat(contractRepository.findById(contractId).orElseThrow().getStatus())
                .isEqualTo(ContractStatus.ACTIVE);
        assertThat(deviceRepository.findById(deviceId).orElseThrow().getLockStatus())
                .isEqualTo(LockStatus.ACTIVE);

        List<InstallmentSchedule> schedule =
                installmentScheduleRepository.findByContractIdOrderByInstallmentNumberAsc(contractId);
        assertThat(schedule.get(0).getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(schedule.get(1).getStatus()).isEqualTo(InstallmentStatus.PENDING);

        // Ledger: exactly one balanced PAYMENT posting (cash debit + receivable credit).
        List<LedgerEntry> paymentLegs = ledgerEntryRepository.findByContractId(contractId).stream()
                .filter(e -> "PAYMENT".equals(e.getRefType()))
                .toList();
        assertThat(paymentLegs).hasSize(2);

        // An UNLOCK command was queued for the device.
        assertThat(deviceCommandRepository.findByDeviceIdOrderByIssuedAtDesc(deviceId))
                .extracting(DeviceCommand::getType)
                .contains(DeviceCommandService.TYPE_UNLOCK);

        // Reconciliation proves contract.principalBalance == ledger RECEIVABLE balance.
        LedgerReconciliationService.ReconciliationResult reconciliation =
                ledgerReconciliationService.reconcileAll();
        assertThat(reconciliation.checkedContracts()).isGreaterThanOrEqualTo(1);
        assertThat(reconciliation.mismatchCount()).isZero();
    }

    @Test
    void fullPrepaymentReleasesTheDevicePermanently() throws Exception {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        UUID contractId = provision(imei, agentId);
        UUID deviceId = deviceRepository.findByImei1(imei).orElseThrow().getId();

        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(contractId);
        enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                issued.token(), ecPublicKeyPem(), null, null, "Android 13", "1.0.0"));

        BigDecimal financed = contractRepository.findById(contractId).orElseThrow().getFinancedAmount();
        String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        createPendingPayment(contractId, reference, financed);
        paymentService.handleWebhook(paidWebhook(reference, financed));

        assertThat(contractRepository.findById(contractId).orElseThrow().getStatus())
                .isEqualTo(ContractStatus.UNLOCKED_PERMANENT);
        assertThat(deviceRepository.findById(deviceId).orElseThrow().getLockStatus())
                .isEqualTo(LockStatus.UNLOCKED_PERMANENT);

        // Nothing left owed and every installment settled.
        Contract settled = contractRepository.findById(contractId).orElseThrow();
        assertThat(settled.getPrincipalBalance()).isEqualByComparingTo("0.00");
        assertThat(ledgerService.receivableOwed(settled).amount()).isEqualByComparingTo("0.00");

        List<InstallmentSchedule> schedule =
                installmentScheduleRepository.findByContractIdOrderByInstallmentNumberAsc(contractId);
        assertThat(schedule).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo(InstallmentStatus.PAID));

        assertThat(deviceCommandRepository.findByDeviceIdOrderByIssuedAtDesc(deviceId))
                .extracting(DeviceCommand::getType)
                .contains(DeviceCommandService.TYPE_PERMANENT_RELEASE);
    }

    @Test
    void heartbeatReturnsAVerifiableSignedLeaseAndPendingCommands() throws Exception {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        UUID contractId = provision(imei, agentId);
        UUID deviceId = deviceRepository.findByImei1(imei).orElseThrow().getId();

        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(contractId);
        enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                issued.token(), ecPublicKeyPem(), null, null, "Android 13", "1.0.0"));

        DeviceHeartbeatService.HeartbeatResult result = heartbeatService.handle(deviceId,
                new DeviceHeartbeatService.HeartbeatInput(
                        85, "Android 13", "1.0.0", "fcm-1", null, null, null,
                        System.currentTimeMillis(), null, null, null, null, null));

        assertThat(result.lease()).isNotNull();
        assertThat(signingService.verify(
                result.lease().kid(),
                result.lease().payloadJson().getBytes(StandardCharsets.UTF_8),
                result.lease().signature())).as("heartbeat lease signature").isTrue();
        assertThat(result.lease().payload().imei()).isEqualTo(imei);

        // The enrollment queued a POLICY_REFRESH, so at least one signed command is delivered.
        assertThat(result.commands()).isNotEmpty();
        result.commands().forEach(c -> assertThat(signingService.verify(
                c.kid(),
                canonicalCommand(c).getBytes(StandardCharsets.UTF_8),
                c.signature())).as("command %s signature", c.type()).isTrue());
    }

    @Test
    void customerCanSignInWithNationalIdAndPhoneNumber() {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        UUID contractId = provision(imei, agentId);

        CustomerPortalService.LoginResult login =
                customerPortalService.login("631234567A42", "0771000001");
        assertThat(login.accessToken()).isNotBlank();

        CustomerPortalService.PortfolioView portfolio =
                customerPortalService.portfolio(login.customerId());
        assertThat(portfolio.contracts())
                .extracting(CustomerPortalService.ContractView::id)
                .contains(contractId);
    }

    @Test
    void clientCanLoginWithPhoneOnlyAndTracksCompletion() throws Exception {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        String phone = "+263779988776";
        Contract created = provisioningService.create(new ContractProvisioningService.CreateContractCommand(
                "Phone Client",
                "63-9988776Z42",
                phone,
                null,
                "Bulawayo, Zimbabwe",
                "Guarantor Two",
                "+263789988776",
                imei,
                "SN-" + imei,
                "Samsung A05",
                "Samsung",
                new BigDecimal("100.00"),
                STARTER_PLAN_ID,
                Instant.now().plus(Duration.ofDays(5)),
                "v1"), agentId);
        UUID contractId = created.getId();
        UUID deviceId = deviceRepository.findByImei1(imei).orElseThrow().getId();

        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(contractId);
        enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                issued.token(), ecPublicKeyPem(), null, null, "Android 14", "1.0.0"));

        // Mismatched device identifier is rejected.
        assertThatThrownBy(() -> customerPortalService.clientLogin("0779988776", "WRONG-HW-ID"))
                .isInstanceOf(ApiException.class);

        // Matching device identifier issues persistent JWT and normalizes phone to +263...
        CustomerPortalService.ClientLoginResult login =
                customerPortalService.clientLogin("0779988776", "SN-" + imei);
        assertThat(login.accessToken()).isNotBlank();
        assertThat(login.phoneE164()).isEqualTo("+263779988776");
        assertThat(login.deviceId()).isEqualTo(deviceId);
        assertThat(jwtService.parse(login.accessToken()).get("role", String.class))
                .isEqualTo(CustomerPortalService.ROLE_CLIENT);

        CustomerPortalService.ClientContractView activeView = customerPortalService.clientContractByPhone(
                login.customerId(), CustomerPortalService.ROLE_CLIENT, "0779988776");
        assertThat(activeView.status()).isEqualTo("ACTIVE");
        assertThat(activeView.uninstallAllowed()).isFalse();
        assertThat(activeView.remainingBalance()).isGreaterThan(BigDecimal.ZERO);
        assertThat(activeView.remainingWeeks()).isGreaterThan(0);

        // Full payoff transitions client view to COMPLETED with uninstallAllowed = true.
        BigDecimal financed = contractRepository.findById(contractId).orElseThrow().getFinancedAmount();
        String ref = "IT-CLIENT-" + UUID.randomUUID().toString().substring(0, 8);
        createPendingPayment(contractId, ref, financed);
        paymentService.handleWebhook(paidWebhook(ref, financed));

        CustomerPortalService.ClientContractView completedView = customerPortalService.clientContractByPhone(
                login.customerId(), CustomerPortalService.ROLE_CLIENT, "+263779988776");
        assertThat(completedView.status()).isEqualTo("COMPLETED");
        assertThat(completedView.uninstallAllowed()).isTrue();
        assertThat(completedView.remainingBalance()).isEqualByComparingTo("0.00");
        assertThat(completedView.remainingWeeks()).isZero();
    }

    @Test
    void staffCanUploadCustomerNationalIdAndTraceByNationalIdOrImei() {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        UUID contractId = provision(imei, agentId);
        UUID customerId = contractRepository.findById(contractId).orElseThrow().getCustomer().getId();

        byte[] sampleJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x01, 0x02};
        CustomerKycService.KycDocumentSummary summary = customerKycService.uploadIdDocument(
                customerId, "client_nat_id.jpg", "image/jpeg", sampleJpeg, agentId, "FIELD_AGENT");

        assertThat(summary.hasIdDocument()).isTrue();
        assertThat(summary.fileName()).isEqualTo("client_nat_id.jpg");
        assertThat(summary.contentType()).isEqualTo("image/jpeg");
        assertThat(summary.sha256()).hasSize(64);

        CustomerKycService.DocumentPayload downloaded = customerKycService.getIdDocument(customerId);
        assertThat(downloaded.data()).isEqualTo(sampleJpeg);

        List<CustomerKycService.CustomerTraceView> tracedById = customerKycService.traceCustomers("63-1234567A42");
        assertThat(tracedById).isNotEmpty();
        assertThat(tracedById.get(0).idDocument().hasIdDocument()).isTrue();
        assertThat(tracedById.get(0).contracts())
                .extracting(CustomerKycService.TracedContract::imei1)
                .contains(imei);

        List<CustomerKycService.CustomerTraceView> tracedByImei = customerKycService.traceCustomers(imei);
        assertThat(tracedByImei).hasSize(1);
    }

    @Test
    void clientRoleTokenIsStrictlyScopedToClientEndpointsOnly() throws Exception {
        UUID agentId = ensureAgent();
        String imei = luhnImei();
        String phone = "+263775544332";
        Contract created = provisioningService.create(new ContractProvisioningService.CreateContractCommand(
                "Scoped Client",
                "63-5544332Z42",
                phone,
                null,
                "Gweru, Zimbabwe",
                "Guarantor Three",
                "+263785544332",
                imei,
                "SN-" + imei,
                "Tecno Pop 8",
                "Tecno",
                new BigDecimal("100.00"),
                STARTER_PLAN_ID,
                Instant.now().plus(Duration.ofDays(5)),
                "v1"), agentId);

        EnrollmentService.IssuedEnrollmentToken issued = enrollmentService.issue(created.getId());
        enrollmentService.redeem(new EnrollmentService.RedeemCommand(
                issued.token(), ecPublicKeyPem(), null, null, "Android 14", "1.0.0"));

        // Staff phone cannot authenticate via /api/v1/client/auth.
        mockMvc.perform(post("/api/v1/client/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\":\"0770000099\",\"deviceId\":\"SN-" + imei + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail")
                        .value("No active plan found for this number. Please check the number or contact support."));

        // Mismatched hardware device identifier is still rejected.
        mockMvc.perform(post("/api/v1/client/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\":\"0775544332\",\"deviceId\":\"WRONG-HW-ID\"}"))
                .andExpect(status().isUnauthorized());

        // Browser web session (WEB- prefix) resolves active client contract by phone number.
        mockMvc.perform(post("/api/v1/client/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\":\"0775544332\",\"deviceId\":\"WEB-browser-test-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneE164").value("+263775544332"));

        // Client phone + bound device authenticates via POST /api/v1/client/auth with ROLE_CLIENT.
        String loginBody = mockMvc.perform(post("/api/v1/client/auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\":\"0775544332\",\"deviceId\":\"SN-" + imei + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
                .readTree(loginBody).get("accessToken").asText();

        // Client JWT can access /api/v1/client/contract/{phone}
        mockMvc.perform(get("/api/v1/client/contract/+263775544332")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Client JWT is strictly forbidden from admin, agent, reports, and staff/legacy payment routes.
        mockMvc.perform(get("/api/v1/admin/fleet")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/agent/contracts/plans")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/kpi")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/agent/customers/trace?q=63-5544332Z42")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ helpers

    private UUID provision(String imei, UUID agentId) {
        Contract contract = provisioningService.create(new ContractProvisioningService.CreateContractCommand(
                "Integration Customer",
                "63-1234567A42",
                "+263771000001",
                null,
                "Harare, Zimbabwe",
                "Guarantor Person",
                "+263781000001",
                imei,
                "SN-" + imei,
                "Tecno Spark 10",
                "Tecno",
                new BigDecimal("100.00"),
                STARTER_PLAN_ID,
                Instant.now().plus(Duration.ofDays(5)),
                "v1"), agentId);
        return contract.getId();
    }

    private UUID ensureAgent() {
        return userRepository.findByEmail(AGENT_EMAIL).orElseGet(() -> {
            User user = new User();
            user.setId(UUID.randomUUID());
            user.setFullName("IT Agent");
            user.setEmail(AGENT_EMAIL);
            user.setPhoneNumber("+263770000099");
            user.setPasswordHash("not-a-real-hash");
            user.setRole(Role.FIELD_AGENT);
            user.setActive(true);
            return userRepository.save(user);
        }).getId();
    }

    private void createPendingPayment(UUID contractId, String reference, BigDecimal amount) {
        PaymentTransaction tx = new PaymentTransaction();
        tx.setId(UUID.randomUUID());
        tx.setContract(contractRepository.findById(contractId).orElseThrow());
        tx.setAmount(amount);
        tx.setCurrency(contractRepository.findById(contractId).orElseThrow().getCurrency());
        tx.setGateway(PaynowGateway.NAME);
        tx.setGatewayReference(reference);
        tx.setStatus(PaymentStatus.PENDING);
        paymentTransactionRepository.save(tx);
    }

    private Map<String, String> paidWebhook(String reference, BigDecimal amount) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("reference", reference);
        fields.put("paynowreference", "PN-" + reference);
        fields.put("amount", amount.toPlainString());
        fields.put("status", "paid");
        fields.put("pollurl", "");
        fields.put("hash", PaynowHash.compute(fields, PaynowHash.WEBHOOK_ORDER,
                properties.paynow().integrationKey()));
        return fields;
    }

    private static String canonicalCommand(DeviceCommandService.SignedCommand c) {
        return String.join("\n",
                c.commandId(), c.type(),
                c.issuedAt() == null ? "" : c.issuedAt(),
                c.expiresAt() == null ? "" : c.expiresAt(),
                c.payload() == null ? "" : c.payload());
    }

    private static byte[] unused() {
        return new byte[0];
    }

    /** A structurally valid EC P-256 public key in X.509 PEM, as the DPC would supply. */
    private static String ecPublicKeyPem() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = generator.generateKeyPair();
        return PemUtil.toPem(keyPair.getPublic());
    }

    /** Random 15-digit Luhn-valid IMEI so each test provisions a fresh device. */
    private static String luhnImei() {
        StringBuilder body = new StringBuilder("35");
        for (int i = 0; i < 12; i++) {
            body.append(ThreadLocalRandom.current().nextInt(10));
        }
        String digits = body.toString();
        int sum = 0;
        boolean doubleDigit = true;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleDigit) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleDigit = !doubleDigit;
        }
        int check = (10 - (sum % 10)) % 10;
        return digits + check;
    }
}
