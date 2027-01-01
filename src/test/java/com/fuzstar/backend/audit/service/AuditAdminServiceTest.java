package com.fuzstar.backend.audit.service;

import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditAdminServiceTest {

    @Mock
    private AuditLogService auditLogService;
    @Mock
    private AuditLogMapper auditLogMapper;
    @InjectMocks
    private AuditAdminService service;

    @Test
    void verify_delegatesToAuditLogServiceVerifyChain() {
        Map<String, Object> expected = Map.of("valid", true, "checked", 10);
        when(auditLogService.verifyChain()).thenReturn(expected);

        assertThat(service.verify()).isEqualTo(expected);
        verify(auditLogService).verifyChain();
    }

    @Test
    void exportJsonl_writesHeaderLineAndEachAuditRow() {
        when(auditLogService.verifyChain()).thenReturn(Map.of("valid", true));
        AuditLog row = new AuditLog();
        row.setId(42L);
        row.setAction("MAP_CARD_TAKEDOWN");
        when(auditLogMapper.selectList(any())).thenReturn(List.of(row));

        String jsonl = service.exportJsonl(50);
        String[] lines = jsonl.trim().split("\n");

        assertThat(lines).hasSize(2);
        assertThat(lines[0]).contains("fuzzstar-audit-export-v1").contains("\"valid\":true");
        assertThat(lines[1]).contains("MAP_CARD_TAKEDOWN").contains("42");
    }
}
