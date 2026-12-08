package com.paypulse.backend.admin.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.DeviceCommand;
import com.paypulse.backend.device.domain.DeviceEvent;
import com.paypulse.backend.device.repo.DeviceCommandRepository;
import com.paypulse.backend.device.repo.DeviceEventRepository;
import com.paypulse.backend.payment.domain.PaymentTransaction;
import com.paypulse.backend.payment.repo.PaymentTransactionRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Read-side fleet queries for the admin console: filterable, server-side
 * paginated search and a full device-detail projection.
 */
@Service
public class FleetService {

    private final ContractRepository contractRepository;
    private final InstallmentScheduleRepository installmentScheduleRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final DeviceCommandRepository deviceCommandRepository;
    private final DeviceEventRepository deviceEventRepository;
    private final Clock clock;

    public FleetService(ContractRepository contractRepository,
                        InstallmentScheduleRepository installmentScheduleRepository,
                        PaymentTransactionRepository paymentTransactionRepository,
                        DeviceCommandRepository deviceCommandRepository,
                        DeviceEventRepository deviceEventRepository,
                        Clock clock) {
        this.contractRepository = contractRepository;
        this.installmentScheduleRepository = installmentScheduleRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.deviceCommandRepository = deviceCommandRepository;
        this.deviceEventRepository = deviceEventRepository;
        this.clock = clock;
    }

    /** Fleet search filters; every field is optional. */
    public record FleetFilter(ContractStatus status, UUID agentId, CurrencyCode currency, UUID planId,
                              boolean offlineOnly, String query) {
    }

    public record FleetRow(UUID contractId, String contractReference, String status, String currency,
                           BigDecimal principalBalance, Instant nextDueDate,
                           UUID deviceId, String imei1, String deviceModel, String lockStatus,
                           Instant lastHeartbeatAt, String lockReason,
                           String customerName, String customerPhone, String agentName) {
    }

    @Transactional(readOnly = true)
    public Page<FleetRow> search(FleetFilter filter, Pageable pageable) {
        Instant offlineCutoff = clock.instant().minusSeconds(24 * 3600);
        Specification<Contract> spec = buildSpecification(filter, offlineCutoff);
        return contractRepository.findAll(spec, pageable).map(FleetService::toRow);
    }

    private Specification<Contract> buildSpecification(FleetFilter filter, Instant offlineCutoff) {
        String q = filter.query() == null ? null : filter.query().trim().toLowerCase();
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (filter.status() != null) {
                predicates.add(cb.equal(root.get("status"), filter.status()));
            }
            if (filter.currency() != null) {
                predicates.add(cb.equal(root.get("currency"), filter.currency()));
            }
            if (filter.agentId() != null) {
                predicates.add(cb.equal(root.get("agent").get("id"), filter.agentId()));
            }
            if (filter.planId() != null) {
                predicates.add(cb.equal(root.get("plan").get("id"), filter.planId()));
            }
            Join<Object, Object> device = root.join("device");
            if (filter.offlineOnly()) {
                predicates.add(cb.or(
                        cb.isNull(device.get("lastHeartbeatAt")),
                        cb.lessThan(device.get("lastHeartbeatAt"), offlineCutoff)));
            }
            if (q != null && !q.isEmpty()) {
                Join<Object, Object> customer = root.join("customer");
                String like = "%" + q + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("contractReference")), like),
                        cb.like(cb.lower(customer.get("fullName")), like),
                        cb.like(cb.lower(customer.get("phoneNumber")), like),
                        cb.like(device.get("imei1"), like)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /** Full detail for one contract: schedule, payments, commands, events, telemetry. */
    public record Detail(ContractSummary contract, List<InstallmentRow> schedule, List<PaymentRow> payments,
                         List<CommandRow> commands, List<EventRow> events, List<LocationRow> locations) {
    }

    public record ContractSummary(UUID id, String contractReference, String status, String currency,
                                  BigDecimal totalPrice, BigDecimal depositPaid, BigDecimal financedAmount,
                                  BigDecimal principalBalance, BigDecimal installmentAmount,
                                  String repaymentFrequency, Instant nextDueDate, Instant createdAt,
                                  UUID deviceId, String imei1, String deviceModel, String manufacturer,
                                  String lockStatus, String lockReason, Instant temporaryUnlockUntil,
                                  boolean consentLocation, Integer batteryLevel, String osVersion,
                                  String dpcVersion, Instant lastHeartbeatAt,
                                  String customerName, String customerPhone, String customerNationalId,
                                  String agentName) {
    }

