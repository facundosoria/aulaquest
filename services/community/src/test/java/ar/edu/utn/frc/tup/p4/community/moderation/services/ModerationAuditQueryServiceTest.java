package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/**
 * Unit test for {@link ModerationAuditQueryService}.
 */
@ExtendWith(MockitoExtension.class)
class ModerationAuditQueryServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("PROFESSOR"));

    @Mock
    private ModerationAuditLogJpaRepository auditLogs;

    @Mock
    private CohortCommunityJpaRepository communities;

    @Mock
    private CohortAccessGuard accessGuard;

    @Mock
    private UserDisplayNames displayNames;

    @Mock
    private ReportTargetSummaryService targetSummaries;

    private ModerationAuditQueryService service;

    @BeforeEach
    void setUp() {
        service = new ModerationAuditQueryService(auditLogs, communities, accessGuard, displayNames,
                targetSummaries);
    }

    private ModerationAuditLogEntity createAuditEntity(final String action, final String reason) {
        final ModerationAuditLogEntity entity = new ModerationAuditLogEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(COHORT_ID);
        entity.setModeratorUserId(MODERATOR_ID);
        entity.setModeratorSystemRole("PROFESSOR");
        entity.setCohortModeratorDelegation(false);
        entity.setAction(action);
        entity.setTargetType("POST");
        entity.setTargetId(TARGET_ID);
        entity.setReason(reason);
        entity.setDetails("{\"before\":\"ACTIVE\",\"after\":\"HIDDEN\"}");
        entity.setCreatedAt(Instant.parse("2026-10-31T12:00:00Z"));
        return entity;
    }

    @Test
    @DisplayName("list throws CommunityException when cohort community does not exist")
    void listThrowsWhenCommunityNotFound() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 0, 20, null
        );

        assertThatThrownBy(() -> service.list(COHORT_ID, request, PRINCIPAL))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Comunidad no encontrada");
    }

    @Test
    @DisplayName("list enforces VIEW_AUDIT permission via CohortAccessGuard")
    void listEnforcesViewAuditPermission() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final Page<ModerationAuditLogEntity> emptyPage = new PageImpl<>(List.of());
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class))).thenReturn(emptyPage);
        when(displayNames.resolve(List.of())).thenReturn(Map.of());

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 0, 20, null
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response).isNotNull();
        verify(accessGuard).require(COHORT_ID, PRINCIPAL, CohortPermission.VIEW_AUDIT);
    }

    @Test
    @DisplayName("list maps audit entries and resolves moderator display names")
    void listMapsAuditEntriesWithDisplayNames() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final ModerationAuditLogEntity entity = createAuditEntity("HIDE_CONTENT", "Spam detectado");
        final Page<ModerationAuditLogEntity> page = new PageImpl<>(List.of(entity));
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);

        final AuthorSummary summary = AuthorSummary.named("Prof. Minerva McGonagall");
        when(displayNames.resolve(List.of(MODERATOR_ID))).thenReturn(Map.of(MODERATOR_ID, summary));

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                "HIDE_CONTENT", "POST", MODERATOR_ID, null, null, 0, 20, null
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.total()).isEqualTo(1L);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).moderatorDisplayName()).isEqualTo("Prof. Minerva McGonagall");
        assertThat(response.items().get(0).action()).isEqualTo("HIDE_CONTENT");
        assertThat(response.items().get(0).reason()).isEqualTo("Spam detectado");
    }

    @Test
    @DisplayName("list falls back to default name when display name resolution misses moderator")
    void listFallsBackWhenDisplayNameNotFound() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final ModerationAuditLogEntity entity = createAuditEntity("LOCK_POST", "Comentarios repetidos");
        final Page<ModerationAuditLogEntity> page = new PageImpl<>(List.of(entity));
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
        when(displayNames.resolve(List.of(MODERATOR_ID))).thenReturn(Map.of());

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 0, 20, null
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.items().get(0).moderatorDisplayName()).isEqualTo(UserDisplayNames.FALLBACK);
    }

    @Test
    @DisplayName("list performs in-memory search filter when search term is provided")
    void listSearchesWithSearchTerm() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final ModerationAuditLogEntity match = createAuditEntity("HIDE_CONTENT", "Contenido con plagio evidente");
        final ModerationAuditLogEntity nonMatch = createAuditEntity("CLOSE_POST", "Resuelto satisfactoriamente");

        when(auditLogs.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(match, nonMatch));
        when(displayNames.resolve(List.of(MODERATOR_ID, MODERATOR_ID)))
                .thenReturn(Map.of(MODERATOR_ID, AuthorSummary.named("Profesor Moderador")));

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 0, 10, "plagio"
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.total()).isEqualTo(1L);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).reason()).contains("plagio");
    }
    @Test
    @DisplayName("list returns empty response with zero total when no logs match")
    void listReturnsEmptyPageWhenNoLogsFound() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final Page<ModerationAuditLogEntity> emptyPage = new PageImpl<>(List.of());
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class))).thenReturn(emptyPage);
        when(displayNames.resolve(List.of())).thenReturn(Map.of());

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                "HIDE_CONTENT", "POST", null, null, null, 0, 10, null
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.items()).isEmpty();
        assertThat(response.total()).isEqualTo(0L);
        assertThat(response.page()).isEqualTo(0);
        assertThat(response.size()).isEqualTo(10);
        verify(displayNames).resolve(List.of());
    }

    @Test
    @DisplayName("list with search term slices pagination bounds correctly")
    void listSearchedSlicesPaginationBounds() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final ModerationAuditLogEntity entry1 = createAuditEntity("HIDE_CONTENT", "Infraccion grave 1");
        final ModerationAuditLogEntity entry2 = createAuditEntity("HIDE_CONTENT", "Infraccion grave 2");
        final ModerationAuditLogEntity entry3 = createAuditEntity("HIDE_CONTENT", "Infraccion grave 3");

        when(auditLogs.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(entry1, entry2, entry3));
        when(displayNames.resolve(List.of(MODERATOR_ID, MODERATOR_ID, MODERATOR_ID)))
                .thenReturn(Map.of(MODERATOR_ID, AuthorSummary.named("Mod")));

        // Page 1, Size 1 -> should return entry 2
        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 1, 1, "Infraccion"
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.total()).isEqualTo(3L);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).reason()).isEqualTo("Infraccion grave 2");

        // Page beyond total -> returns empty items but preserves total
        final ModerationAuditListRequest outOfBoundsRequest = new ModerationAuditListRequest(
                null, null, null, null, null, 5, 10, "Infraccion"
        );
        final ModerationAuditPageResponse outOfBoundsResponse = service.list(COHORT_ID, outOfBoundsRequest, PRINCIPAL);
        assertThat(outOfBoundsResponse.items()).isEmpty();
        assertThat(outOfBoundsResponse.total()).isEqualTo(3L);
    }

    @Test
    @DisplayName("list batches moderator display name resolution into a single lookup per page")
    void listBatchesDisplayNameLookups() {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final UUID mod1 = UUID.randomUUID();
        final UUID mod2 = UUID.randomUUID();

        final ModerationAuditLogEntity entry1 = createAuditEntity("HIDE", "r1");
        entry1.setModeratorUserId(mod1);
        final ModerationAuditLogEntity entry2 = createAuditEntity("LOCK", "r2");
        entry2.setModeratorUserId(mod2);

        final Page<ModerationAuditLogEntity> page = new PageImpl<>(List.of(entry1, entry2));
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
        when(displayNames.resolve(List.of(mod1, mod2)))
                .thenReturn(Map.of(mod1, AuthorSummary.named("M1"), mod2, AuthorSummary.named("M2")));

        final ModerationAuditListRequest request = new ModerationAuditListRequest(
                null, null, null, null, null, 0, 10, null
        );

        final ModerationAuditPageResponse response = service.list(COHORT_ID, request, PRINCIPAL);

        assertThat(response.items()).hasSize(2);
        // Proves a single batched lookup was executed for all moderators on the page
        verify(displayNames).resolve(List.of(mod1, mod2));
    }

    private ModerationAuditLogEntity auditEntityOf(final String targetType, final UUID targetId) {
        final ModerationAuditLogEntity entity = createAuditEntity("HIDE_CONTENT", "motivo");
        entity.setTargetType(targetType);
        entity.setTargetId(targetId);
        return entity;
    }

    private void givenCommunityAndPage(final ModerationAuditLogEntity... entries) {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        when(auditLogs.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entries)));
    }

    private static ModerationAuditListRequest pageRequest(final int page, final int size, final String search) {
        return new ModerationAuditListRequest(null, null, null, null, null, page, size, search);
    }

    private static ReportTargetSummaryService.TargetSnapshot snapshot(final UUID postId, final String excerpt) {
        return new ReportTargetSummaryService.TargetSnapshot(UUID.randomUUID(), excerpt, postId, false, null);
    }

    @Test
    @DisplayName("list gives an ANSWER row the question that contains it and its excerpt")
    void listFillsPostIdAndExcerptForAnAnswer() {
        final UUID answerId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        givenCommunityAndPage(auditEntityOf("ANSWER", answerId));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of(
                ReportTargetSummaryService.targetKey("ANSWER", answerId), snapshot(postId, "texto de la respuesta")));

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        assertThat(response.items().get(0).targetPostId()).isEqualTo(postId);
        assertThat(response.items().get(0).targetExcerpt()).isEqualTo("texto de la respuesta");
        assertThat(response.items().get(0).targetId()).isEqualTo(answerId);
    }

    @Test
    @DisplayName("list gives a COMMENT row the question that contains it and its excerpt")
    void listFillsPostIdAndExcerptForAComment() {
        final UUID commentId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        givenCommunityAndPage(auditEntityOf("COMMENT", commentId));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of(
                ReportTargetSummaryService.targetKey("COMMENT", commentId), snapshot(postId, "un comentario")));

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        assertThat(response.items().get(0).targetPostId()).isEqualTo(postId);
        assertThat(response.items().get(0).targetExcerpt()).isEqualTo("un comentario");
    }

    @Test
    @DisplayName("list gives a POST row its own id as the post id")
    void listUsesThePostItselfForAPost() {
        givenCommunityAndPage(auditEntityOf("POST", TARGET_ID));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of(
                ReportTargetSummaryService.targetKey("POST", TARGET_ID), snapshot(TARGET_ID, "Titulo - cuerpo")));

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        assertThat(response.items().get(0).targetPostId()).isEqualTo(TARGET_ID);
        assertThat(response.items().get(0).targetExcerpt()).isEqualTo("Titulo - cuerpo");
    }

    @Test
    @DisplayName("list leaves post id and excerpt null when the target no longer exists")
    void listLeavesNullsWhenTheTargetIsGone() {
        givenCommunityAndPage(auditEntityOf("ANSWER", UUID.randomUUID()));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of());

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).targetPostId()).isNull();
        assertThat(response.items().get(0).targetExcerpt()).isNull();
    }

    @Test
    @DisplayName("list leaves post id and excerpt null for a target type that is not content")
    void listLeavesNullsForANonContentTarget() {
        final UUID communityId = UUID.randomUUID();
        givenCommunityAndPage(auditEntityOf(ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY, communityId));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of());

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        assertThat(response.items().get(0).targetType()).isEqualTo("COMMUNITY");
        assertThat(response.items().get(0).targetPostId()).isNull();
        assertThat(response.items().get(0).targetExcerpt()).isNull();
    }

    @Test
    @DisplayName("list resolves the targets of the whole page in one batched lookup")
    void listResolvesTargetsOncePerPage() {
        final UUID answerId = UUID.randomUUID();
        final UUID commentId = UUID.randomUUID();
        givenCommunityAndPage(auditEntityOf("POST", TARGET_ID), auditEntityOf("ANSWER", answerId),
                auditEntityOf("COMMENT", commentId));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of());

        service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<Collection<ReportTargetSummaryService.TargetRef>> refs =
                ArgumentCaptor.forClass(Collection.class);
        verify(targetSummaries, times(1)).resolveContent(refs.capture());
        assertThat(refs.getValue()).containsExactlyInAnyOrder(
                new ReportTargetSummaryService.TargetRef("POST", TARGET_ID),
                new ReportTargetSummaryService.TargetRef("ANSWER", answerId),
                new ReportTargetSummaryService.TargetRef("COMMENT", commentId));
    }

    @Test
    @DisplayName("list does not look up targets when the page is empty")
    void listSkipsTheTargetLookupForAnEmptyPage() {
        givenCommunityAndPage();

        service.list(COHORT_ID, pageRequest(0, 20, null), PRINCIPAL);

        verify(targetSummaries, never()).resolveContent(any());
    }

    @Test
    @DisplayName("list with search term fills post id and excerpt and resolves only the returned page")
    void listSearchedFillsTargetsForTheSlicedPageOnly() {
        final UUID firstId = UUID.randomUUID();
        final UUID secondId = UUID.randomUUID();
        final UUID thirdId = UUID.randomUUID();
        final UUID postId = UUID.randomUUID();
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        when(auditLogs.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(
                auditEntityOf("ANSWER", firstId), auditEntityOf("ANSWER", secondId),
                auditEntityOf("ANSWER", thirdId)));
        when(displayNames.resolve(any())).thenReturn(Map.of(MODERATOR_ID, AuthorSummary.named("Mod")));
        when(targetSummaries.resolveContent(any())).thenReturn(Map.of(
                ReportTargetSummaryService.targetKey("ANSWER", secondId), snapshot(postId, "segunda")));

        // Page 1, size 1 -> only the second match is returned and resolved.
        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(1, 1, "motivo"), PRINCIPAL);

        assertThat(response.total()).isEqualTo(3L);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).targetPostId()).isEqualTo(postId);
        assertThat(response.items().get(0).targetExcerpt()).isEqualTo("segunda");
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<Collection<ReportTargetSummaryService.TargetRef>> refs =
                ArgumentCaptor.forClass(Collection.class);
        verify(targetSummaries, times(1)).resolveContent(refs.capture());
        assertThat(refs.getValue()).containsExactly(new ReportTargetSummaryService.TargetRef("ANSWER", secondId));
    }

    @Test
    @DisplayName("list with search term does not look up targets when the page is beyond the matches")
    void listSearchedSkipsTheTargetLookupBeyondTheLastPage() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(mock(CohortCommunityEntity.class)));
        when(auditLogs.findAll(any(Specification.class), any(Sort.class)))
                .thenReturn(List.of(auditEntityOf("POST", TARGET_ID)));
        when(displayNames.resolve(any())).thenReturn(Map.of());

        final ModerationAuditPageResponse response = service.list(COHORT_ID, pageRequest(5, 10, "motivo"), PRINCIPAL);

        assertThat(response.items()).isEmpty();
        verify(targetSummaries, never()).resolveContent(any());
    }
}
