package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.common.crypto.PiiCrypto;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.error.ValidationException;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.FinancingPlan;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.FinancingPlanRepository;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import com.paypulse.backend.customer.domain.Customer;
import com.paypulse.backend.customer.repo.CustomerRepository;
import com.paypulse.backend.customer.service.NationalIdNormalizer;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.LockStatus;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.device.repo.ImeiBlacklistRepository;
import com.paypulse.backend.device.service.ImeiUtil;
import com.paypulse.backend.identity.domain.User;
import com.paypulse.backend.identity.repo.UserRepository;
import com.paypulse.backend.ledger.service.LedgerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Creates a financing contract: validates the customer and device, computes the
 * price markup/deposit from the plan, generates the installment schedule, and
 * opens the double-entry ledger.
 *
 * <p>The contract starts in {@link ContractStatus#PENDING_PROVISIONING}; it only
 * becomes {@code ACTIVE} when the device redeems its single-use enrollment token
 * (see {@code EnrollmentService}). No money is recognised as financed-away until
 * the ledger posting succeeds, and the schedule always sums exactly to the
 * financed amount.
 */
@Service
public class ContractProvisioningService {

    private static final EnumSet<ContractStatus> LIVE_CONTRACT_STATUSES =
            EnumSet.of(ContractStatus.PENDING_PROVISIONING, ContractStatus.ACTIVE,
                    ContractStatus.WARNING, ContractStatus.LOCKED);

    private final CustomerRepository customerRepository;
    private final DeviceRepository deviceRepository;
    private final ContractRepository contractRepository;
    private final FinancingPlanRepository financingPlanRepository;
    private final InstallmentScheduleRepository installmentScheduleRepository;
    private final ImeiBlacklistRepository imeiBlacklistRepository;
    private final UserRepository userRepository;
    private final PiiCrypto piiCrypto;
    private final ContractReferenceGenerator referenceGenerator;
    private final InstallmentScheduleFactory scheduleFactory;
    private final LedgerService ledgerService;
    private final PayPulseProperties properties;
    private final Clock clock;

    public ContractProvisioningService(CustomerRepository customerRepository,
                                       DeviceRepository deviceRepository,
                                       ContractRepository contractRepository,
                                       FinancingPlanRepository financingPlanRepository,
                                       InstallmentScheduleRepository installmentScheduleRepository,
                                       ImeiBlacklistRepository imeiBlacklistRepository,
                                       UserRepository userRepository,
                                       PiiCrypto piiCrypto,
                                       ContractReferenceGenerator referenceGenerator,
                                       InstallmentScheduleFactory scheduleFactory,
                                       LedgerService ledgerService,
                                       PayPulseProperties properties,
                                       Clock clock) {
        this.customerRepository = customerRepository;
        this.deviceRepository = deviceRepository;
        this.contractRepository = contractRepository;
        this.financingPlanRepository = financingPlanRepository;
        this.installmentScheduleRepository = installmentScheduleRepository;
        this.imeiBlacklistRepository = imeiBlacklistRepository;
        this.userRepository = userRepository;
        this.piiCrypto = piiCrypto;
        this.referenceGenerator = referenceGenerator;
        this.scheduleFactory = scheduleFactory;
        this.ledgerService = ledgerService;
        this.properties = properties;
        this.clock = clock;
    }

    /** Everything needed to open a contract. */
    public record CreateContractCommand(
            String customerFullName,
            String nationalIdNumber,
            String phoneNumber,
            String altPhoneNumber,
            String residentialAddress,
            String guarantorName,
            String guarantorPhone,
            String deviceImei,
            String deviceSerialNumber,
            String deviceModel,
            String manufacturer,
            BigDecimal devicePrice,
            UUID planId,
            Instant firstDueDate,
            String consentVersion) {
    }

    @Transactional
    public Contract create(CreateContractCommand cmd, UUID agentId) {
        if (cmd.devicePrice() == null || cmd.devicePrice().signum() <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Device price must be positive");
        }
        if (cmd.firstDueDate() == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "firstDueDate is required");
        }

        FinancingPlan plan = financingPlanRepository.findById(cmd.planId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown financing plan"));
        User agent = userRepository.findById(agentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown agent"));

        Device device = resolveDevice(cmd);
        Customer customer = resolveCustomer(cmd);

        int scale = plan.getCurrency().scale();
        BigDecimal price = cmd.devicePrice().setScale(scale, RoundingMode.HALF_EVEN);
        BigDecimal markup = price.multiply(plan.getMarkupPercent())
                .divide(BigDecimal.valueOf(100), scale, RoundingMode.HALF_EVEN);
        BigDecimal deposit = price.multiply(plan.getDepositPercent())
                .divide(BigDecimal.valueOf(100), scale, RoundingMode.HALF_EVEN);
        BigDecimal totalPrice = price.add(markup);
        BigDecimal financed = totalPrice.subtract(deposit);
        if (financed.signum() <= 0) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "Deposit covers the entire price — nothing to finance");
        }

        Instant now = clock.instant();
        Contract contract = new Contract();
        contract.setId(UUID.randomUUID());
        contract.setContractReference(referenceGenerator.next());
        contract.setDevice(device);
        contract.setCustomer(customer);
        contract.setAgent(agent);
        contract.setPlan(plan);
        contract.setCurrency(plan.getCurrency());
        contract.setTotalPrice(totalPrice);
        contract.setMarkupAmount(markup);
        contract.setDepositPaid(deposit);
        contract.setFinancedAmount(financed);
        contract.setPrincipalBalance(financed);
        contract.setRepaymentFrequency(plan.getFrequency());
        contract.setGracePeriodHours(properties.policy().defaultGraceHours());
        contract.setMaxExtensionsUsed(0);
        contract.setNextDueDate(cmd.firstDueDate());
        contract.setStatus(ContractStatus.PENDING_PROVISIONING);
        contract.setConsentSignedAt(now);
        contract.setConsentVersion(cmd.consentVersion());
        Contract saved = contractRepository.saveAndFlush(contract);

        List<InstallmentSchedule> schedule = scheduleFactory.build(saved, cmd.firstDueDate());
        for (InstallmentSchedule row : schedule) {
            row.setId(UUID.randomUUID());
        }
        installmentScheduleRepository.saveAll(schedule);

        ledgerService.postFinancing(saved);
        ledgerService.postDeposit(saved);
        return saved;
    }

    private Device resolveDevice(CreateContractCommand cmd) {
        String imei;
        try {
            imei = ImeiUtil.normalize(cmd.deviceImei());
        } catch (IllegalArgumentException ex) {
            throw new ValidationException(ErrorCode.VALIDATION_ERROR.defaultTitle(),
                    List.of(new ValidationException.FieldError("deviceImei", ex.getMessage())));
        }
        if (imeiBlacklistRepository.existsByImei(imei)) {
            throw new ApiException(ErrorCode.IMEI_BLACKLISTED, "IMEI is blacklisted: " + imei);
        }

        Device device = deviceRepository.findByImei1(imei).orElse(null);
        if (device != null) {
            if (contractRepository.findFirstByDeviceIdAndStatusIn(device.getId(), LIVE_CONTRACT_STATUSES).isPresent()) {
                throw new ApiException(ErrorCode.CONFLICT, "Device is already financed by a live contract");
            }
            device.setDeviceModel(cmd.deviceModel() != null ? cmd.deviceModel() : device.getDeviceModel());
            device.setManufacturer(cmd.manufacturer() != null ? cmd.manufacturer() : device.getManufacturer());
            return deviceRepository.save(device);
        }

        String serial = cmd.deviceSerialNumber() == null ? null : cmd.deviceSerialNumber().trim();
        if (serial != null && !serial.isBlank() && deviceRepository.findBySerialNumber(serial).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "Serial number already registered: " + serial);
        }

        Device created = new Device();
        created.setId(UUID.randomUUID());
        created.setImei1(imei);
        created.setSerialNumber(serial == null || serial.isBlank() ? imei : serial);
        created.setDeviceModel(cmd.deviceModel());
        created.setManufacturer(cmd.manufacturer());
        created.setLockStatus(LockStatus.PENDING_PROVISIONING);
        created.setConsentLocation(false);
        return deviceRepository.save(created);
    }

    private Customer resolveCustomer(CreateContractCommand cmd) {
        String normalised = NationalIdNormalizer.normalize(cmd.nationalIdNumber());
        String blindIndex = piiCrypto.blindIndex(normalised);
        return customerRepository.findByNationalIdBlindIndex(blindIndex).orElseGet(() -> {
            Customer customer = new Customer();
            customer.setId(UUID.randomUUID());
            customer.setFullName(cmd.customerFullName());
            customer.setNationalIdNumber(piiCrypto.encrypt(normalised));
            customer.setNationalIdBlindIndex(blindIndex);
            customer.setPhoneNumber(cmd.phoneNumber());
            customer.setAltPhoneNumber(cmd.altPhoneNumber());
            customer.setResidentialAddress(cmd.residentialAddress());
            customer.setGuarantorName(cmd.guarantorName());
            customer.setGuarantorPhone(cmd.guarantorPhone());
            return customerRepository.save(customer);
        });
    }
}