    public record InstallmentRow(int number, Instant dueDate, BigDecimal amount, BigDecimal amountPaid,
                                 String status) {
    }

    public record PaymentRow(UUID id, BigDecimal amount, String currency, String gateway,
                             String gatewayReference, String status, String receiptNumber, Instant createdAt) {
    }

    public record CommandRow(UUID id, String commandId, String type, String status, int attempts,
                             Instant issuedAt, Instant ackedAt) {
    }

    public record EventRow(UUID id, String type, String payload, Instant createdAt) {
    }

    public record LocationRow(BigDecimal latitude, BigDecimal longitude, Instant at) {
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID contractId) {
        Contract c = contractRepository.findById(contractId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract"));
        Device device = c.getDevice();

        List<InstallmentRow> schedule = installmentScheduleRepository
                .findByContractIdOrderByInstallmentNumberAsc(contractId).stream()
                .map(FleetService::toInstallment).toList();
        List<PaymentRow> payments = paymentTransactionRepository
                .findByContractIdOrderByCreatedAtDesc(contractId).stream()
                .map(FleetService::toPayment).toList();
        List<CommandRow> commands = deviceCommandRepository
                .findByDeviceIdOrderByIssuedAtDesc(device.getId()).stream()
                .map(FleetService::toCommand).toList();
        List<EventRow> events = deviceEventRepository
                .findByDeviceIdOrderByCreatedAtDesc(device.getId()).stream()
                .map(FleetService::toEvent).toList();

        List<LocationRow> locations = new ArrayList<>();
        if (device.isConsentLocation() && device.getDeviceLatitude() != null && device.getDeviceLongitude() != null) {
            locations.add(new LocationRow(device.getDeviceLatitude(), device.getDeviceLongitude(),
                    device.getLastHeartbeatAt()));
        }

        ContractSummary summary = new ContractSummary(
                c.getId(), c.getContractReference(), c.getStatus().name(), c.getCurrency().isoCode(),
                c.getTotalPrice(), c.getDepositPaid(), c.getFinancedAmount(), c.getPrincipalBalance(),
                c.getInstallmentAmount(), c.getRepaymentFrequency().name(), c.getNextDueDate(), c.getCreatedAt(),
                device.getId(), device.getImei1(), device.getDeviceModel(), device.getManufacturer(),
                device.getLockStatus() == null ? null : device.getLockStatus().name(), device.getLockReason(),
                device.getTemporaryUnlockUntil(), device.isConsentLocation(), device.getBatteryLevel(),
                device.getOsVersion(), device.getDpcVersion(), device.getLastHeartbeatAt(),
                c.getCustomer().getFullName(), c.getCustomer().getPhoneNumber(),
                c.getCustomer().getNationalIdNumber(), c.getAgent().getFullName());

        return new Detail(summary, schedule, payments, commands, events, locations);
    }

    private static FleetRow toRow(Contract c) {
        Device d = c.getDevice();
        return new FleetRow(
                c.getId(), c.getContractReference(), c.getStatus().name(), c.getCurrency().isoCode(),
                c.getPrincipalBalance(), c.getNextDueDate(),
                d.getId(), d.getImei1(), d.getDeviceModel(),
                d.getLockStatus() == null ? null : d.getLockStatus().name(),
                d.getLastHeartbeatAt(), d.getLockReason(),
                c.getCustomer().getFullName(), c.getCustomer().getPhoneNumber(), c.getAgent().getFullName());
    }

    private static InstallmentRow toInstallment(InstallmentSchedule s) {
        return new InstallmentRow(s.getInstallmentNumber(), s.getDueDate(), s.getAmount(), s.getAmountPaid(),
                s.getStatus().name());
    }

    private static PaymentRow toPayment(PaymentTransaction p) {
        return new PaymentRow(p.getId(), p.getAmount(), p.getCurrency().isoCode(), p.getGateway(),
                p.getGatewayReference(), p.getStatus().name(), p.getReceiptNumber(), p.getCreatedAt());
    }

    private static CommandRow toCommand(DeviceCommand c) {
        return new CommandRow(c.getId(), c.getCommandId(), c.getType(), c.getStatus().name(),
                c.getAttempts() == null ? 0 : c.getAttempts(), c.getIssuedAt(), c.getAckedAt());
    }

    private static EventRow toEvent(DeviceEvent e) {
        return new EventRow(e.getId(), e.getEventType().name(), e.getPayload(), e.getCreatedAt());
    }
}
