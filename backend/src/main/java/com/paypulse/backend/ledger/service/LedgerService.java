package com.paypulse.backend.ledger.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.ledger.domain.LedgerAccount;
import com.paypulse.backend.ledger.domain.LedgerDirection;
import com.paypulse.backend.ledger.domain.LedgerEntry;
import com.paypulse.backend.ledger.repo.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only double-entry ledger writer and reader.
 *
 * <p>Every posting is validated to net to zero per currency before it is
 * written; an unbalanced posting is a programming error and is rejected. Amounts
 * are always {@link BigDecimal} ({@link Money}); never {@code double}.
 *
 * <p>Balances are reported as {@code debit − credit} for the requested account,
 * so RECEIVABLE and CASH (debit-normal assets) read as positive when owed/held,
 * while DEPOSIT and LATE_FEE (credit-normal) read negative and are negated by
 * their accessors.
 */
@Service
public class LedgerService {

    private final LedgerEntryRepository ledgerEntryRepository;

    public LedgerService(LedgerEntryRepository ledgerEntryRepository) {
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    /** A single leg of a posting. */
    public record Line(LedgerAccount account, LedgerDirection direction, Money amount) {
    }

    /**
     * Validate and persist a balanced posting.
     *
     * @throws ApiException {@link ErrorCode#BUSINESS_RULE_VIOLATION} if the legs
     *                      do not sum to zero, the currency is mixed, or an
     *                      amount is non-positive
     */
    @Transactional
    public void post(UUID contractId, CurrencyCode currency, String refType, UUID refId, List<Line> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "A ledger posting must have at least one leg");
        }
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        for (Line line : lines) {
            if (line.amount().currency() != currency) {
                throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                        "Ledger leg currency " + line.amount().currency() + " does not match posting currency " + currency);
            }
            if (!line.amount().isPositive()) {
                throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "Ledger leg amounts must be positive; "
                        + "use the direction to express sign");
            }
            if (line.direction() == LedgerDirection.DEBIT) {
                debit = debit.add(line.amount().amount());
            } else {
                credit = credit.add(line.amount().amount());
            }
        }
        if (debit.compareTo(credit) != 0) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                    "Unbalanced ledger posting: debit " + debit + " ≠ credit " + credit,
                    Map.of("debit", debit.toPlainString(), "credit", credit.toPlainString()));
        }
        for (Line line : lines) {
            LedgerEntry entry = new LedgerEntry();
            entry.setId(UUID.randomUUID());
            entry.setContractId(contractId);
            entry.setAccount(line.account());
            entry.setDirection(line.direction());
            entry.setAmount(line.amount().amount());
            entry.setCurrency(line.amount().currency());
            entry.setRefType(refType);
            entry.setRefId(refId);
            ledgerEntryRepository.save(entry);
        }
    }

    /** Opening disbursement: we paid for the device (cash out), the customer owes the financed amount. */
    @Transactional
    public void postFinancing(Contract contract) {
        CurrencyCode currency = contract.getCurrency();
        Money financed = Money.of(contract.getFinancedAmount(), currency);
        if (!financed.isPositive()) {
            return;
        }
        post(contract.getId(), currency, "OPENING", contract.getId(), List.of(
                new Line(LedgerAccount.RECEIVABLE, LedgerDirection.DEBIT, financed),
                new Line(LedgerAccount.CASH, LedgerDirection.CREDIT, financed)));
    }

    /** Deposit received in cash; held as a customer liability. */
    @Transactional
    public void postDeposit(Contract contract) {
        CurrencyCode currency = contract.getCurrency();
        Money deposit = Money.of(contract.getDepositPaid(), currency);
        if (!deposit.isPositive()) {
            return;
        }
        post(contract.getId(), currency, "DEPOSIT", contract.getId(), List.of(
                new Line(LedgerAccount.CASH, LedgerDirection.DEBIT, deposit),
                new Line(LedgerAccount.DEPOSIT, LedgerDirection.CREDIT, deposit)));
    }

    /** Payment received: cash in, receivable down. */
    @Transactional
    public void postPayment(Contract contract, UUID paymentId, Money amount) {
        if (!amount.isPositive()) {
            return;
        }
        post(contract.getId(), contract.getCurrency(), "PAYMENT", paymentId, List.of(
                new Line(LedgerAccount.CASH, LedgerDirection.DEBIT, amount),
                new Line(LedgerAccount.RECEIVABLE, LedgerDirection.CREDIT, amount)));
    }

    /** Late fee charged: receivable up, fee revenue up. */
    @Transactional
    public void postLateFee(Contract contract, UUID refId, Money fee) {
        if (!fee.isPositive()) {
            return;
        }
        post(contract.getId(), contract.getCurrency(), "LATE_FEE", refId, List.of(
                new Line(LedgerAccount.RECEIVABLE, LedgerDirection.DEBIT, fee),
                new Line(LedgerAccount.LATE_FEE, LedgerDirection.CREDIT, fee)));
    }

    @Transactional(readOnly = true)
    public BigDecimal signedBalance(UUID contractId, LedgerAccount account) {
        BigDecimal balance = ledgerEntryRepository.sumSignedAmountByContractAndAccount(contractId, account);
        return balance == null ? BigDecimal.ZERO : balance;
    }

    /** Amount still owed by the customer on this contract (debit-normal). */
    @Transactional(readOnly = true)
    public Money receivableOwed(Contract contract) {
        return Money.of(signedBalance(contract.getId(), LedgerAccount.RECEIVABLE), contract.getCurrency());
    }

    @Transactional(readOnly = true)
    public Money cashCollected(Contract contract) {
        return Money.of(signedBalance(contract.getId(), LedgerAccount.CASH), contract.getCurrency());
    }
}
