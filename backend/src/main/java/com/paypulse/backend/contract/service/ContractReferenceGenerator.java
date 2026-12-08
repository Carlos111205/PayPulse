package com.paypulse.backend.contract.service;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.repo.ContractRepository;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates human-readable contract references of the form {@code PP-XXXXXX},
 * using a 6-character alphabet that omits visually ambiguous characters
 * (0/O, 1/I/L) so a reference can be read aloud or transcribed from paper
 * without error.
 */
@Component
public class ContractReferenceGenerator {

    /** Crockford-like unambiguous alphabet: digits 2-9 plus letters minus I, L, O. */
    private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final int LENGTH = 6;
    private static final int MAX_ATTEMPTS = 25;

    private final SecureRandom random = new SecureRandom();
    private final ContractRepository contractRepository;

    public ContractReferenceGenerator(ContractRepository contractRepository) {
        this.contractRepository = contractRepository;
    }

    public String next() {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String reference = "PP-" + randomSuffix();
            if (contractRepository.findByContractReference(reference).isEmpty()) {
                return reference;
            }
        }
        throw new ApiException(ErrorCode.CONFLICT, "Could not allocate a unique contract reference");
    }

    private String randomSuffix() {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
