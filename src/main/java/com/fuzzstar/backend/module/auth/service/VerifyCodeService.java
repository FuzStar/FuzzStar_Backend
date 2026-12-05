package com.fuzzstar.backend.module.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.mail.EmailSender;
import com.fuzzstar.backend.common.properties.FuzzstarProperties;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.common.sms.SmsSender;
import com.fuzzstar.backend.module.auth.entity.VerifyCodeEntity;
import com.fuzzstar.backend.module.auth.mapper.VerifyCodeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 验证码发送与校验。验证码只存哈希，校验次数超限即作废。
 */
@Service
public class VerifyCodeService {

    private static final Logger log = LoggerFactory.getLogger(VerifyCodeService.class);

    public enum Scene {
        REGISTER, LOGIN;

        static Scene parse(String value) {
            try {
                return Scene.valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new BizException(ErrorCode.PARAM_INVALID, "不支持的验证码场景");
            }
        }
    }

    private final VerifyCodeMapper verifyCodeMapper;
    private final MemoryRateLimiter rateLimiter;
    private final SmsSender smsSender;
    private final EmailSender emailSender;
    private final FuzzstarProperties props;
    private final SecureRandom random = new SecureRandom();

    public VerifyCodeService(VerifyCodeMapper verifyCodeMapper, MemoryRateLimiter rateLimiter,
                             SmsSender smsSender, EmailSender emailSender, FuzzstarProperties props) {
        this.verifyCodeMapper = verifyCodeMapper;
        this.rateLimiter = rateLimiter;
        this.smsSender = smsSender;
        this.emailSender = emailSender;
        this.props = props;
    }

    public void sendSmsCode(String phone, String scene) {
        Scene s = Scene.parse(scene);
        FuzzstarProperties.Security conf = requireConf();
        if (!rateLimiter.tryAcquire("code:cd:sms:" + phone + ":" + s,
                conf.codeResendInterval(), 1)) {
            throw new BizException(ErrorCode.CODE_SEND_TOO_FREQUENT);
        }
        if (!rateLimiter.tryAcquire("code:day:sms:" + phone,
                Duration.ofDays(1), conf.codeSendPerDay())) {
            throw new BizException(ErrorCode.CODE_SEND_TOO_FREQUENT, "今日发送次数已达上限");
        }
        String code = generateCode();
        upsert(phone, s, code);
        long minutes = Math.max(1, conf.codeTtl().toMinutes());
        smsSender.send(phone, "您的验证码是" + code + "，" + minutes + "分钟内有效，请勿泄露。");
        log.info("短信验证码已提交 scene={} target={}", s, phone);
    }

    public void sendEmailCode(String email, String scene) {
        Scene s = Scene.parse(scene);
        FuzzstarProperties.Security conf = requireConf();
        if (!rateLimiter.tryAcquire("code:cd:mail:" + email + ":" + s,
                conf.codeResendInterval(), 1)) {
            throw new BizException(ErrorCode.CODE_SEND_TOO_FREQUENT);
        }
        if (!rateLimiter.tryAcquire("code:day:mail:" + email,
                Duration.ofDays(1), conf.codeSendPerDay())) {
            throw new BizException(ErrorCode.CODE_SEND_TOO_FREQUENT, "今日发送次数已达上限");
        }
        String code = generateCode();
        upsert(email, s, code);
        long minutes = Math.max(1, conf.codeTtl().toMinutes());
        emailSender.send(email, "星绒社区验证码",
                "您的验证码是 " + code + "，" + minutes + " 分钟内有效。若非本人操作请忽略本邮件。");
        log.info("邮件验证码已提交 scene={} target={}", s, email);
    }

    /**
     * 校验并消费验证码，失败抛业务异常。
     */
    public void verify(String target, Scene scene, String code) {
        FuzzstarProperties.Security conf = requireConf();
        VerifyCodeEntity row = verifyCodeMapper.selectOne(Wrappers.<VerifyCodeEntity>lambdaQuery()
                .eq(VerifyCodeEntity::getTarget, target)
                .eq(VerifyCodeEntity::getScene, scene.name()));
        if (row == null || !StringUtilsHasText(code)) {
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        if (LocalDateTime.now().isAfter(row.getExpiresAt())) {
            verifyCodeMapper.deleteById(row.getId());
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        if (row.getAttempts() >= conf.codeMaxAttempts()) {
            verifyCodeMapper.deleteById(row.getId());
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        if (!sha256Hex(code).equals(row.getCodeHash())) {
            row.setAttempts(row.getAttempts() + 1);
            verifyCodeMapper.updateById(row);
            throw new BizException(ErrorCode.CODE_INVALID);
        }
        verifyCodeMapper.deleteById(row.getId());
    }

    private void upsert(String target, Scene scene, String code) {
        FuzzstarProperties.Security conf = requireConf();
        VerifyCodeEntity row = verifyCodeMapper.selectOne(Wrappers.<VerifyCodeEntity>lambdaQuery()
                .eq(VerifyCodeEntity::getTarget, target)
                .eq(VerifyCodeEntity::getScene, scene.name()));
        LocalDateTime expiresAt = LocalDateTime.now().plus(conf.codeTtl());
        if (row == null) {
            row = new VerifyCodeEntity();
            row.setTarget(target);
            row.setScene(scene.name());
            row.setCodeHash(sha256Hex(code));
            row.setAttempts(0);
            row.setExpiresAt(expiresAt);
            verifyCodeMapper.insert(row);
        } else {
            row.setCodeHash(sha256Hex(code));
            row.setAttempts(0);
            row.setExpiresAt(expiresAt);
            verifyCodeMapper.updateById(row);
        }
    }

    private String generateCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    private FuzzstarProperties.Security requireConf() {
        FuzzstarProperties.Security conf = props.security();
        if (conf == null || conf.codeTtl() == null || conf.codeResendInterval() == null
                || conf.codeSendPerDay() == null || conf.codeMaxAttempts() == null) {
            throw new IllegalStateException("fuzstar.security 验证码配置缺失");
        }
        return conf;
    }

    private static boolean StringUtilsHasText(String s) {
        return s != null && !s.isBlank();
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
