package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.domain.RepaymentFrequency;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Deterministically splits a contract's financed amount into an installment
 * schedule. The per-installment amount is {@code financed / term} rounded
 * HALF_EVEN; the final installment absorbs the rounding remainder so the
 * installments always sum exactly to the financed amount (money is sacred — no
 * cent may be created or lost through rounding).
 */
@Component
public class InstallmentScheduleFactory {

    public List<InstallmentSchedule> build(Contract contract, Instant firstDueDate) {
        if (contract.getPlan() == null || contract.getPlan().getTermInstallments() == null) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "A contract must reference a financing plan with a term to build a schedule");
        }
        int term = contract.getPlan().getTermInstallments();
        if (term <= 0) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "Financing plan term must be positive");
        }
        BigDecimal financed = contract.getFinancedAmount();
        int scale = contract.getCurrency().scale();

        BigDecimal perInstallment = financed.divide(BigDecimal.valueOf(term), scale, RoundingMode.HALF_EVEN);
        BigDecimal scheduled = perInstallment.multiply(BigDecimal.valueOf(term - 1L));
        BigDecimal lastInstallment = financed.subtract(scheduled);
        contract.setInstallmentAmount(perInstallment);

        RepaymentFrequency frequency = contract.getRepaymentFrequency();
        List<InstallmentSchedule> schedule = new ArrayList<>(term);
        for (int i = 1; i <= term; i++) {
            BigDecimal amount = (i == term) ? lastInstallment : perInstallment;
            InstallmentSchedule row = new InstallmentSchedule();
            row.setContract(contract);
            row.setInstallmentNumber(i);
            row.setAmount(amount);
            row.setAmountPaid(BigDecimal.ZERO);
            row.setStatus(InstallmentStatus.PENDING);
            row.setDueDate(addPeriods(firstDueDate, frequency, i));
            schedule.add(row);
        }
        return schedule;
    }

    private static Instant addPeriods(Instant start, RepaymentFrequency frequency, int periods) {
        LocalDate base = LocalDate.ofInstant(start, ZoneOffset.UTC);
        return switch (frequency) {
            case DAILY -> base.plusDays(periods).atStartOfDay(ZoneOffset.UTC).toInstant();
            case WEEKLY -> base.plusWeeks(periods).atStartOfDay(ZoneOffset.UTC).toInstant();
            case BIWEEKLY -> base.plusWeeks(2L * periods).atStartOfDay(ZoneOffset.UTC).toInstant();
            case MONTHLY -> base.plusMonths(periods).atStartOfDay(ZoneOffset.UTC).toInstant();
        };
    }
}
