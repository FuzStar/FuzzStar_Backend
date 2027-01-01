package com.fuzstar.backend.features;

import com.fuzstar.backend.admin.service.AdminBulkCleanupService;
import com.fuzstar.backend.chat.mapper.ChatMessageMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.model.ChatMessage;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.chat.service.GroupChatService;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.transfer.mapper.FursonaOwnershipTransferMapper;
import com.fuzstar.backend.fursona.transfer.model.FursonaOwnershipTransfer;
import com.fuzstar.backend.fursona.transfer.service.FursonaTransferService;
import com.fuzstar.backend.gallery.coauthor.mapper.ArtworkCollabCreditMapper;
import com.fuzstar.backend.gallery.coauthor.model.ArtworkCoauthor;
import com.fuzstar.backend.gallery.coauthor.service.ArtworkCoauthorService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.TencentCloudContentSafetyAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class P2BigTechSuiteUnitTest {

    @Test
    void tencentModerationAdapterShouldDegradeGracefullyWhenUnconfigured() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString(anyString(), anyString())).thenReturn("");
        TencentCloudContentSafetyAdapter adapter = new TencentCloudContentSafetyAdapter(cfg, JsonMapper.builder().build());

        assertThat(adapter.providerName()).isEqualTo("TENCENT_TMS_IMS");
        assertThat(adapter.isConfigured()).isFalse();
        assertThat(adapter.checkImage(new byte[]{1, 2, 3}, "image/jpeg").decision())
                .isEqualTo(ContentSafetyGateway.Decision.PASS);
        assertThat(adapter.checkText("hello furry world").decision())
                .isEqualTo(ContentSafetyGateway.Decision.PASS);
    }

    @Test
    void groupChatSendMessageShouldBeIdempotentByClientMsgId() {
        ChatMessageMapper msgMapper = mock(ChatMessageMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.group_chat.enabled", true)).thenReturn(true);

        ChatMessage existing = new ChatMessage();
        existing.setId(555L);
        existing.setRoomId(10L);
        existing.setSenderId(1L);
        existing.setClientMsgId("cmid-abc-123");
        when(msgMapper.selectOne(any())).thenReturn(existing);

        GroupChatService chatSvc = new GroupChatService(
                mock(ChatRoomMapper.class), mock(ChatRoomMemberMapper.class), msgMapper,
                mock(ChatRealtimeHub.class), cfg, mock(StringRedisTemplate.class),
                mock(com.fuzstar.backend.compliance.age.service.MinorProtectionService.class));

        ChatMessage result = chatSvc.sendMessage(1L, 10L, "dup send", null, "TEXT", "cmid-abc-123");
        assertThat(result.getId()).isEqualTo(555L);
        verify(msgMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void fursonaTransferShouldUpdateOwnerOnlyWhenRecipientAccepts() {
        FursonaOwnershipTransferMapper transferMapper = mock(FursonaOwnershipTransferMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.fursona_transfer.enabled", true)).thenReturn(true);

        Fursona sona = new Fursona();
        sona.setId(77L);
        sona.setOwnerUserId(1L);
        when(fursonaMapper.selectById(77L)).thenReturn(sona);
        when(userMapper.selectById(2L)).thenReturn(new User());

        FursonaOwnershipTransfer pending = new FursonaOwnershipTransfer();
        pending.setId(9L);
        pending.setFursonaId(77L);
        pending.setFromUserId(1L);
        pending.setToUserId(2L);
        pending.setStatus("PENDING");
        when(transferMapper.selectById(9L)).thenReturn(pending);

        FursonaTransferService svc = new FursonaTransferService(
                transferMapper, fursonaMapper, userMapper, cfg, mock(AuditLogService.class));

        // Wrong user cannot respond
        assertThatThrownBy(() -> svc.respond(99L, 9L, true))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        // Recipient accepts -> ownership transfers
        FursonaOwnershipTransfer accepted = svc.respond(2L, 9L, true);
        assertThat(accepted.getStatus()).isEqualTo("ACCEPTED");
        assertThat(sona.getOwnerUserId()).isEqualTo(2L);
        verify(fursonaMapper).updateById(sona);
    }

    @Test
    void artworkCoauthorShouldEnforcePrimaryAuthorInviteAndRecipientRespond() {
        ArtworkCollabCreditMapper coauthorMapper = mock(ArtworkCollabCreditMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.artwork_coauthors.enabled", true)).thenReturn(true);

        Artwork art = new Artwork();
        art.setId(88L);
        art.setAuthorUserId(10L);
        when(artworkMapper.selectById(88L)).thenReturn(art);
        when(userMapper.selectById(20L)).thenReturn(new User());

        ArtworkCoauthorService svc = new ArtworkCoauthorService(coauthorMapper, artworkMapper, userMapper, cfg);

        assertThatThrownBy(() -> svc.invite(99L, 88L, 20L, "LINEART"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        ArtworkCoauthor invited = svc.invite(10L, 88L, 20L, "lineart");
        assertThat(invited.getStatus()).isEqualTo("PENDING");
        assertThat(invited.getRoleLabel()).isEqualTo("LINEART");
    }

    @Test
    void bulkCleanupShouldSupportDryRunAndRejectExcessiveWindow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("ops.bulk_purge.max_hours", 168)).thenReturn(168);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(42L), any(OffsetDateTime.class))).thenReturn(3);

        AdminBulkCleanupService svc = new AdminBulkCleanupService(jdbc, cfg, mock(AuditLogService.class));

        assertThatThrownBy(() -> svc.purgeRecentByUser(1L, 42L, 999, true, "spam"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        Map<String, Object> preview = svc.purgeRecentByUser(1L, 42L, 24, true, "spam preview");
        assertThat(preview.get("dryRun")).isEqualTo(true);
        assertThat(preview.get("artworksAffected")).isEqualTo(3);
        verify(jdbc, never()).update(anyString(), any(), any(), any(), any());
    }
}
