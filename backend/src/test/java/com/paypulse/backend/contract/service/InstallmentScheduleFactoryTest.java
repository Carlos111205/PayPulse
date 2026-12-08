package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.FinancingPlan;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.domain.RepaymentFrequency;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The schedule must sum <em>exactly</em> to the financed amount — not one cent
 * may be created or lost through rounding. The final installment absorbs the
 * remainder.
 */
class InstallmentScheduleFactoryTest {

    private final InstallmentScheduleFactory factory = new InstallmentScheduleFactory();

    private Contract contract(BigDecimal financed, int term, RepaymentFrequency freq, CurrencyCode currency) {
        FinancingPlan plan = new FinancingPlan();
        plan.setTermInstallments(term);
        plan.setFrequency(freq);

        Contract c = new Contract();
        c.setId(UUID.randomUUID());
        c.setPlan(plan);
        c.setFinancedAmount(financed);
        c.setCurrency(currency);
        c.setRepaymentFrequency(freq);
        return c;
    }

    @Test
    void installmentAmountIsFinancedDividedByTermRoundedHalfEven() {
        Contract c = contract(new BigDecimal("1000.00"), 3, RepaymentFrequency.WEEKLY, CurrencyCode.USD);
        List<InstallmentSchedule> schedule = factory.build(c, Instant.parse("2026-01-01T00:00:00Z"));

        assertThat(schedule).hasSize(3);
        assertThat(c.getInstallmentAmount()).isEqualByComparingTo("333.33");
        assertThat(schedule.get(0).getAmount()).isEqualByComparingTo("333.33");
        assertThat(schedule.get(1).getAmount()).isEqualByComparingTo("333.33");
        // Last installment absorbs the rounding remainder so the sum is exact.
        assertThat(schedule.get(2).getAmount()).isEqualByComparingTo("333.34");
    }

    @Test
    void installmentsAlwaysSumExactlyToTheFinancedAmount() {
        for (String financed : new String[]{"100.00", "999.99", "1234.56", "0.10"}) {
            for (int term : new int[]{3, 7, 13, 24}) {
                Contract c = contract(new BigDecimal(financed), term, RepaymentFrequency.MONTHLY, CurrencyCode.USD);
                List<InstallmentSchedule> schedule = factory.build(c, Instant.parse("2026-01-01T00:00:00Z"));
                BigDecimal sum = schedule.stream()
                        .map(InstallmentSchedule::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                assertThat(sum)
                        .as("financed=%s term=%d", financed, term)
                        .isEqualByComparingTo(financed);
            }
        }
    }

    @Test
    void everyRowStartsPendingAndUnpaid() {
        Contract c = contract(new BigDecimal("600.00"), 6, RepaymentFrequency.WEEKLY, CurrencyCode.USD);
        List<InstallmentSchedule> schedule = factory.build(c, Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(schedule).allSatisfy(row -> {
            assertThat(row.getAmountPaid()).isEqualByComparingTo("0.00");
            assertThat(row.getStatus()).isEqualTo(InstallmentStatus.PENDING);
            assertThat(row.getContract()).isEqualTo(c);
        });
        assertThat(schedule).extracting(InstallmentSchedule::getInstallmentNumber)
                .containsExactly(1, 2, 3, 4, 5, 6);
    }

    @Test
    void dueDatesAdvanceByTheRepaymentFrequency() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        Contract weekly = contract(new BigDecimal("400.00"), 4, RepaymentFrequency.WEEKLY, CurrencyCode.USD);
        List<InstallmentSchedule> ws = factory.build(weekly, start);
        assertThat(ws.get(0).getDueDate()).isEqualTo(start.plus(7, ChronoUnit.DAYS));
        assertThat(ws.get(2).getDueDate()).isEqualTo(start.plus(21, ChronoUnit.DAYS));

        Contract monthly = contract(new BigDecimal("300.00"), 3, RepaymentFrequency.MONTHLY, CurrencyCode.USD);
        List<InstallmentSchedule> ms = factory.build(monthly, start);
        assertThat(ms.get(0).getDueDate()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
        assertThat(ms.get(1).getDueDate()).isEqualTo(Instant.parse("2026-03-01T00:00:00Z"));
    }
}
