package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ResolveReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Collections;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

class ReportModerationServiceTest {

    private ContentReportJpaRepository contentReportJpaRepository;
    private CohortCommunityJpaRepository cohortCommunityJpaRepository;
    private CohortAccessGuard cohortAccessGuard;
    private CohortPermissionService cohortPermissionService;
    private PostJpaRepository postJpaRepository;
    private PostAnswerJpaRepository postAnswerJpaRepository;
    private PostCommentJpaRepository postCommentJpaRepository;
    private ModerationAuditLogJpaRepository auditLogJpaRepository;
    private UserDisplayNames userDisplayNames;
    private ReportTargetSummaryService targetSummaryService;
    private PlatformTransactionManager transactionManager;
    private ReportModerationService service;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final CommunityRole ROLE = CommunityRole.PROFESSOR;
    private static final ModerationAuthorization AUTH = new ModerationAuthorization(COHORT_ID, ROLE);
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID REPORT_ID = UUID.randomUUID();
    private static final UUID REPORTER_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("STUDENT"));

    @BeforeEach
    void setUp() {
        contentReportJpaRepository = mock(ContentReportJpaRepository.class);
        cohortCommunityJpaRepository = mock(CohortCommunityJpaRepository.class);
        cohortAccessGuard = mock(CohortAccessGuard.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        postJpaRepository = mock(PostJpaRepository.class);
        postAnswerJpaRepository = mock(PostAnswerJpaRepository.class);
        postCommentJpaRepository = mock(PostCommentJpaRepository.class);
        auditLogJpaRepository = mock(ModerationAuditLogJpaRepository.class);
        userDisplayNames = mock(UserDisplayNames.class);
        when(userDisplayNames.resolve(any())).thenReturn(Collections.emptyMap());
        targetSummaryService = new ReportTargetSummaryService(
                postJpaRepository, postAnswerJpaRepository, postCommentJpaRepository,
                auditLogJpaRepository, userDisplayNames, mock(PostAgentNoteJpaRepository.class),
                mock(ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService.class));

        transactionManager = mock(PlatformTransactionManager.class);

        service = new ReportModerationService(
                contentReportJpaRepository,
                cohortCommunityJpaRepository,
                cohortAccessGuard,
                cohortPermissionService,
                targetSummaryService,
                mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class),
                mock(ModerationAuditService.class),
                transactionManager);
    }

    private void communityExists() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID))
                .thenReturn(Optional.of(new CohortCommunityEntity(
                        UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE")));
    }

    private static ContentReportEntity report(final String targetType, final UUID targetId, final String status) {
        ContentReportEntity entity = new ContentReportEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(COHORT_ID);
        entity.setTargetType(targetType);
        entity.setTargetId(targetId);
        entity.setReporterUserId(REPORTER_ID);
        entity.setReason("SPAM");
        entity.setStatus(status);
        entity.setCreatedAt(Instant.parse("2026-01-01T10:00:00Z"));
        return entity;
    }

    private static ReportListRequest listRequest(final ReportStatus status, final int page, final int size) {
        return new ReportListRequest(status, page, size, null);
    }

    private static PostEntity post() {
        return PostTestFactory.createWithForum(POST_ID, COHORT_ID, UUID.randomUUID(), UUID.randomUUID(),
                "QUESTION", null, "Titulo de la pregunta", "Cuerpo de la pregunta", false);
    }

    @Test
    @DisplayName("Lanza 404 al listar cuando la comunidad no existe y no consulta permisos")
    void shouldThrow404WhenListingMissingCommunity() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        ReportListRequest request = listRequest(ReportStatus.PENDING, 0, 20);

        assertThatThrownBy(() -> service.list(COHORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(cohortAccessGuard);
        verifyNoInteractions(contentReportJpaRepository);
    }

    @Test
    @DisplayName("Propaga el 403 del guard al listar sin permiso para gestionar reportes")
    void shouldPropagate403WhenListingWithoutPermission() {
        communityExists();
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(cohortAccessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MANAGE_REPORTS);

        ReportListRequest request = listRequest(ReportStatus.PENDING, 0, 20);

        assertThatThrownBy(() -> service.list(COHORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(contentReportJpaRepository);
    }

    @Test
    @DisplayName("Lista la pagina con el resumen del contenido reportado y el total")
    void shouldListReportsWithTargetSummaries() {
        communityExists();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setAuthorUserId(UUID.randomUUID());
        answer.setContentMarkdown("respuesta reportada");
        answer.setPostId(POST_ID);
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setAuthorUserId(UUID.randomUUID());
        comment.setContentText("comentario reportado");
        comment.setPostId(POST_ID);

        UUID reporterId = REPORTER_ID;
        UUID postAuthorId = UUID.randomUUID();
        UUID answerAuthorId = answer.getAuthorUserId();
        UUID commentAuthorId = comment.getAuthorUserId();
        when(userDisplayNames.resolve(any())).thenReturn(java.util.Map.of(
                reporterId, new AuthorSummary("Reporter Name", "https://example.com/r.png"),
                postAuthorId, new AuthorSummary("Post Author", "https://example.com/p.png"),
                answerAuthorId, new AuthorSummary("Answer Author", "https://example.com/a.png"),
                commentAuthorId, new AuthorSummary("Comment Author", "https://example.com/c.png")));

        List<ContentReportEntity> reports = List.of(
                report("POST", POST_ID, "PENDING"),
                report("ANSWER", ANSWER_ID, "PENDING"),
                report("COMMENT", COMMENT_ID, "PENDING"));
        reports.get(0).setReporterUserId(reporterId);
        reports.get(1).setReporterUserId(reporterId);
        reports.get(2).setReporterUserId(reporterId);
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(reports);
        PostEntity post = post();
        post.setAuthorUserId(postAuthorId);
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post));
        when(postAnswerJpaRepository.findAllById(any())).thenReturn(List.of(answer));
        when(postCommentJpaRepository.findAllById(any())).thenReturn(List.of(comment));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.PENDING, 0, 20), MODERATOR);

        assertThat(response.total()).isEqualTo(3);
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(20);
        assertThat(response.items()).hasSize(3);
        assertThat(response.items().get(0).targetExcerpt()).contains("Titulo de la pregunta");
        assertThat(response.items().get(0).targetAuthorUserId()).isEqualTo(post.getAuthorUserId());
        assertThat(response.items().get(0).targetPostId()).isEqualTo(POST_ID);
        assertThat(response.items().get(0).reporterDisplayName()).isEqualTo("Reporter Name");
        assertThat(response.items().get(0).reporterAvatarUrl()).isEqualTo("https://example.com/r.png");
        assertThat(response.items().get(0).targetAuthorDisplayName()).isEqualTo("Post Author");
        assertThat(response.items().get(0).targetAuthorAvatarUrl()).isEqualTo("https://example.com/p.png");
        assertThat(response.items().get(1).targetExcerpt()).isEqualTo("respuesta reportada");
        assertThat(response.items().get(1).targetPostId()).isEqualTo(POST_ID);
        assertThat(response.items().get(1).targetAuthorDisplayName()).isEqualTo("Answer Author");
        assertThat(response.items().get(2).targetExcerpt()).isEqualTo("comentario reportado");
        assertThat(response.items().get(2).targetPostId()).isEqualTo(POST_ID);
        assertThat(response.items().get(2).targetAuthorDisplayName()).isEqualTo("Comment Author");
        verify(cohortAccessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MANAGE_REPORTS);
    }

    @Test
    @DisplayName("Deja nulos el autor y el extracto cuando el contenido reportado ya no existe")
    void shouldLeaveTargetSummaryNullWhenTargetMissing() {
        communityExists();
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of());

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.PENDING, 0, 20), MODERATOR);

        ReportItemResponse item = response.items().get(0);
        assertThat(item.targetAuthorUserId()).isNull();
        assertThat(item.targetExcerpt()).isNull();
    }

    @Test
    @DisplayName("La bandeja trae la fecha de la ultima accion de moderacion sobre el contenido")
    void shouldShowTheLastModerationActionOfTheTarget() {
        communityExists();
        ContentReportEntity resolved = report("POST", POST_ID, "RESOLVED");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "RESOLVED"))
                .thenReturn(List.of(resolved));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        Instant last = Instant.parse("2026-01-06T11:15:00Z");
        ModerationAuditLogJpaRepository.LastModification row =
                mock(ModerationAuditLogJpaRepository.LastModification.class);
        when(row.getTargetType()).thenReturn("POST");
        when(row.getTargetId()).thenReturn(POST_ID);
        when(row.getLastModifiedAt()).thenReturn(last);
        when(auditLogJpaRepository.findLastModifications(any())).thenReturn(List.of(row));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.RESOLVED, 0, 20), MODERATOR);

        assertThat(response.items().get(0).lastModifiedAt()).isEqualTo(last);
    }

    @Test
    @DisplayName("Sin acciones de moderacion sobre el contenido no hay fecha de ultima modificacion")
    void shouldLeaveTheLastModificationEmptyWithoutModerationActions() {
        communityExists();
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(report("POST", POST_ID, "PENDING")));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.PENDING, 0, 20), MODERATOR);

        assertThat(response.items().get(0).lastModifiedAt()).isNull();
    }

    @Test
    @DisplayName("Recorta el extracto del contenido reportado a 200 caracteres")
    void shouldTruncateLongTargetExcerpt() {
        communityExists();
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(pending));
        PostEntity longPost = PostTestFactory.createWithForum(POST_ID, COHORT_ID, UUID.randomUUID(), UUID.randomUUID(),
                "QUESTION", null, "", "x".repeat(500), false);
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(longPost));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.PENDING, 0, 20), MODERATOR);

        assertThat(response.items().get(0).targetExcerpt()).hasSize(203).endsWith("...");
    }

    @Test
    @DisplayName("Con termino sin fecha filtra por texto y cuenta solo lo filtrado")
    void shouldSearchThroughTheQueryWhenTheTermIsText() {
        communityExists();
        ContentReportEntity matching = report("POST", POST_ID, "PENDING");
        matching.setDescription("contenido duplicado");
        ContentReportEntity other = report("ANSWER", ANSWER_ID, "PENDING");
        other.setDescription("contenido distinto");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(matching, other));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of());

        ReportPageResponse response = service.list(
                COHORT_ID, new ReportListRequest(ReportStatus.PENDING, 0, 20, "duplicado"), MODERATOR);

        assertThat(response.total()).isEqualTo(1);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).description()).isEqualTo("contenido duplicado");
    }

    @Test
    @DisplayName("Descarta de la pagina un reporte cuya fecha no cae en el rango buscado")
    void shouldDropReportsOutsideTheSearchedDate() {
        communityExists();
        ContentReportEntity inside = report("POST", POST_ID, "PENDING");
        inside.setCreatedAt(Instant.parse("2026-10-20T15:00:00Z"));
        ContentReportEntity outside = report("ANSWER", ANSWER_ID, "PENDING");
        outside.setCreatedAt(Instant.parse("2026-10-19T15:00:00Z"));
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(outside, inside));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of());

        ReportPageResponse response = service.list(
                COHORT_ID, new ReportListRequest(ReportStatus.PENDING, 0, 20, "20/10"), MODERATOR);

        assertThat(response.total()).isEqualTo(1);
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).createdAt()).isEqualTo(inside.getCreatedAt());
    }

    @Test
    @DisplayName("Sin termino lista el estado completo")
    void shouldListTheWholeStatusWhenTheTermIsBlank() {
        communityExists();
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of());

        ReportPageResponse response = service.list(
                COHORT_ID, new ReportListRequest(ReportStatus.PENDING, 0, 20, "   "), MODERATOR);

        assertThat(response.items()).hasSize(1);
    }

    @Test
    @DisplayName("Lanza 404 al resolver un reporte inexistente")
    void shouldThrow404WhenResolvingMissingReport() {
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.empty());

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.RESOLVED, "nota");

        assertThatThrownBy(() -> service.resolve(REPORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(cohortAccessGuard);
    }

    @Test
    @DisplayName("Propaga el 403 del guard al resolver sin permiso")
    void shouldPropagate403WhenResolvingWithoutPermission() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(cohortAccessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MANAGE_REPORTS);

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.RESOLVED, "nota");

        assertThatThrownBy(() -> service.resolve(REPORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Propaga el 409 de comunidad de solo lectura al resolver")
    void shouldPropagate409WhenCommunityIsReadOnly() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));
        doThrow(CommunityException.conflict("solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.RESOLVED, "nota");

        assertThatThrownBy(() -> service.resolve(REPORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 409 al resolver un reporte que ya no esta PENDING")
    void shouldThrow409WhenReportIsAlreadyResolved() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "RESOLVED")));

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.DISMISSED, "nota");

        assertThatThrownBy(() -> service.resolve(REPORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 422 cuando se intenta resolver con el estado PENDING")
    void shouldThrow422WhenResolvingWithPendingStatus() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.PENDING, "nota");

        assertThatThrownBy(() -> service.resolve(REPORT_ID, request, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Resuelve un reporte PENDING, sella moderador y fecha y recorta las notas")
    void shouldResolvePendingReport() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.RESOLVED, "  spam confirmado  ");

        ReportItemResponse response = service.resolve(REPORT_ID, request, MODERATOR);

        assertThat(response.status()).isEqualTo("RESOLVED");
        assertThat(response.reviewedByUserId()).isEqualTo(MODERATOR_ID);
        assertThat(response.reviewedAt()).isNotNull();
        assertThat(response.resolutionNotes()).isEqualTo("spam confirmado");
        assertThat(pending.getStatus()).isEqualTo("RESOLVED");
        assertThat(pending.getReviewedByUserId()).isEqualTo(MODERATOR_ID);
        verify(contentReportJpaRepository).save(pending);
    }

    @Test
    @DisplayName("La bandeja muestra el nombre del moderador que reviso el reporte")
    void shouldNameTheReviewerInTheTray() {
        communityExists();
        ContentReportEntity resolved = report("POST", POST_ID, "RESOLVED");
        resolved.setReviewedByUserId(MODERATOR_ID);
        resolved.setReviewedAt(Instant.parse("2026-01-02T10:00:00Z"));
        resolved.setResolutionNotes("spam confirmado");
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "RESOLVED"))
                .thenReturn(List.of(resolved));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        when(userDisplayNames.resolve(any())).thenReturn(java.util.Map.of(
                MODERATOR_ID, new AuthorSummary("Moderadora Ana", null)));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.RESOLVED, 0, 20), MODERATOR);

        assertThat(response.items().get(0).reviewedByUserId()).isEqualTo(MODERATOR_ID);
        assertThat(response.items().get(0).reviewedByDisplayName()).isEqualTo("Moderadora Ana");
        verify(userDisplayNames).resolve(org.mockito.ArgumentMatchers.argThat(
                ids -> ids != null && ids.contains(MODERATOR_ID)));
    }

    @Test
    @DisplayName("Un reporte pendiente no tiene revisor ni nombre de revisor")
    void shouldLeaveThePendingReviewerEmpty() {
        communityExists();
        when(contentReportJpaRepository.findByCohortIdAndStatusOrderByCreatedAtDesc(COHORT_ID, "PENDING"))
                .thenReturn(List.of(report("POST", POST_ID, "PENDING")));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        ReportPageResponse response = service.list(COHORT_ID, listRequest(ReportStatus.PENDING, 0, 20), MODERATOR);

        assertThat(response.items().get(0).reviewedByUserId()).isNull();
        assertThat(response.items().get(0).reviewedByDisplayName()).isNull();
    }

    @Test
    @DisplayName("Al resolver, la respuesta trae el nombre del moderador que resolvio")
    void shouldNameTheReviewerWhenResolving() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        when(userDisplayNames.resolve(any())).thenReturn(java.util.Map.of(
                MODERATOR_ID, new AuthorSummary("Moderadora Ana", null)));

        ReportItemResponse response = service.resolve(REPORT_ID,
                new ResolveReportRequest(ReportStatus.DISMISSED, "no es spam"), MODERATOR);

        assertThat(response.reviewedByDisplayName()).isEqualTo("Moderadora Ana");
    }

    @Test
    @DisplayName("Permite desestimar un reporte como DISMISSED")
    void shouldDismissPendingReport() {
        ContentReportEntity pending = report("COMMENT", COMMENT_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));

        ResolveReportRequest request = new ResolveReportRequest(ReportStatus.DISMISSED, "no es ofensivo");

        ReportItemResponse response = service.resolve(REPORT_ID, request, MODERATOR);

        assertThat(response.status()).isEqualTo("DISMISSED");
        assertThat(pending.getStatus()).isEqualTo("DISMISSED");
        verify(contentReportJpaRepository).save(pending);
    }

    @Test
    @DisplayName("resolveFromModeration cierra el reporte PENDING con la razon de la accion")
    void shouldResolveFromModerationAction() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        String status = service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "  oculto por spam  ",
                ReportStatus.RESOLVED, MODERATOR);

        assertThat(status).isEqualTo("RESOLVED");
        assertThat(pending.getStatus()).isEqualTo("RESOLVED");
        assertThat(pending.getResolutionNotes()).isEqualTo("oculto por spam");
        assertThat(pending.getReviewedByUserId()).isEqualTo(MODERATOR_ID);
        verify(contentReportJpaRepository).save(pending);
    }

    @Test
    @DisplayName("resolveFromModeration no resuelve el rol ni los nombres: no hace llamadas remotas")
    void shouldNotCallRemoteServicesFromModeration() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));

        service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota", ReportStatus.RESOLVED, MODERATOR);

        verify(cohortAccessGuard).requireRole(ROLE, CohortPermission.MANAGE_REPORTS);
        verify(cohortAccessGuard, never()).require(any(), any(), any());
        verify(userDisplayNames, never()).resolve(any());
    }

    @Test
    @DisplayName("resolveFromModeration con outcome DISMISSED desestima el reporte")
    void shouldDismissFromModerationRestore() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        String status = service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "restaurado, no ofensivo",
                ReportStatus.DISMISSED, MODERATOR);

        assertThat(status).isEqualTo("DISMISSED");
        assertThat(pending.getStatus()).isEqualTo("DISMISSED");
        assertThat(pending.getResolutionNotes()).isEqualTo("restaurado, no ofensivo");
        verify(contentReportJpaRepository).save(pending);
    }

    private void otherPendingReportsOfThePost(final ContentReportEntity... others) {
        when(contentReportJpaRepository.findByCohortIdAndTargetTypeAndTargetIdAndStatus(
                COHORT_ID, "POST", POST_ID, "PENDING")).thenReturn(List.of(others));
    }

    @Test
    @DisplayName("Resolver un reporte cierra con la misma resolucion los demas PENDING del mismo contenido")
    void shouldCloseTheOtherPendingReportsOfTheContentWhenResolving() {
        ContentReportEntity decided = report("POST", POST_ID, "PENDING");
        ContentReportEntity second = report("POST", POST_ID, "PENDING");
        ContentReportEntity third = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(decided));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        // The query may return the decided report too: it must not be closed twice.
        otherPendingReportsOfThePost(decided, second, third);

        service.resolve(REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "  no incumple  "), MODERATOR);

        for (ContentReportEntity other : List.of(second, third)) {
            assertThat(other.getStatus()).isEqualTo("DISMISSED");
            assertThat(other.getResolutionNotes()).isEqualTo("no incumple");
            assertThat(other.getReviewedByUserId()).isEqualTo(MODERATOR_ID);
            assertThat(other.getReviewedAt()).isEqualTo(decided.getReviewedAt());
        }
        verify(contentReportJpaRepository).saveAll(List.of(second, third));
    }

    @Test
    @DisplayName("Resolver un reporte sin otros pendientes del contenido no guarda nada de mas")
    void shouldNotSaveMoreWhenThereAreNoOtherPendingReports() {
        ContentReportEntity decided = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(decided));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        otherPendingReportsOfThePost();

        service.resolve(REPORT_ID, new ResolveReportRequest(ReportStatus.RESOLVED, "spam"), MODERATOR);

        verify(contentReportJpaRepository).save(decided);
        verify(contentReportJpaRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("Una accion de moderacion cierra con su resultado los demas reportes PENDING del contenido")
    void shouldCloseTheOtherPendingReportsOfTheContentFromAModerationAction() {
        ContentReportEntity decided = report("POST", POST_ID, "PENDING");
        ContentReportEntity second = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(decided));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        otherPendingReportsOfThePost(second);

        service.resolveFromModeration(REPORT_ID, ReportTargetType.POST, POST_ID, AUTH,
                "  oculto por spam  ", ReportStatus.RESOLVED, MODERATOR);

        assertThat(decided.getStatus()).isEqualTo("RESOLVED");
        assertThat(second.getStatus()).isEqualTo("RESOLVED");
        assertThat(second.getResolutionNotes()).isEqualTo("oculto por spam");
        assertThat(second.getReviewedByUserId()).isEqualTo(MODERATOR_ID);
        assertThat(second.getReviewedAt()).isEqualTo(decided.getReviewedAt());
        verify(contentReportJpaRepository).saveAll(List.of(second));
    }

    @Test
    @DisplayName("Actuar desde un reporte ya cerrado no lo reescribe, pero cierra los PENDING del contenido")
    void shouldCloseThePendingOnesEvenWhenTheLinkedReportWasAlreadyReviewed() {
        ContentReportEntity reviewed = report("POST", POST_ID, "RESOLVED");
        reviewed.setResolutionNotes("decision original");
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(reviewed));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));
        otherPendingReportsOfThePost(pending);

        service.resolveFromModeration(REPORT_ID, ReportTargetType.POST, POST_ID, AUTH,
                "restaurado", ReportStatus.DISMISSED, MODERATOR);

        assertThat(reviewed.getStatus()).isEqualTo("RESOLVED");
        assertThat(reviewed.getResolutionNotes()).isEqualTo("decision original");
        assertThat(pending.getStatus()).isEqualTo("DISMISSED");
        assertThat(pending.getResolutionNotes()).isEqualTo("restaurado");
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
        verify(contentReportJpaRepository).saveAll(List.of(pending));
    }

    @Test
    @DisplayName("resolveFromModeration rechaza un outcome PENDING o nulo")
    void shouldRejectNonFinalOutcome() {
        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota", ReportStatus.PENDING, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));

        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota", null, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verifyNoInteractions(contentReportJpaRepository);
    }

    @Test
    @DisplayName("resolveFromModeration devuelve intacto un reporte que ya salio de PENDING")
    void shouldLeaveAlreadyReviewedReportUntouched() {
        ContentReportEntity dismissed = report("POST", POST_ID, "DISMISSED");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(dismissed));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        String status = service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "oculto igual",
                ReportStatus.RESOLVED, MODERATOR);

        assertThat(status).isEqualTo("DISMISSED");
        assertThat(dismissed.getResolutionNotes()).isNull();
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("resolveFromModeration lanza 404 cuando el reporte pertenece a otra cohorte")
    void shouldThrow404WhenReportBelongsToAnotherCohort() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));

        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, new ModerationAuthorization(UUID.randomUUID(), ROLE), "nota",
                ReportStatus.RESOLVED, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(cohortAccessGuard);
    }

    @Test
    @DisplayName("resolveFromModeration lanza 422 cuando el reporte apunta a otro contenido")
    void shouldThrow422WhenReportPointsAtAnotherTarget() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("ANSWER", ANSWER_ID, "PENDING")));

        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota",
                ReportStatus.RESOLVED, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verifyNoInteractions(cohortAccessGuard);
    }

    @Test
    @DisplayName("resolveFromModeration lanza 404 cuando el reporte no existe")
    void shouldThrow404WhenResolvingMissingReportFromModeration() {
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota",
                ReportStatus.RESOLVED, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("resolveFromModeration propaga el 403 del guard sin permiso")
    void shouldPropagate403WhenResolvingFromModerationWithoutPermission() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));
        doThrow(CommunityException.accessDenied("sin permiso"))
                .when(cohortAccessGuard).requireRole(ROLE, CohortPermission.MANAGE_REPORTS);

        assertThatThrownBy(() -> service.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, POST_ID, AUTH, "nota",
                ReportStatus.RESOLVED, MODERATOR))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("resolveFromModeration lanza IllegalArgumentException con reportId nulo")
    void shouldRejectNullReportId() {
        assertThatThrownBy(() -> service.resolveFromModeration(
                null, ReportTargetType.POST, POST_ID, AUTH, "nota", ReportStatus.RESOLVED, MODERATOR))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertStatus(final Throwable thrown, final HttpStatus status) {
        assertThat(thrown).isInstanceOf(CommunityException.class);
        assertThat(((CommunityException) thrown).getStatus()).isEqualTo(status);
    }

    @Test
    @DisplayName("resolve autoriza antes de la transaccion y resuelve los nombres despues del commit (issue 111)")
    void shouldAuthorizeBeforeTheTransactionAndResolveTheNamesAfterTheCommit() {
        ContentReportEntity pending = report("POST", POST_ID, "PENDING");
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(Optional.of(pending));
        when(postJpaRepository.findAllById(any())).thenReturn(List.of(post()));

        service.resolve(REPORT_ID, new ResolveReportRequest(ReportStatus.RESOLVED, "nota"), MODERATOR);

        InOrder order = inOrder(cohortAccessGuard, transactionManager, contentReportJpaRepository, userDisplayNames);
        order.verify(cohortAccessGuard).require(COHORT_ID, MODERATOR, CohortPermission.MANAGE_REPORTS);
        order.verify(transactionManager).getTransaction(any());
        order.verify(contentReportJpaRepository).save(pending);
        order.verify(transactionManager).commit(any());
        order.verify(userDisplayNames).resolve(any());
        verify(cohortAccessGuard, org.mockito.Mockito.times(1)).require(any(), any(), any());
    }

    @Test
    @DisplayName("resolve no abre la transaccion cuando el pedido se rechaza antes de escribir")
    void shouldOpenNoTransactionWhenTheRequestIsRejected() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "RESOLVED")));

        assertThatThrownBy(() -> service.resolve(
                REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "nota"), MODERATOR))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(transactionManager, never()).getTransaction(any());
        verify(userDisplayNames, never()).resolve(any());
    }

    @Test
    @DisplayName("resolve revalida dentro de la transaccion: otro moderador resolvio el reporte antes")
    void shouldRejectAReportResolvedByAnotherModeratorAfterTheAuthorization() {
        when(contentReportJpaRepository.findById(REPORT_ID)).thenReturn(
                Optional.of(report("POST", POST_ID, "PENDING")), Optional.of(report("POST", POST_ID, "RESOLVED")));

        assertThatThrownBy(() -> service.resolve(
                REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "nota"), MODERATOR))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
        verify(userDisplayNames, never()).resolve(any());
    }

    @Test
    @DisplayName("resolve revalida dentro de la transaccion: el reporte ya no existe")
    void shouldRejectAReportDeletedAfterTheAuthorization() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")), Optional.empty());

        assertThatThrownBy(() -> service.resolve(
                REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "nota"), MODERATOR))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.NOT_FOUND));

        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("resolve revalida dentro de la transaccion: el reporte cambio de cohorte")
    void shouldRejectAReportMovedToAnotherCohort() {
        ContentReportEntity moved = report("POST", POST_ID, "PENDING");
        moved.setCohortId(UUID.randomUUID());
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")), Optional.of(moved));

        assertThatThrownBy(() -> service.resolve(
                REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "nota"), MODERATOR))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("resolve revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void shouldRejectACommunityTurnedReadOnlyAfterTheAuthorization() {
        when(contentReportJpaRepository.findById(REPORT_ID))
                .thenReturn(Optional.of(report("POST", POST_ID, "PENDING")));
        doNothing().doThrow(CommunityException.communityReadOnly("solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.resolve(
                REPORT_ID, new ResolveReportRequest(ReportStatus.DISMISSED, "nota"), MODERATOR))
                .satisfies(thrown -> assertStatus(thrown, HttpStatus.CONFLICT));

        verify(contentReportJpaRepository, never()).save(any(ContentReportEntity.class));
    }
}
