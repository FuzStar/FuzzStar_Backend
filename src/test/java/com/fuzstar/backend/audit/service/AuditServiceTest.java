package com.fuzstar.backend.audit.service;

import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuditServiceTest {

    private AuditLogService service(AuditLogMapper mapper) {
        return new AuditLogService(mapper, JsonMapper.builder().build(), new ClientIpResolver(new SecurityProperties()));
    }

    @Test
    void computeEntryHashShouldChangeWhenAnyFieldChanges() {
        String h1 = AuditLogService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":1}", "ip", "trace");
        String same = AuditLogService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":1}", "ip", "trace");
        String tampered = AuditLogService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1",
                "{\"a\":2}", "ip", "trace");
        assertThat(h1).hasSize(64).isEqualTo(same).isNotEqualTo(tampered);
    }

    @Test
    void recordShouldLinkToPreviousHashAndCanonicalizeJson() {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        AuditLog latest = new AuditLog();
        latest.setEntryHash("prev-hash");
        when(mapper.selectLatest()).thenReturn(latest);
        AuditLogService svc = service(mapper);

        Map<String, Object> unsorted = new LinkedHashMap<>();
        unsorted.put("z", 1);
        unsorted.put("a", "v");
        svc.record(7L, "ARTWORK_CREATED", "ARTWORK", "99", unsorted);

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(mapper).lockAuditChain();
        verify(mapper).insert(cap.capture());
        AuditLog saved = cap.getValue();
        assertThat(saved.getPrevHash()).isEqualTo("prev-hash");
        assertThat(saved.getEntryHash()).hasSize(64);
        assertThat(saved.getDetails()).isEqualTo("{\"a\":\"v\",\"z\":1}");
        assertThat(saved.getEntryHash()).isEqualTo(AuditLogService.computeEntryHash(
                "prev-hash", 7L, "ARTWORK_CREATED", "ARTWORK", "99", saved.getDetails(),
                saved.getIpHash(), saved.getTraceId()));
    }

    @Test
    void verifyChainShouldBeInvariantToJsonbWhitespaceAndKeyOrder() {
        AuditLog e1 = new AuditLog();
        e1.setId(1L); e1.setActorId(1L); e1.setAction("A"); e1.setTargetType("T"); e1.setTargetId("1");
        e1.setDetails("{\"a\":1,\"b\":2}"); e1.setIpHash(""); e1.setTraceId("t1"); e1.setPrevHash("GENESIS");
        e1.setEntryHash(AuditLogService.computeEntryHash("GENESIS", 1L, "A", "T", "1", "{\"a\":1,\"b\":2}", "", "t1"));

        // Simulate PostgreSQL JSONB reformatting (spaces + reversed key order)
        e1.setDetails("{ \"b\": 2, \"a\": 1 }");

        AuditLog e2 = new AuditLog();
        e2.setId(2L); e2.setActorId(2L); e2.setAction("B"); e2.setTargetType("T"); e2.setTargetId("2");
        e2.setDetails("{}"); e2.setIpHash(""); e2.setTraceId("t2"); e2.setPrevHash(e1.getEntryHash());
        e2.setEntryHash(AuditLogService.computeEntryHash(e1.getEntryHash(), 2L, "B", "T", "2", "{}", "", "t2"));

        AuditLogMapper mapper = mock(AuditLogMapper.class);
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
        hashed.setEntryHash(AuditLogService.computeEntryHash("GENESIS", 1L, "NEW", "T", "2", "{}", "", "t1"));

        AuditLogMapper mapper = mock(AuditLogMapper.class);
        when(mapper.countAll()).thenReturn(2L);
        when(mapper.selectBatchOrdered(0L, 500)).thenReturn(List.of(legacy, hashed));
        Map<String, Object> result = service(mapper).verifyChain();
        assertThat(result.get("valid")).isEqualTo(true);
        assertThat(result.get("checked")).isEqualTo(1L);
    }
}
