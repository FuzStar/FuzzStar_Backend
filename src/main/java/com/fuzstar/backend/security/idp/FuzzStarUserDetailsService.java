package com.fuzstar.backend.security.idp;

import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FuzzStarUserDetailsService implements UserDetailsService {

    private final UserMapper userMapper;

    public FuzzStarUserDetailsService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        User user = identifier.contains("@")
                ? userMapper.findByEmailActive(identifier)
                : userMapper.findByUsernameActive(identifier);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new UsernameNotFoundException("User not found: " + identifier);
        }
        return new org.springframework.security.core.userdetails.User(
                user.getUsername(),
                user.getPasswordHash() == null ? "" : user.getPasswordHash(),
                !"DELETED".equals(user.getStatus()),
                true,
                true,
                true,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole()))
        );
    }
}
