package com.fuzstar.backend.compliance.age;

/**
 * Pluggable SPI for age assurance / verification.
 * Implementations MUST NOT store plaintext national ID numbers.
 */
public interface AgeVerificationGateway {
    String providerName();

    AgeVerificationResult evaluate(int birthYear, int birthMonth, String proofToken, int minAgeYears, int adultAgeYears);

    record AgeVerificationResult(boolean allowedToRegister, String ageTier, String proofHash) {}
}
