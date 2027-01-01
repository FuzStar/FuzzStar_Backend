package com.fuzstar.backend.platform.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminOpsToolkitServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private SensitiveWordMapper sensitiveWordMapper;
    @InjectMocks
    private AdminOpsToolkitService service;

    @Test
    void user360_missingUser_returnsFoundFalse() {
        when(userMapper.selectById(99L)).thenReturn(null);

        assertThat(service.user360(99L)).containsEntry("found", false);
    }

    @Test
    void user360_existingUser_masksEmailAndIncludesSessionCount() {
        User u = new User();
        u.setId(10L);
        u.setUsername("fox");
        u.setEmail("alice@example.com");
        u.setStatus("ACTIVE");
        u.setRole("USER");
        when(userMapper.selectById(10L)).thenReturn(u);
        when(refreshTokenService.listActiveFamilies(10L)).thenReturn(List.of("fam-1", "fam-2"));
        when(auditLogService.listRecentForUser(10L, 5)).thenReturn(List.of());

        Map<String, Object> result = service.user360(10L);

        assertThat(result)
                .containsEntry("found", true)
                .containsEntry("userId", 10L)
                .containsEntry("activeSessionCount", 2);
        assertThat((String) result.get("emailMasked")).doesNotContain("alice@example.com");
    }

    @Test
    void dryRun_detectsCaseInsensitiveHits() {
        SensitiveWord w1 = new SensitiveWord();
        w1.setWord("BadWord");
        SensitiveWord w2 = new SensitiveWord();
        w2.setWord("Other");
        when(sensitiveWordMapper.selectList(any())).thenReturn(List.of(w1, w2));

        Map<String, Object> result = service.dryRun("hello badword here");

        assertThat(result)
                .containsEntry("matched", true)
                .containsEntry("checkedRuleCount", 2);
        @SuppressWarnings("unchecked")
        List<String> hits = (List<String>) result.get("hits");
        assertThat(hits).containsExactly("BadWord");
    }

    @Test
    void batchImport_invalidAction_throwsValidationFailed() {
        assertThatThrownBy(() -> service.batchImport(List.of("spam"), "DELETE"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void batchImport_deduplicatesCaseInsensitivelyAndSkipsBlanks() {
        Map<String, Object> result = service.batchImport(
                List.of("  Alpha ", "alpha", "", "   ", "Beta"), "block");

        assertThat(result).containsEntry("inserted", 2);
        verify(sensitiveWordMapper, times(2)).insert(any(SensitiveWord.class));
    }
}
