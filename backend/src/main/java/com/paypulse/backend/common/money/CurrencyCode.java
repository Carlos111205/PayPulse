package com.paypulse.backend.common.money;

/**
 * Supported ledger currencies.
 *
 * <p>The internal enum value {@code ZIG} is preserved for historical/domain
 * reasons, but it maps to the ISO&nbsp;4217 code <b>ZWG</b> whenever we talk to
 * payment gateways or display an official currency code.
 */
public enum CurrencyCode {
    USD("USD", 2),
    ZIG("ZWG", 2);

    private final String isoCode;
    private final int scale;

    CurrencyCode(String isoCode, int scale) {
        this.isoCode = isoCode;
        this.scale = scale;
    }

    /** ISO 4217 code used at gateway/display boundaries (ZIG → ZWG). */
    public String isoCode() {
        return isoCode;
    }

    public int scale() {
        return scale;
    }

    public static CurrencyCode fromIso(String iso) {
        if (iso == null) {
            throw new IllegalArgumentException("currency code must not be null");
        }
        String v = iso.trim().toUpperCase();
        for (CurrencyCode c : values()) {
            if (c.name().equals(v) || c.isoCode.equals(v)) {
                return c;
            }
        }
        throw new IllegalArgumentException("Unsupported currency: " + iso);
    }
}
