package com.fuzstar.backend.features;

import com.fuzstar.backend.fursona.controller.FursuitLogController;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitLogMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.fursona.model.FursuitLog;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.world.controller.WorldController;
import com.fuzstar.backend.world.mapper.WorldFursonaMapper;
import com.fuzstar.backend.world.mapper.WorldMapper;
import com.fuzstar.backend.world.model.World;
import com.fuzstar.backend.world.model.WorldFursona;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AlbumWorldAndFursuitLogTest {

    @Test
    void worldCrossOwnerInviteShouldBePendingAndNotifyOwner() {
        WorldMapper worldMapper = mock(WorldMapper.class);
        WorldFursonaMapper wfMapper = mock(WorldFursonaMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        NotificationService notif = mock(NotificationService.class);
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(any())).thenAnswer(i -> i.getArgument(0));

        World w = new World();
        w.setId(1L);
        w.setOwnerUserId(10L);
        w.setName("StarRealm");
        when(worldMapper.selectById(1L)).thenReturn(w);

        Fursona f = new Fursona();
        f.setId(2L);
        f.setOwnerUserId(20L);
        f.setName("Luna");
        when(fursonaMapper.selectById(2L)).thenReturn(f);

        com.fuzstar.backend.world.service.WorldService service =
                new com.fuzstar.backend.world.service.WorldService(worldMapper, wfMapper, fursonaMapper,
                        mock(AbacPolicyEngine.class), safety, notif);
        WorldController controller = new WorldController(service);

        AuthPrincipal actor = new AuthPrincipal(10L, "owner", "USER", 1, "jti");
        WorldFursona wf = controller.addFursona(1L, new WorldController.AddFursonaRequest(2L, "Mage"), actor).data();
        assertThat(wf.getStatus()).isEqualTo("PENDING");
        verify(notif).notifyUser(eq(20L), eq(10L), eq("WORLD_INVITE"), eq("WORLD_FURSONA"), any(), any());
    }

    @Test
    void fursuitLogShouldDefaultToPrivateCareType() {
        FursuitMapper suitMapper = mock(FursuitMapper.class);
        FursuitLogMapper logMapper = mock(FursuitLogMapper.class);
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(any())).thenAnswer(i -> i.getArgument(0));
        when(safety.sanitizeMarkdownText(any())).thenAnswer(i -> i.getArgument(0));

        Fursuit s = new Fursuit();
        s.setId(5L);
        s.setOwnerUserId(10L);
        when(suitMapper.selectById(5L)).thenReturn(s);

        com.fuzstar.backend.fursona.service.FursuitLogService logService =
                new com.fuzstar.backend.fursona.service.FursuitLogService(
                        suitMapper, logMapper, mock(AbacPolicyEngine.class), safety,
                        new com.fuzstar.backend.common.time.AppTimeService(null));
        FursuitLogController controller = new FursuitLogController(logService);
        AuthPrincipal owner = new AuthPrincipal(10L, "suiter", "USER", 1, "jti");
        FursuitLog log = controller.addLog(5L, new FursuitLogController.CreateLogRequest(null, "Wash", "Cleaned head", null, null), owner).data();
        assertThat(log.getLogType()).isEqualTo("CARE_PRIVATE");
        verify(logMapper).insert(any(FursuitLog.class));
    }
}
