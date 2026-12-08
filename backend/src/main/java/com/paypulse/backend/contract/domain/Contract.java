package com.paypulse.backend.contract.domain;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.common.persistence.BaseEntity;
import com.paypulse.backend.customer.domain.Customer;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.identity.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Device financing contract linking a customer, device and financing plan.
 */
@Entity
@Table(name = "contracts")
public class Contract extends BaseEntity {

    @Column(name = "contract_reference", nullable = false, unique = true)
    private String contractReference;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_id", nullable = false)
    private Device device;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "agent_id", nullable = false)
    private User agent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id")
    private FinancingPlan plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false)
    private CurrencyCode currency;

    @Column(name = "total_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice = BigDecimal.ZERO;

    @Column(name = "deposit_paid", nullable = false, precision = 12, scale = 2)
    private BigDecimal depositPaid = BigDecimal.ZERO;

    @Column(name = "principal_balance", nullable = false, precision = 12, scale = 2)
    private BigDecimal principalBalance = BigDecimal.ZERO;

    @Column(name = "installment_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal installmentAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "repayment_frequency", nullable = false)
    private RepaymentFrequency repaymentFrequency;

    @Column(name = "markup_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal markupAmount = BigDecimal.ZERO;

    @Column(name = "financed_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal financedAmount = BigDecimal.ZERO;

    @Column(name = "grace_period_hours", nullable = false)
    private Integer gracePeriodHours = 24;

    @Column(name = "max_extensions_used", nullable = false)
    private Integer maxExtensionsUsed = 0;

    @Column(name = "next_due_date")
    private Instant nextDueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ContractStatus status;

    @Column(name = "consent_signed_at")
    private Instant consentSignedAt;

    @Column(name = "consent_version")
    private String consentVersion;

    public Contract() {
    }

    public String getContractReference() {
        return contractReference;
    }

    public void setContractReference(String contractReference) {
        this.contractReference = contractReference;
    }

    public Device getDevice() {
        return device;
    }

    public void setDevice(Device device) {
        this.device = device;
    }

    public Customer getCustomer() {
        return customer;
    }

    public void setCustomer(Customer customer) {
        this.customer = customer;
    }

    public User getAgent() {
        return agent;
    }

    public void setAgent(User agent) {
        this.agent = agent;
    }

    public FinancingPlan getPlan() {
        return plan;
    }

    public void setPlan(FinancingPlan plan) {
        this.plan = plan;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public void setCurrency(CurrencyCode currency) {
        this.currency = currency;
    }

    public BigDecimal getTotalPrice() {
        return totalPrice;
    }

    public void setTotalPrice(BigDecimal totalPrice) {
        this.totalPrice = totalPrice;
    }

    public BigDecimal getDepositPaid() {
        return depositPaid;
    }

    public void setDepositPaid(BigDecimal depositPaid) {
        this.depositPaid = depositPaid;
    }

    public BigDecimal getPrincipalBalance() {
        return principalBalance;
    }

    public void setPrincipalBalance(BigDecimal principalBalance) {
        this.principalBalance = principalBalance;
    }

    public BigDecimal getInstallmentAmount() {
        return installmentAmount;
    }

    public void setInstallmentAmount(BigDecimal installmentAmount) {
        this.installmentAmount = installmentAmount;
    }

    public RepaymentFrequency getRepaymentFrequency() {
        return repaymentFrequency;
    }

    public void setRepaymentFrequency(RepaymentFrequency repaymentFrequency) {
        this.repaymentFrequency = repaymentFrequency;
    }

    public BigDecimal getMarkupAmount() {
        return markupAmount;
    }

    public void setMarkupAmount(BigDecimal markupAmount) {
        this.markupAmount = markupAmount;
    }

    public BigDecimal getFinancedAmount() {
        return financedAmount;
    }

    public void setFinancedAmount(BigDecimal financedAmount) {
        this.financedAmount = financedAmount;
    }

    public Integer getGracePeriodHours() {
        return gracePeriodHours;
    }

    public void setGracePeriodHours(Integer gracePeriodHours) {
        this.gracePeriodHours = gracePeriodHours;
    }

    public Integer getMaxExtensionsUsed() {
        return maxExtensionsUsed;
    }

    public void setMaxExtensionsUsed(Integer maxExtensionsUsed) {
        this.maxExtensionsUsed = maxExtensionsUsed;
    }

    public Instant getNextDueDate() {
        return nextDueDate;
    }

    public void setNextDueDate(Instant nextDueDate) {
        this.nextDueDate = nextDueDate;
    }

    public ContractStatus getStatus() {
        return status;
    }

    public void setStatus(ContractStatus status) {
        this.status = status;
    }

    public Instant getConsentSignedAt() {
        return consentSignedAt;
    }

    public void setConsentSignedAt(Instant consentSignedAt) {
        this.consentSignedAt = consentSignedAt;
    }

    public String getConsentVersion() {
        return consentVersion;
    }

    public void setConsentVersion(String consentVersion) {
        this.consentVersion = consentVersion;
    }
}
