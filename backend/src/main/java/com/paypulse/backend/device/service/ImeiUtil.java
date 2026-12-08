package com.paypulse.backend.device.service;

/**
 * IMEI validation and normalisation.
 *
 * <p>A 15-digit IMEI is the concatenation of a 14-digit body and a Luhn
 * check digit. We validate the Luhn checksum before accepting an IMEI into the
 * system so that transposed digits are caught at the point of capture rather
 * than becoming a device the network will never see.
 */
public final class ImeiUtil {

    private ImeiUtil() {
    }

    /** Strip non-digits and validate length + Luhn. */
    public static boolean isValid(String raw) {
        if (raw == null) {
            return false;
        }
        String digits = raw.replaceAll("\\D", "");
        return digits.length() == 15 && luhn(digits);
    }

    /**
     * Normalise to a bare 15-digit string.
     *
     * @throws IllegalArgumentException if the value is not a valid IMEI
     */
    public static String normalize(String raw) {
        if (!isValid(raw)) {
            throw new IllegalArgumentException("IMEI must be a 15-digit Luhn-valid value");
        }
        return raw.replaceAll("\\D", "");
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleDigit) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }
}
