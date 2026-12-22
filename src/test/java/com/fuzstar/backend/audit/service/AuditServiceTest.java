package com.fuzstar.backend.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fuzstar.backend.audit.mapper.HashChainAuditLogMapper;
import com.fuzstar.backend.audit.model.AuditLog;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuditServiceTest {

    private AuditService service(HashChainAuditLogMapper mapper) {
        return new AuditService(mapper, new ObjectMapper(), new ClientIpResolver(new SecurityProperties()));
    }

    @Test
    void computeEntryHashShouldChangeWhenAnyFieldChanges() {
        String h1 = AuditService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":1}", "ip", "trace");
        String same = AuditService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":1}", "ip", "trace");
        String tampered = AuditService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":2}", "ip", "trace");
        assertThat(h1).hasSize(64).isEqualTo(same).isNotEqualTo(tampered);
    }

    @Test
    void recordShouldLinkToPreviousHashAndPersist() {
        HashChainAuditLogMapper mapper = mock(HashChainAuditLogMapper.class);
        AuditLog latest = new AuditLog();
        latest.setEntryHash("prev-hash");
        when(mapper.selectLatest()).thenReturn(latest);
        AuditService svc = service(mapper);
        svc.record(7L, "ARTWORK_CREATED", "ARTWORK", "99", Map.of("k", "v"));

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(mapper).lockAuditChain();
        verify(mapper).insert(cap.capture());
        AuditLog saved = cap.getValue();
        assertThat(saved.getPrevHash()).isEqualTo("prev-hash");
        assertThat(saved.getEntryHash()).hasSize(64);
        assertThat(saved.getEntryHash()).isEqualTo(AuditService.computeEntryHash(
                "prev-hash", 7L, "ARTWORK_CREATED", "ARTWORK", "99", saved.getDetails(),
                saved.getIpHash(), saved.getTraceId()));
        assertThat(saved.getDetails()).isEqualTo("{\"k\":\"v\"}");
    }

    @Test
    void verifyChainShouldPassForIntactChainAndDetectTampering() {
        AuditLog e1 = new AuditLog();
        e1.setId(1L); e1.setActorId(1L); e1.setAction("A"); e1.setTargetType("T"); e1.setTargetId("1");
        e1.setDetails("{}"); e1.setIpHash(""); e1.setTraceId("t1"); e1.setPrevHash("GENESIS");
        e1.setEntryHash(AuditService.computeEntryHash("GENESIS", 1L, "A", "T", "1", "{}", "", "t1"));

        AuditLog e2 = new AuditLog();
        e2.setId(2L); e2.setActorId(2L); e2.setAction("B"); e2.setTargetType("T"); e2.setTargetId("2");
        e2.setDetails("{}"); e2.setIpHash(""); e2.setTraceId("t2"); e2.setPrevHash(e1.getEntryHash());
        e2.setEntryHash(AuditService.computeEntryHash(e1.getEntryHash(), 2L, "B", "T", "2", "{}", "", "t2"));

        HashChainAuditLogMapper mapper = mock(HashChainAuditLogMapper.class);
        when(mapper.countAll()).thenReturn(2L);
        when(mapper.selectBatchOrdered(0L, 500)).thenReturn(List.of(e1, e2));
        Map<String, Object> ok = service(mapper).verifyChain();
        assertThat(ok.get("valid")).isEqualTo(true);
        assertThat(ok.get("checked")).isEqualTo(2L);
        assertThat(ok.get("lastHash")).isEqualTo(e2.getEntryHash());

        e2.setDetails("{\"tampered\":true}");
        Map<String, Object> bad = service(mapper).verifyChain();
        assertThat(bad.get("valid")).isEqualTo(false);
        assertThat(bad.get("firstBrokenId")).isEqualTo(2L);
    }

    @Test
    void verifyChainSkipsLegacyRowsWithoutHash() {
        AuditLog legacy = new AuditLog();
        legacy.setId(1L); legacy.setAction("OLD"); legacy.setTargetType("T"); legacy.setTargetId("1");
        legacy.setDetails("{}"); legacy.setEntryHash("");

        AuditLog hashed = new AuditLog();
        hashed.setId(2L); hashed.setActorId(1L); hashed.setAction("NEW"); hashed.setTargetType("T"); hashed.setTargetId("2");
        hashed.setDetails("{}"); hashed.setIpHash(""); hashed.setTraceId("t1"); hashed.setPrevHash("GENESIS");
        hashed.setEntryHash(AuditService.computeEntryHash("GENESIS", 1L, "NEW", "T", "2", "{}", "", "t1"));

        HashChainAuditLogMapper mapper = mock(HashChainAuditLogMapper.class);
        when(mapper.countAll()).thenReturn(2L);
        when(mapper.selectBatchOrdered(0L, 500)).thenReturn(List.of(legacy, hashed));
        Map<String, Object> result = service(mapper).verifyChain();
        assertThat(result.get("valid")).isEqualTo(true);
        assertThat(result.get("checked")).isEqualTo(1L);
    }
}
