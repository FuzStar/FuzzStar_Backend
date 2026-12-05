package com.fuzzstar.backend.module.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.regex.Pattern;

@Service
public class UserService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{3,32}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");

    public static final int STATUS_ACTIVE = 0;
    public static final int STATUS_BANNED = 1;

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserMapper userMapper, PasswordEncoder passwordEncoder) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public UserEntity getById(long id) {
        return userMapper.selectById(id);
    }

    public UserEntity getByUsername(String username) {
        return userMapper.selectOne(Wrappers.<UserEntity>lambdaQuery()
                .eq(UserEntity::getUsername, username));
    }

    public UserEntity getByPhone(String phone) {
        return userMapper.selectOne(Wrappers.<UserEntity>lambdaQuery()
                .eq(UserEntity::getPhone, phone));
    }

    public UserEntity getByEmail(String email) {
        return userMapper.selectOne(Wrappers.<UserEntity>lambdaQuery()
                .eq(UserEntity::getEmail, email));
    }

    /** 按账号登录约定：优先用户名，其次手机号、邮箱 */
    public UserEntity getByAccount(String account) {
        if (account.contains("@")) {
            return getByEmail(account);
        }
        UserEntity user = getByUsername(account);
        return user != null ? user : getByPhone(account);
    }

    public UserEntity register(String username, String password,
                               String phone, String email, String nickname) {
        if (username == null || !USERNAME_PATTERN.matcher(username).matches()) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "用户名限 3~32 位，仅支持字母、数字、下划线和连字符");
        }
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new BizException(ErrorCode.PARAM_INVALID, "密码长度需在 8~64 位之间");
        }
        if (email != null && !EMAIL_PATTERN.matcher(email).matches()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "邮箱格式不正确");
        }
        if (!StringUtils.hasText(phone) && !StringUtils.hasText(email)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "至少绑定手机号或邮箱其一");
        }

        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setPhone(phone);
        user.setEmail(email);
        user.setNickname(StringUtils.hasText(nickname) ? nickname : username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus(STATUS_ACTIVE);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.ACCOUNT_EXISTS, "用户名或手机号、邮箱已被占用");
        }
        return user;
    }

    public record UserRow(long id, String username, String nickname, int status, String createdAt) {
    }

    /** 管理台用户列表：关键词匹配用户名/昵称，keyset 分页 */
    public List<UserRow> listUsers(String keyword, Integer status, long cursor, int limit) {
        String kw = keyword == null ? "" : keyword.strip();
        return userMapper.selectList(Wrappers.<UserEntity>lambdaQuery()
                        .eq(status != null, UserEntity::getStatus, status)
                        .lt(cursor > 0, UserEntity::getId, cursor)
                        .and(!kw.isEmpty(), w -> w.like(UserEntity::getUsername, kw)
                                .or().like(UserEntity::getNickname, kw))
                        .orderByDesc(UserEntity::getId)
                        .last("LIMIT " + limit))
                .stream()
                .map(u -> new UserRow(u.getId(), u.getUsername(), u.getNickname(),
                        u.getStatus() == null ? 0 : u.getStatus(),
                        u.getCreatedAt() == null ? null : u.getCreatedAt().toString()))
                .toList();
    }

    public void requireActive(UserEntity user) {
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "用户不存在");
        }
        if (user.getStatus() != null && user.getStatus() == STATUS_BANNED) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }
    }

    /** 更新账号状态：STATUS_ACTIVE / STATUS_BANNED，封禁链路（直封/举报处置/申诉）共用 */
    public void updateStatus(long userId, int status) {
        UserEntity user = getById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "用户不存在");
        }
        user.setStatus(status);
        userMapper.updateById(user);
    }
}
