package com.fuzstar.backend.community.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.mapper.CommunityGuidelineMapper;
import com.fuzstar.backend.community.mapper.GuidelineAckMapper;
import com.fuzstar.backend.community.model.CommunityGuideline;
import com.fuzstar.backend.community.model.GuidelineAck;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GuidelinesServiceTest {

    @Mock
    private CommunityGuidelineMapper guidelineMapper;
    @Mock
    private GuidelineAckMapper ackMapper;
    @InjectMocks
    private GuidelinesService service;

    @BeforeAll
    static void initMybatisLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CommunityGuideline.class);
    }

    @Test
    void current_noActiveGuideline_returnsNoneAndAcknowledgedTrue() {
        when(guidelineMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> result = service.current(7L);

        assertThat(result)
                .containsEntry("version", "none")
                .containsEntry("acknowledged", true);
        verify(ackMapper, never()).selectCount(any());
    }

    @Test
    void current_activeGuidelineWithUserAck_returnsAcknowledgedTrue() {
        CommunityGuideline g = new CommunityGuideline();
        g.setVersion("2027-v1");
        g.setTitle("Community Rules");
        g.setContentMarkdown("# Rules");
        when(guidelineMapper.selectOne(any())).thenReturn(g);
        when(ackMapper.selectCount(any())).thenReturn(1L);

        Map<String, Object> result = service.current(7L);

        assertThat(result)
                .containsEntry("version", "2027-v1")
                .containsEntry("title", "Community Rules")
                .containsEntry("acknowledged", true);
    }

    @Test
    void ack_missingVersion_throwsNotFound() {
        when(guidelineMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.ack("missing", 7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void ack_alreadyAcknowledged_returnsExistingWithoutInserting() {
        CommunityGuideline g = new CommunityGuideline();
        g.setVersion("2027-v1");
        when(guidelineMapper.selectOne(any())).thenReturn(g);
        GuidelineAck existing = new GuidelineAck();
        existing.setGuidelineVersion("2027-v1");
        existing.setUserId(7L);
        when(ackMapper.selectOne(any())).thenReturn(existing);

        GuidelineAck result = service.ack("2027-v1", 7L);

        assertThat(result).isSameAs(existing);
        verify(ackMapper, never()).insert(any(GuidelineAck.class));
    }

    @Test
    void publish_blankVersionOrTitle_throwsValidationFailed() {
        assertThatThrownBy(() -> service.publish("  ", "Title", "Body", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        verify(guidelineMapper, never()).insert(any(CommunityGuideline.class));
    }

    @Test
    void publish_duplicateVersion_throwsConflict() {
        when(guidelineMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.publish("2027-v1", "Rules", "Body", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void publish_newVersion_deactivatesOldAndInsertsActive() {
        when(guidelineMapper.selectCount(any())).thenReturn(0L);

        CommunityGuideline published = service.publish(" 2027-v2 ", " Updated Rules ", null, 99L);

        verify(guidelineMapper).update(any(), any());
        ArgumentCaptor<CommunityGuideline> captor = ArgumentCaptor.forClass(CommunityGuideline.class);
        verify(guidelineMapper).insert(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo("2027-v2");
        assertThat(captor.getValue().getTitle()).isEqualTo("Updated Rules");
        assertThat(captor.getValue().getContentMarkdown()).isEmpty();
        assertThat(captor.getValue().getActive()).isTrue();
        assertThat(published.getCreatedBy()).isEqualTo(99L);
    }
}
