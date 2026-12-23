package com.fuzstar.backend.compliance.age;

import com.fuzstar.backend.common.util.HashUtils;
import org.springframework.stereotype.Component;

import java.time.YearMonth;

/**
 * Default zero-PII age assurance implementation based on locked birth year/month declaration.
 */
@Component
public class SelfDeclaredAgeGateway implements AgeVerificationGateway {

    @Override
    public String providerName() {
        return "SELF_DECLARED";
    }

    @Override
    public AgeVerificationResult evaluate(int birthYear, int birthMonth, String proofToken, int minAgeYears, int adultAgeYears) {
        YearMonth now = YearMonth.now();
        YearMonth dob = YearMonth.of(birthYear, birthMonth);
        int months = (now.getYear() - dob.getYear()) * 12 + (now.getMonthValue() - dob.getMonthValue());
        int years = months / 12;
        if (years < minAgeYears) {
            return new AgeVerificationResult(false, "BLOCKED_UNDERAGE", "");
        }
        String tier = years >= adultAgeYears ? "ADULT" : "MINOR";
        String proofHash = HashUtils.sha256Hex("self:" + birthYear + "-" + birthMonth);
        return new AgeVerificationResult(true, tier, proofHash);
    }
}
