package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.common.money.CurrencyMismatchException;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The allocation watermark: oldest unpaid first, then current, then prepayment.
 * Partial payments mark PARTIAL; overpayment becomes credit; the contract's
 * derived balance/next-due are always recomputed from the schedule.
 */
class PaymentAllocationServiceTest {

    private InstallmentScheduleRepository repository;
    private PaymentAllocationService service;

    @BeforeEach
    void setUp() {
        repository = mock(InstallmentScheduleRepository.class);
        service = new PaymentAllocationService(repository);
    }

    private InstallmentSchedule installment(Contract c, int n, String amount, String paid, Instant due) {
        InstallmentSchedule s = new InstallmentSchedule();
        s.setId(UUID.randomUUID());
        s.setContract(c);
        s.setInstallmentNumber(n);
        s.setAmount(new BigDecimal(amount));
        s.setAmountPaid(new BigDecimal(paid));
        s.setStatus(new BigDecimal(paid).signum() == 0 ? InstallmentStatus.PENDING : InstallmentStatus.PARTIAL);
        s.setDueDate(due);
        return s;
    }

    private Contract contract(CurrencyCode currency) {
        Contract c = new Contract();
        c.setId(UUID.randomUUID());
        c.setCurrency(currency);
        c.setContractReference("PP-TEST01");
        return c;
    }

    @Test
    void partialPaymentMarksOldestInstallmentPartialAndHeadOfWaterfall() {
        Contract c = contract(CurrencyCode.USD);
        List<InstallmentSchedule> schedule = new ArrayList<>(List.of(
                installment(c, 1, "100.00", "0.00", Instant.parse("2026-01-08T00:00:00Z")),
                installment(c, 2, "100.00", "0.00", Instant.parse("2026-01-15T00:00:00Z")),
                installment(c, 3, "100.00", "0.00", Instant.parse("2026-01-22T00:00:00Z"))));
        when(repository.findByContractIdOrderByInstallmentNumberAsc(c.getId())).thenReturn(schedule);

        PaymentAllocationService.AllocationResult r = service.allocate(c, Money.of("150.00", CurrencyCode.USD));

        assertThat(schedule.get(0).getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(schedule.get(0).getAmountPaid()).isEqualByComparingTo("100.00");
        assertThat(schedule.get(1).getStatus()).isEqualTo(InstallmentStatus.PARTIAL);
        assertThat(schedule.get(1).getAmountPaid()).isEqualByComparingTo("50.00");
        assertThat(schedule.get(2).getStatus()).isEqualTo(InstallmentStatus.PENDING);

        assertThat(r.allocated().amount()).isEqualByComparingTo("150.00");
        assertThat(r.credit().amount()).isEqualByComparingTo("0.00");
        assertThat(r.fullyPaid()).isFalse();
        assertThat(c.getPrincipalBalance()).isEqualByComparingTo("150.00");
        assertThat(c.getNextDueDate()).isEqualTo(Instant.parse("2026-01-15T00:00:00Z"));
    }

    @Test
    void overpaymentSettlesEverythingAndBecomesPrepaymentCredit() {
        Contract c = contract(CurrencyCode.USD);
        List<InstallmentSchedule> schedule = new ArrayList<>(List.of(
                installment(c, 1, "100.00", "0.00", Instant.parse("2026-01-08T00:00:00Z")),
                installment(c, 2, "100.00", "0.00", Instant.parse("2026-01-15T00:00:00Z")),
                installment(c, 3, "100.00", "0.00", Instant.parse("2026-01-22T00:00:00Z"))));
        when(repository.findByContractIdOrderByInstallmentNumberAsc(c.getId())).thenReturn(schedule);

        PaymentAllocationService.AllocationResult r = service.allocate(c, Money.of("350.00", CurrencyCode.USD));

        assertThat(schedule).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo(InstallmentStatus.PAID));
        assertThat(r.allocated().amount()).isEqualByComparingTo("300.00");
        assertThat(r.credit().amount()).isEqualByComparingTo("50.00");
        assertThat(r.fullyPaid()).isTrue();
        assertThat(c.getPrincipalBalance()).isEqualByComparingTo("0.00");
        assertThat(c.getNextDueDate()).isNull();
    }

    @Test
    void topUpPaymentFullySettlesAPartiallyPaidInstallment() {
        Contract c = contract(CurrencyCode.USD);
        List<InstallmentSchedule> schedule = new ArrayList<>(List.of(
                installment(c, 1, "100.00", "60.00", Instant.parse("2026-01-08T00:00:00Z")),
                installment(c, 2, "100.00", "0.00", Instant.parse("2026-01-15T00:00:00Z"))));
        when(repository.findByContractIdOrderByInstallmentNumberAsc(c.getId())).thenReturn(schedule);

        service.allocate(c, Money.of("40.00", CurrencyCode.USD));

        assertThat(schedule.get(0).getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(schedule.get(0).getAmountPaid()).isEqualByComparingTo("100.00");
        assertThat(schedule.get(1).getAmountPaid()).isEqualByComparingTo("0.00");
        assertThat(c.getPrincipalBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void refusesCrossCurrencyPayment() {
        Contract c = contract(CurrencyCode.USD);
        when(repository.findByContractIdOrderByInstallmentNumberAsc(any())).thenReturn(new ArrayList<>());
        assertThatThrownBy(() -> service.allocate(c, Money.of("10.00", CurrencyCode.ZIG)))
                .isInstanceOf(CurrencyMismatchException.class);
    }
}
