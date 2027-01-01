package com.fuzstar.backend.features;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.logic.CommunityDeepLogicService;
import com.fuzstar.backend.community.logic.mapper.ContentSeriesItemMapper;
import com.fuzstar.backend.community.logic.mapper.ContentSeriesMapper;
import com.fuzstar.backend.community.logic.mapper.ContentWarningMapper;
import com.fuzstar.backend.community.logic.mapper.UserRelationshipTierMapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.deep.FandomDeepLogicService;
import com.fuzstar.backend.fursona.deep.mapper.FursonaGraphRelationMapper;
import com.fuzstar.backend.fursona.deep.mapper.PhotoTagDisputeMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.transfer.mapper.FursonaOwnershipTransferMapper;
import com.fuzstar.backend.moderation.collab.ModerationCollaborationService;
import com.fuzstar.backend.moderation.collab.mapper.ModerationActionTemplateMapper;
import com.fuzstar.backend.moderation.collab.mapper.ModerationTicketNoteMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.risk.reputation.ReputationAndCredibilityService;
import com.fuzstar.backend.risk.reputation.mapper.ReporterCredibilityMapper;
import com.fuzstar.backend.risk.reputation.mapper.UserReputationScoreMapper;
import com.fuzstar.backend.risk.reputation.model.ReporterCredibility;
import com.fuzstar.backend.social.preference.NotificationPreferenceService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class V39DeepBusinessLogicUnitTest {

    @Test
    void cwTagsAndRelationshipTiersShouldValidateInputs() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.cw_mask.enabled", true)).thenReturn(true);

        CommunityDeepLogicService svc = new CommunityDeepLogicService(
                mock(ContentWarningMapper.class),
                mock(ContentSeriesMapper.class),
                mock(ContentSeriesItemMapper.class),
                mock(UserRelationshipTierMapper.class),
                cfg);

        assertThatThrownBy(() -> svc.upsertContentWarning(1L, "ARTWORK", 10L, List.of("INVALID_TAG"), "note"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        Map<String, Object> cw = svc.upsertContentWarning(1L, "artwork", 10L, List.of("spoiler", "blood_mild"), "mild injury");
        assertThat(cw.get("targetType")).isEqualTo("ARTWORK");
        assertThat((List<String>) cw.get("cwTags")).containsExactly("SPOILER", "BLOOD_MILD");

        assertThatThrownBy(() -> svc.setRelationshipTier(1L, 1L, "SPECIAL_CARE"))
                .isInstanceOf(BusinessException.class);
        assertThat(svc.setRelationshipTier(1L, 2L, "special_care").get("tier")).isEqualTo("SPECIAL_CARE");
    }

    @Test
    void fandomDeepLogicShouldValidateRelationTypesAndDisputes() {
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        Fursona sona = new Fursona();
        sona.setId(10L);
        sona.setOwnerUserId(1L);
        when(fursonaMapper.selectById(10L)).thenReturn(sona);

        FandomDeepLogicService svc = new FandomDeepLogicService(
                fursonaMapper,
                mock(FursonaOwnershipTransferMapper.class),
                mock(FursonaGraphRelationMapper.class),
                mock(PhotoTagDisputeMapper.class),
                mock(AuditLogService.class));
        assertThatThrownBy(() -> svc.addRelation(1L, 10L, 10L, "CP", ""))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> svc.addRelation(1L, 10L, 20L, "UNKNOWN", ""))
                .isInstanceOf(BusinessException.class);
        assertThat(svc.addRelation(1L, 10L, 20L, "cp", "canon").get("relationType")).isEqualTo("CP");
        assertThat(svc.submitPhotoTagDispute(5L, 99L, 10L, "not_me", "wrong suit").get("status")).isEqualTo("OPEN");
    }

    @Test
    void reputationLadderAndReporterCredibilityShouldTierAndMuteAbuse() {
        UserReputationScoreMapper repMapper = mock(UserReputationScoreMapper.class);
        ReporterCredibilityMapper credMapper = mock(ReporterCredibilityMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("reputation.probation_threshold", 40)).thenReturn(40);
        when(cfg.getInt("reputation.trusted_threshold", 80)).thenReturn(80);
        when(cfg.getInt("moderation.reporter.max_false_reports_before_mute", 5)).thenReturn(3);
        when(cfg.getInt("moderation.reporter.mute_days", 7)).thenReturn(7);

        ReputationAndCredibilityService svc = new ReputationAndCredibilityService(repMapper, credMapper, cfg);
        assertThat(svc.resolveTier(20)).isEqualTo("PROBATION");
        assertThat(svc.resolveTier(50)).isEqualTo("STANDARD");
        assertThat(svc.resolveTier(85)).isEqualTo("TRUSTED");

        ReporterCredibility existing = new ReporterCredibility();
        existing.setUserId(7L);
        existing.setValidReports(0);
        existing.setFalseReports(2);
        when(credMapper.selectById(7L)).thenReturn(existing);
        Map<String, Object> outcome = svc.recordReportOutcome(7L, false);
        assertThat(outcome.get("falseReports")).isEqualTo(3);
        assertThat((String) outcome.get("mutedUntil")).isNotBlank();
    }

    @Test
    void quietHoursDndShouldSupportOvernightRangesAndModNotesValidate() {
        assertThat(NotificationPreferenceService.isWithinQuietHours(23, 23, 7)).isTrue();
        assertThat(NotificationPreferenceService.isWithinQuietHours(3, 23, 7)).isTrue();
        assertThat(NotificationPreferenceService.isWithinQuietHours(12, 23, 7)).isFalse();
        assertThat(NotificationPreferenceService.isWithinQuietHours(14, 13, 15)).isTrue();

        ModerationCollaborationService modSvc = new ModerationCollaborationService(
                mock(ModerationTicketNoteMapper.class), mock(ModerationActionTemplateMapper.class));
        assertThatThrownBy(() -> modSvc.addInternalNote(1L, 100L, "   "))
                .isInstanceOf(BusinessException.class);
    }
}
