package com.fuzstar.backend.common.api;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "Invalid request"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "Invalid or expired token"),
    TOKEN_REUSE_DETECTED(HttpStatus.UNAUTHORIZED, "Refresh token reuse detected; session family revoked"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials"),
    OTP_INVALID(HttpStatus.BAD_REQUEST, "Invalid or expired verification code"),
    OTP_COOLDOWN(HttpStatus.TOO_MANY_REQUESTS, "Verification code requested too frequently"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Access denied"),
    STEP_UP_REQUIRED(HttpStatus.FORBIDDEN, "Recent step-up authentication is required"),
    READ_ONLY_MODE(HttpStatus.SERVICE_UNAVAILABLE, "System is currently in read-only mode"),
    RECONSENT_REQUIRED(HttpStatus.FORBIDDEN, "Updated legal consent is required"),
    AGE_RESTRICTED(HttpStatus.FORBIDDEN, "Operation restricted by minor protection policy"),
    DUAL_APPROVAL_REQUIRED(HttpStatus.ACCEPTED, "Dual-admin approval is required for this action"),
    FEATURE_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "This feature is currently disabled"),
    FEATURE_RESTRICTED(HttpStatus.FORBIDDEN, "This feature is restricted for your account"),
    ACCOUNT_BANNED(HttpStatus.FORBIDDEN, "Account is banned"),
    ACCOUNT_MUTED(HttpStatus.FORBIDDEN, "Account is currently muted"),
    ACCOUNT_PENDING_DELETION(HttpStatus.FORBIDDEN, "Account is in deletion cooling-off period"),
    ACCOUNT_DELETED(HttpStatus.FORBIDDEN, "Account has been deleted"),
    ACCOUNT_MEMORIALIZED(HttpStatus.FORBIDDEN, "Account has been memorialized"),
    PENALTY_IRREVOCABLE(HttpStatus.FORBIDDEN, "This penalty is irrevocable"),
    PENALTY_METHOD_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "Unban method not allowed for this penalty"),
    DISCLAIMER_NOT_ACCEPTED(HttpStatus.BAD_REQUEST, "Current disclaimer version must be accepted"),
    INVITE_CODE_REQUIRED(HttpStatus.BAD_REQUEST, "Invite code is required"),
    INVITE_CODE_INVALID(HttpStatus.BAD_REQUEST, "Invite code is invalid or exhausted"),
    HUMAN_DECLARATION_REQUIRED(HttpStatus.BAD_REQUEST, "Human-created (non-AI) declaration is required"),
    CONTENT_BLOCKED(HttpStatus.UNPROCESSABLE_CONTENT, "Content rejected by safety policy"),
    UNSUPPORTED_MEDIA(HttpStatus.BAD_REQUEST, "Unsupported or invalid image format"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    CONFLICT(HttpStatus.CONFLICT, "Resource conflict"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
