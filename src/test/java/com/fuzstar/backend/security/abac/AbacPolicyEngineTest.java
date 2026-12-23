package com.fuzstar.backend.security.abac;

import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AbacPolicyEngineTest {

    @Test
    void shouldEnforceBilateralBlockVisibilityAndRoles() {
        UserBlockMapper blockMapper = mock(UserBlockMapper.class);
        UserFollowMapper followMapper = mock(UserFollowMapper.class);
        AbacPolicyEngine engine = new AbacPolicyEngine(blockMapper, followMapper);

        // Owner & Admin can always view
        assertThat(engine.canView(1L, "USER", 1L, "PRIVATE", "PENDING")).isTrue();
        assertThat(engine.canView(2L, "ADMIN", 1L, "PRIVATE", "PENDING")).isTrue();

        // Pending content hidden from regular users
        assertThat(engine.canView(3L, "USER", 1L, "PUBLIC", "PENDING")).isFalse();

        // Bilateral block hides even public approved content
        when(blockMapper.isBlockedEitherWay(4L, 1L)).thenReturn(true);
        assertThat(engine.canView(4L, "USER", 1L, "PUBLIC", "APPROVED")).isFalse();

        // Followers only requires follow relationship
        when(blockMapper.isBlockedEitherWay(5L, 1L)).thenReturn(false);
        when(followMapper.isFollowing(5L, 1L)).thenReturn(false);
        assertThat(engine.canView(5L, "USER", 1L, "FOLLOWERS_ONLY", "APPROVED")).isFalse();

        when(followMapper.isFollowing(5L, 1L)).thenReturn(true);
        assertThat(engine.canView(5L, "USER", 1L, "FOLLOWERS_ONLY", "APPROVED")).isTrue();

        // Unknown/malformed visibility values must fail closed
        when(blockMapper.isBlockedEitherWay(6L, 1L)).thenReturn(false);
        assertThat(engine.canView(6L, "USER", 1L, "PRIVTE", "APPROVED")).isFalse();
        assertThat(engine.canView(6L, "USER", 1L, null, "APPROVED")).isFalse();
    }
}
