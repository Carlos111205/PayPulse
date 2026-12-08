package com.paypulse.backend.common.money;

/** Thrown when arithmetic is attempted between two different currencies. */
public class CurrencyMismatchException extends RuntimeException {

    public CurrencyMismatchException(CurrencyCode left, CurrencyCode right) {
        super("Cannot combine " + left.isoCode() + " and " + right.isoCode()
                + " — convert explicitly through an exchange rate first");
    }
}
