package com.paypulse.backend.common.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "Money is sacred": every guarantee the ledger relies on is pinned down here —
 * exact decimal arithmetic, HALF_EVEN normalisation, and refusal of
 * cross-currency arithmetic.
 */
class MoneyTest {

    @Test
    void buildsFromStringAndNormalisesToCurrencyScale() {
        Money m = Money.of("10.5", CurrencyCode.USD);
        assertThat(m.amount()).isEqualByComparingTo("10.50");
        assertThat(m.currency()).isEqualTo(CurrencyCode.USD);
    }

    @Test
    void roundsHalfEvenAtTheCurrencyScale() {
        // 0.005 -> 0.00 (banker's rounding, rounds to even), 0.015 -> 0.02
        assertThat(Money.of("0.005", CurrencyCode.USD).amount()).isEqualByComparingTo("0.00");
        assertThat(Money.of("0.015", CurrencyCode.USD).amount()).isEqualByComparingTo("0.02");
        assertThat(Money.of("2.675", CurrencyCode.USD).amount()).isEqualByComparingTo("2.68");
    }

    @Test
    void addsAndSubtractsWithinTheSameCurrency() {
        Money a = Money.of("100.00", CurrencyCode.USD);
        Money b = Money.of("33.33", CurrencyCode.USD);
        assertThat(a.plus(b).amount()).isEqualByComparingTo("133.33");
        assertThat(a.minus(b).amount()).isEqualByComparingTo("66.67");
    }

    @Test
    void refusesCrossCurrencyArithmetic() {
        Money usd = Money.of("10.00", CurrencyCode.USD);
        Money zig = Money.of("10.00", CurrencyCode.ZIG);
        assertThatThrownBy(() -> usd.plus(zig)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> usd.minus(zig)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> usd.compareTo(zig)).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void multipliesByDimensionlessFactor() {
        assertThat(Money.of("100.00", CurrencyCode.USD).times(new BigDecimal("1.15")).amount())
                .isEqualByComparingTo("115.00");
        assertThat(Money.of("100.00", CurrencyCode.USD).times(3L).amount())
                .isEqualByComparingTo("300.00");
    }

    @Test
    void convertsOnlyThroughAnExplicitRate() {
        Money usd = Money.of("10.00", CurrencyCode.USD);
        Money zig = usd.convert(CurrencyCode.ZIG, new BigDecimal("27.50000000"));
        assertThat(zig.currency()).isEqualTo(CurrencyCode.ZIG);
        assertThat(zig.amount()).isEqualByComparingTo("275.00");
        // Converting to the same currency returns the same value unchanged.
        assertThat(usd.convert(CurrencyCode.USD, BigDecimal.ONE)).isSameAs(usd);
    }

    @Test
    void comparesMinMaxAndSigns() {
        Money small = Money.of("5.00", CurrencyCode.USD);
        Money big = Money.of("10.00", CurrencyCode.USD);
        assertThat(small.min(big)).isEqualTo(small);
        assertThat(small.max(big)).isEqualTo(big);
        assertThat(small.isPositive()).isTrue();
        assertThat(small.negate().isNegative()).isTrue();
        assertThat(Money.zero(CurrencyCode.USD).isZero()).isTrue();
    }

    @Test
    void zigMapsToIso4217Zwg() {
        assertThat(CurrencyCode.ZIG.isoCode()).isEqualTo("ZWG");
        assertThat(CurrencyCode.fromIso("ZWG")).isEqualTo(CurrencyCode.ZIG);
        assertThat(CurrencyCode.fromIso("zig")).isEqualTo(CurrencyCode.ZIG);
    }

    @Test
    void toStringShowsIsoCode() {
        assertThat(Money.of("12.30", CurrencyCode.ZIG).toString()).isEqualTo("ZWG 12.30");
    }
}
