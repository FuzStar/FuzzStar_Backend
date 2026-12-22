package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import org.springframework.stereotype.Component;

@Component
public class DisabledSmsGateway implements SmsVerificationGateway {
    @Override
    public String providerName() {
        return "DISABLED";
    }

    @Override
    public void sendCode(String phoneNumber, String otpCode) {
        throw new BusinessException(ErrorCode.FEATURE_DISABLED, "SMS verification provider is currently disabled");
    }
}
