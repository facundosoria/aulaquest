package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentRevisionEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentRevisionJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class ContentRevisionServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID EDITOR_ID = UUID.randomUUID();
    private ContentRevisionJpaRepository revisions;
    private CohortCommunityJpaRepository communities;
    private CohortAccessGuard accessGuard;
    private ContentRevisionService service;

    @BeforeEach
    void setUp() {
        revisions = mock(ContentRevisionJpaRepository.class);
        communities = mock(CohortCommunityJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        service = new ContentRevisionService(revisions, communities, accessGuard);
    }

    @Test
    void revisionRequestDefaultsToTheFirstPageAndConfiguredDefaultSize() {
        var request = new ContentRevisionListRequest("POST", TARGET_ID, null, null);

        assertThat(request.page()).isZero();
        assertThat(request.size()).isEqualTo(ContentRevisionListRequest.DEFAULT_SIZE);
    }

    @Test
    void recordPersistsTheCompletePreviousVersion() {
        service.record(COHORT_ID, ReportTargetType.POST, TARGET_ID, EDITOR_ID,
                new ContentVersion(" old title ", "old body"));

        var captor = org.mockito.ArgumentCaptor.forClass(ContentRevisionEntity.class);
        verify(revisions).save(captor.capture());
        ContentRevisionEntity saved = captor.getValue();
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCohortId()).isEqualTo(COHORT_ID);
        assertThat(saved.getTargetType()).isEqualTo("POST");
        assertThat(saved.getTargetId()).isEqualTo(TARGET_ID);
        assertThat(saved.getPreviousTitle()).isEqualTo(" old title ");
        assertThat(saved.getPreviousContent()).isEqualTo("old body");
        assertThat(saved.getEditorUserId()).isEqualTo(EDITOR_ID);
        assertThat(saved.getEditedAt()).isNotNull();
    }

    @Test
    void recordPersistsTheTargetTypeForAnswers() {
        service.record(COHORT_ID, ReportTargetType.ANSWER, TARGET_ID, EDITOR_ID,
                new ContentVersion(null, "previous answer"));

        var captor = org.mockito.ArgumentCaptor.forClass(ContentRevisionEntity.class);
        verify(revisions).save(captor.capture());

        assertThat(captor.getValue().getTargetType()).isEqualTo("ANSWER");
        assertThat(captor.getValue().getPreviousTitle()).isNull();
        assertThat(captor.getValue().getPreviousContent()).isEqualTo("previous answer");
    }

    @Test
    void recordPersistsCommentRevisionWithoutTitle() {
        service.record(COHORT_ID, ReportTargetType.COMMENT, TARGET_ID, EDITOR_ID,
                new ContentVersion(null, "previous comment"));

        var captor = org.mockito.ArgumentCaptor.forClass(ContentRevisionEntity.class);
        verify(revisions).save(captor.capture());

        assertThat(captor.getValue().getTargetType()).isEqualTo("COMMENT");
        assertThat(captor.getValue().getPreviousTitle()).isNull();
        assertThat(captor.getValue().getPreviousContent()).isEqualTo("previous comment");
    }

    @Test
    void recordAllowsNullPreviousContent() {
        service.record(COHORT_ID, ReportTargetType.POST, TARGET_ID, EDITOR_ID,
                new ContentVersion("title", null));

        var captor = org.mockito.ArgumentCaptor.forClass(ContentRevisionEntity.class);
        verify(revisions).save(captor.capture());

        assertThat(captor.getValue().getPreviousTitle()).isEqualTo("title");
        assertThat(captor.getValue().getPreviousContent()).isNull();
    }

    @Test
    void listRejectsMissingCommunityBeforeAuthorization() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.list(COHORT_ID,
                new ContentRevisionListRequest("POST", TARGET_ID, 0, 10), mock(GatewayPrincipal.class)))
                .hasMessageContaining("Comunidad no encontrada");
        verifyNoInteractions(accessGuard, revisions);
    }

    @Test
    void listDoesNotQueryRevisionsWhenAuthorizationIsDenied() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        var caller = mock(GatewayPrincipal.class);
        doThrow(ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException
                .accessDenied("audit required"))
                .when(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);

        assertThatThrownBy(() -> service.list(COHORT_ID,
                new ContentRevisionListRequest("POST", TARGET_ID, 0, 10), caller))
                .hasMessageContaining("audit required");
        verifyNoInteractions(revisions);
    }

    @Test
    void listAuthorizesAndMapsNewestPage() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        var revision = new ContentRevisionEntity();
        revision.setId(UUID.randomUUID());
        revision.setCohortId(COHORT_ID);
        revision.setTargetType("POST");
        revision.setTargetId(TARGET_ID);
        revision.setPreviousTitle("title");
        revision.setPreviousContent("body");
        revision.setEditorUserId(EDITOR_ID);
        revision.setEditedAt(java.time.Instant.now());
        when(revisions.findByCohortIdAndTargetTypeAndTargetIdOrderByEditedAtDescIdAsc(
                eq(COHORT_ID), eq("POST"), eq(TARGET_ID), eq(PageRequest.of(1, 10))))
                .thenReturn(new PageImpl<>(List.of(revision), PageRequest.of(1, 10), 11));

        var caller = mock(GatewayPrincipal.class);
        var response = service.list(COHORT_ID,
                new ContentRevisionListRequest("POST", TARGET_ID, 1, 10), caller);

        verify(accessGuard).require(eq(COHORT_ID), eq(caller), eq(CohortPermission.VIEW_AUDIT));
        assertThat(response.items()).hasSize(1);
        var item = response.items().get(0);
        assertThat(item.id()).isEqualTo(revision.getId());
        assertThat(item.targetType()).isEqualTo("POST");
        assertThat(item.targetId()).isEqualTo(TARGET_ID);
        assertThat(item.previousTitle()).isEqualTo("title");
        assertThat(item.previousContent()).isEqualTo("body");
        assertThat(item.editorUserId()).isEqualTo(EDITOR_ID);
        assertThat(item.editedAt()).isEqualTo(revision.getEditedAt());
        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(10);
        assertThat(response.total()).isEqualTo(11);
    }

    @Test
    void listReturnsEmptyPageMetadataWhenNoRevisionsExist() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        var request = new ContentRevisionListRequest("COMMENT", TARGET_ID, 2, 5);
        when(revisions.findByCohortIdAndTargetTypeAndTargetIdOrderByEditedAtDescIdAsc(
                eq(COHORT_ID), eq("COMMENT"), eq(TARGET_ID), eq(PageRequest.of(2, 5))))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(2, 5), 0));

        var response = service.list(COHORT_ID, request, mock(GatewayPrincipal.class));

        assertThat(response.items()).isEmpty();
        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(5);
        assertThat(response.total()).isZero();
    }

    @Test
    void listUsesRequestDefaultsWhenPaginationIsOmitted() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        var request = new ContentRevisionListRequest("POST", TARGET_ID, null, null);
        when(revisions.findByCohortIdAndTargetTypeAndTargetIdOrderByEditedAtDescIdAsc(
                eq(COHORT_ID), eq("POST"), eq(TARGET_ID),
                eq(PageRequest.of(0, ContentRevisionListRequest.DEFAULT_SIZE))))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, ContentRevisionListRequest.DEFAULT_SIZE), 0));

        var response = service.list(COHORT_ID, request, mock(GatewayPrincipal.class));

        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(ContentRevisionListRequest.DEFAULT_SIZE);
        assertThat(response.items()).isEmpty();
    }

    @Test
    void recordPersistsTheFormatOfThePreviousBody() {
        service.record(COHORT_ID, ReportTargetType.COMMENT, TARGET_ID, EDITOR_ID,
                new ContentVersion(null, "texto *viejo*", "TEXT"));
        service.record(COHORT_ID, ReportTargetType.POST, TARGET_ID, EDITOR_ID,
                new ContentVersion("titulo", "<p>viejo</p>", "HTML"));
        service.record(COHORT_ID, ReportTargetType.ANSWER, TARGET_ID, EDITOR_ID,
                new ContentVersion(null, "viejo", null));

        var captor = org.mockito.ArgumentCaptor.forClass(ContentRevisionEntity.class);
        verify(revisions, org.mockito.Mockito.times(3)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(ContentRevisionEntity::getPreviousContentFormat)
                .containsExactly("TEXT", "HTML", "MARKDOWN");
    }

    @Test
    void revisionItemCarriesThePreviousFormat() {
        var entity = new ContentRevisionEntity();
        entity.setId(UUID.randomUUID());
        entity.setTargetType("COMMENT");
        entity.setTargetId(TARGET_ID);
        entity.setPreviousContent("texto");
        entity.setPreviousContentFormat("TEXT");
        entity.setEditorUserId(EDITOR_ID);
        entity.setEditedAt(java.time.Instant.now());

        var item = ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionItemResponse.from(entity);

        assertThat(item.previousContentFormat()).isEqualTo("TEXT");
        assertThat(item.previousContent()).isEqualTo("texto");
    }
}
