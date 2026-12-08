package com.paypulse.backend.contract.domain;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * Reusable financing term template. Terms are versioned through the inherited
 * {@code version} column.
 */
@Entity
@Table(name = "financing_plans")
public class FinancingPlan extends BaseEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "deposit_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal depositPercent = BigDecimal.ZERO;

    @Column(name = "markup_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal markupPercent = BigDecimal.ZERO;

    @Column(name = "term_installments", nullable = false)
    private Integer termInstallments;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false)
    private RepaymentFrequency frequency;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false)
    private CurrencyCode currency;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    public FinancingPlan() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BigDecimal getDepositPercent() {
        return depositPercent;
    }

    public void setDepositPercent(BigDecimal depositPercent) {
        this.depositPercent = depositPercent;
    }

    public BigDecimal getMarkupPercent() {
        return markupPercent;
    }

    public void setMarkupPercent(BigDecimal markupPercent) {
        this.markupPercent = markupPercent;
    }

    public Integer getTermInstallments() {
        return termInstallments;
    }

    public void setTermInstallments(Integer termInstallments) {
        this.termInstallments = termInstallments;
    }

    public RepaymentFrequency getFrequency() {
        return frequency;
    }

    public void setFrequency(RepaymentFrequency frequency) {
        this.frequency = frequency;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public void setCurrency(CurrencyCode currency) {
        this.currency = currency;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
