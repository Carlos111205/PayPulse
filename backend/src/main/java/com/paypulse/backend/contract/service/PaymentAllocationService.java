package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.CurrencyMismatchException;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.InstallmentSchedule;
import com.paypulse.backend.contract.domain.InstallmentStatus;
import com.paypulse.backend.contract.repo.InstallmentScheduleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Allocates a payment across a contract's installment schedule using the
 * waterfall: oldest unpaid (overdue) first, then the current installment, then
 * future installments as prepayment. Any amount left over after every
 * installment is settled becomes a prepayment credit (the ledger records it as a
 * credit to RECEIVABLE, driving the account negative = customer in credit).
 *
 * <p>All arithmetic is {@link Money}/{@link BigDecimal}; the contract currency is
 * enforced and a cross-currency payment is refused outright.
 */
@Service
public class PaymentAllocationService {

    private final InstallmentScheduleRepository installmentScheduleRepository;

    public PaymentAllocationService(InstallmentScheduleRepository installmentScheduleRepository) {
        this.installmentScheduleRepository = installmentScheduleRepository;
    }

    /** Outcome of an allocation: how much was applied, any credit, and the new schedule position. */
    public record AllocationResult(Money allocated, Money credit, boolean fullyPaid, Instant nextDueDate) {
    }

    /**
     * Apply {@code payment} to {@code contract}'s schedule (mutating installments
     * and the contract's derived fields). The caller owns the transaction.
     */
    @Transactional
    public AllocationResult allocate(Contract contract, Money payment) {
        if (payment.currency() != contract.getCurrency()) {
            throw new CurrencyMismatchException(payment.currency(), contract.getCurrency());
        }
        if (!payment.isPositive()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Payment amount must be positive");
        }

        List<InstallmentSchedule> installments =
                installmentScheduleRepository.findByContractIdOrderByInstallmentNumberAsc(contract.getId());

        BigDecimal remaining = payment.amount();
        BigDecimal allocated = BigDecimal.ZERO;

        for (InstallmentSchedule installment : installments) {
            if (remaining.signum() <= 0) {
                break;
            }
            BigDecimal due = installment.getAmount().subtract(installment.getAmountPaid());
            if (due.signum() <= 0) {
                continue;
            }
            BigDecimal applied = remaining.min(due);
            installment.setAmountPaid(installment.getAmountPaid().add(applied));
            installment.setStatus(installment.getAmountPaid().compareTo(installment.getAmount()) >= 0
                    ? InstallmentStatus.PAID
                    : InstallmentStatus.PARTIAL);
            installmentScheduleRepository.save(installment);
            remaining = remaining.subtract(applied);
            allocated = allocated.add(applied);
        }

        BigDecimal unpaidTotal = BigDecimal.ZERO;
        Instant nextDueDate = null;
        boolean fullyPaid = true;
        for (InstallmentSchedule installment : installments) {
            BigDecimal unpaid = installment.getAmount().subtract(installment.getAmountPaid());
            if (unpaid.signum() > 0) {
                fullyPaid = false;
                unpaidTotal = unpaidTotal.add(unpaid);
                if (nextDueDate == null) {
                    nextDueDate = installment.getDueDate();
                }
            }
        }

        contract.setPrincipalBalance(unpaidTotal);
        contract.setNextDueDate(nextDueDate);

        return new AllocationResult(
                Money.of(allocated, contract.getCurrency()),
                Money.of(remaining, contract.getCurrency()),
                fullyPaid,
                nextDueDate);
    }
}
