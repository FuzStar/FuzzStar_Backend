package com.fuzzstar.backend.module.auth.service;

import com.fuzzstar.backend.module.auth.entity.UserEntity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 供 OAuth2 授权服务器表单登录使用（OIDC 授权码流程的浏览器环节）。
 */
@Service
public class DbUserDetailsService implements UserDetailsService {

    private final UserService userService;

    public DbUserDetailsService(UserService userService) {
        this.userService = userService;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        UserEntity user = userService.getByUsername(username);
        if (user == null || user.getPasswordHash() == null) {
            throw new UsernameNotFoundException("账号不存在");
        }
        userService.requireActive(user);
        return User.withUsername(user.getUsername())
                .password(user.getPasswordHash())
                .authorities("ROLE_USER")
                .build();
    }
}
