package com.paypulse.backend.customer.service;

import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.error.ValidationException;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Normalises and validates Zimbabwean national identity numbers.
 *
 * <p>Accepted input may be written with or without separators and in any case
 * (e.g. {@code 63-1234567A42}, {@code 631234567A 42}); it is normalised to the
 * canonical {@code DD-NNNNNNN-L-NN} form before being stored or hashed into the
 * blind index.
 */
public final class NationalIdNormalizer {

    private static final Pattern COMPACT = Pattern.compile("^(\\d{2})(\\d{6,7})([A-Z])(\\d{2})$");

    private NationalIdNormalizer() {
    }

    /**
     * @throws ValidationException if the value cannot be interpreted as a valid
     *                             Zimbabwean national ID
     */
    public static String normalize(String raw) {
        if (raw == null) {
            throw invalid("National ID must not be null");
        }
        String compact = raw.toUpperCase().replaceAll("[^0-9A-Z]", "");
        Matcher m = COMPACT.matcher(compact);
        if (!m.matches()) {
            throw invalid("National ID must look like DD-NNNNNNN-L-NN");
        }
        return m.group(1) + "-" + m.group(2) + "-" + m.group(3) + "-" + m.group(4);
    }

    public static boolean isValid(String raw) {
        if (raw == null) {
            return false;
        }
        return COMPACT.matcher(raw.toUpperCase().replaceAll("[^0-9A-Z]", "")).matches();
    }

    private static ValidationException invalid(String message) {
        return new ValidationException(ErrorCode.VALIDATION_ERROR.defaultTitle(),
                List.of(new ValidationException.FieldError("nationalIdNumber", message)));
    }
}
