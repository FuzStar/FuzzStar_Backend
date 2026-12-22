package com.fuzstar.backend.moderation.service;

/**
 * Pluggable content safety SPI (DFA local filter + future Aliyun/Tencent commercial APIs).
 */
public interface ContentSafetyGateway {
    SafetyCheckResult checkText(String text);

    record SafetyCheckResult(Decision decision, String reason) {
        public static SafetyCheckResult pass() {
            return new SafetyCheckResult(Decision.PASS, "");
        }
        public static SafetyCheckResult review(String reason) {
            return new SafetyCheckResult(Decision.REVIEW, reason);
        }
        public static SafetyCheckResult block(String reason) {
            return new SafetyCheckResult(Decision.BLOCK, reason);
        }
    }

    enum Decision {
        PASS, REVIEW, BLOCK
    }
}
