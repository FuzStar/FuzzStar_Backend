package com.fuzstar.backend.security.auth;

import java.util.List;

public record AuthPrincipal(
        Long userId,
        String username,
        String role,
        int securityVersion,
        String jti
) {
    public List<String> authorities() {
        return List.of("ROLE_" + role);
    }
}
