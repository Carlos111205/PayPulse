package com.paypulse.backend.customer.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.domain.RepaymentFrequency;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.domain.LockStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerPortalServiceTest {

    @Test
    void phoneMatchesAcrossLocalAndInternationalZimbabweFormats() {
        assertThat(CustomerPortalService.phoneMatches("+263771234567", "0771234567")).isTrue();
        assertThat(CustomerPortalService.phoneMatches("0771234567", "+263 77 123-4567")).isTrue();
        assertThat(CustomerPortalService.phoneMatches("263771234567", "0771234567")).isTrue();
        assertThat(CustomerPortalService.phoneMatches("+263771234567", "+263771234568")).isFalse();
        assertThat(CustomerPortalService.phoneMatches("+263771234567", "")).isFalse();
    }

    @Test
    void toE164ZimbabweNormalizesAndValidatesFormats() {
        assertThat(CustomerPortalService.toE164Zimbabwe("0771234567")).isEqualTo("+263771234567");
        assertThat(CustomerPortalService.toE164Zimbabwe("+263 77 123 4567")).isEqualTo("+263771234567");
        assertThat(CustomerPortalService.toE164Zimbabwe("263781234567")).isEqualTo("+263781234567");
        assertThat(CustomerPortalService.toE164Zimbabwe("771234567")).isEqualTo("+263771234567");

        assertThatThrownBy(() -> CustomerPortalService.toE164Zimbabwe("12345"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> CustomerPortalService.toE164Zimbabwe("   "))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void computeRemainingWeeksHandlesFrequenciesAndPaidOffContracts() {
        Contract weekly = new Contract();
        weekly.setPrincipalBalance(new BigDecimal("120.00"));
        weekly.setInstallmentAmount(new BigDecimal("10.00"));
        weekly.setRepaymentFrequency(RepaymentFrequency.WEEKLY);

        InstallmentSchedule paid = new InstallmentSchedule();
        paid.setStatus(InstallmentStatus.PAID);
        InstallmentSchedule pending1 = new InstallmentSchedule();
        pending1.setStatus(InstallmentStatus.PENDING);
        InstallmentSchedule pending2 = new InstallmentSchedule();
        pending2.setStatus(InstallmentStatus.OVERDUE);

        assertThat(CustomerPortalService.computeRemainingWeeks(weekly, List.of(paid, pending1, pending2)))
                .isEqualTo(2);

        Contract monthly = new Contract();
        monthly.setPrincipalBalance(new BigDecimal("100.00"));
        monthly.setInstallmentAmount(new BigDecimal("50.00"));
        monthly.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        assertThat(CustomerPortalService.computeRemainingWeeks(monthly, List.of(pending1, pending2)))
                .isEqualTo(8);

        weekly.setPrincipalBalance(BigDecimal.ZERO);
        assertThat(CustomerPortalService.computeRemainingWeeks(weekly, List.of(pending1))).isZero();
    }

    @Test
    void resolveClientStatusMapsActiveOverdueAndCompleted() {
        Instant now = Instant.parse("2026-12-16T10:00:00Z");
        Device device = new Device();
        device.setId(UUID.randomUUID());
        device.setLockStatus(LockStatus.ACTIVE);

        Contract active = new Contract();
        active.setStatus(ContractStatus.ACTIVE);
        active.setPrincipalBalance(new BigDecimal("50.00"));

        assertThat(CustomerPortalService.resolveClientStatus(
                active, device, 4, now.plusSeconds(3600), now)).isEqualTo("ACTIVE");
        assertThat(CustomerPortalService.resolveClientStatus(
                active, device, 4, now.minusSeconds(60), now)).isEqualTo("OVERDUE");

        active.setStatus(ContractStatus.UNLOCKED_PERMANENT);
        active.setPrincipalBalance(BigDecimal.ZERO);
        assertThat(CustomerPortalService.resolveClientStatus(
                active, device, 0, now.minusSeconds(60), now)).isEqualTo("COMPLETED");
    }

    @Test
    void matchesDeviceIdentifierChecksHardwareSerialImeiAndUuid() {
        Device device = new Device();
        UUID id = UUID.randomUUID();
        device.setId(id);
        device.setImei1("351234567890123");
        device.setSerialNumber("SN-9988");
        device.setHardwareId("android-hw-001");

        assertThat(CustomerPortalService.matchesDeviceIdentifier(device, id.toString())).isTrue();
        assertThat(CustomerPortalService.matchesDeviceIdentifier(device, "ANDROID-HW-001")).isTrue();
        assertThat(CustomerPortalService.matchesDeviceIdentifier(device, "SN-9988")).isTrue();
        assertThat(CustomerPortalService.matchesDeviceIdentifier(device, "351234567890123")).isTrue();
        assertThat(CustomerPortalService.matchesDeviceIdentifier(device, "wrong-device")).isFalse();
    }
}
