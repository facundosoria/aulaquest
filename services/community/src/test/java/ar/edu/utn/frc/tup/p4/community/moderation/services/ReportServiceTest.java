package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ReportResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostVisibilityService;
import java.util.Locale;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

class ReportServiceTest {

    private ContentReportJpaRepository contentReportJpaRepository;
    private CohortCommunityJpaRepository cohortCommunityJpaRepository;
    private CohortMembershipPort cohortMembershipPort;
    private PostJpaRepository postJpaRepository;
    private PostAnswerJpaRepository postAnswerJpaRepository;
    private PostCommentJpaRepository postCommentJpaRepository;
    private PostAgentNoteJpaRepository agentNoteJpaRepository;
    private PlatformTransactionManager transactionManager;
    private CohortModeratorAssignmentJpaRepository moderatorAssignments;
    private CourseClient courseClient;
    private CommunityEventPublisher eventPublisher;
    private ReportService reportService;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID OTHER_COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID REPORTER_ID = UUID.randomUUID();
    private static final UUID STUDENT_MODERATOR_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        contentReportJpaRepository = mock(ContentReportJpaRepository.class);
        cohortCommunityJpaRepository = mock(CohortCommunityJpaRepository.class);
        cohortMembershipPort = mock(CohortMembershipPort.class);
        postJpaRepository = mock(PostJpaRepository.class);
        postAnswerJpaRepository = mock(PostAnswerJpaRepository.class);
        postCommentJpaRepository = mock(PostCommentJpaRepository.class);
        agentNoteJpaRepository = mock(PostAgentNoteJpaRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        moderatorAssignments = mock(CohortModeratorAssignmentJpaRepository.class);
        courseClient = mock(CourseClient.class);
        eventPublisher = mock(CommunityEventPublisher.class);

        reportService = new ReportService(
                contentReportJpaRepository,
                cohortCommunityJpaRepository,
                permissionServiceOver(cohortMembershipPort),
                new ReportTargetCohorts(postJpaRepository, postAnswerJpaRepository, postCommentJpaRepository,
                        agentNoteJpaRepository, new PostVisibilityService(mock(ChallengeReleaseService.class),
                                cohortCommunityJpaRepository)),
                transactionManager,
                new ReportCreatedNotices(mock(ContentReportJpaRepository.class), moderatorAssignments, courseClient,
                        eventPublisher)
        );
    }

    // Maps the stubbed membership to a role the way CohortPermissionService does for a student.
    private static CohortPermissionService permissionServiceOver(final CohortMembershipPort port) {
        final CohortPermissionService service = mock(CohortPermissionService.class);
        when(service.resolveRole(any(), any())).thenAnswer(call -> port
                .findRole(call.getArgument(0, UUID.class), call.getArgument(1, UserIdentity.class).userId())
                .map(role -> CommunityRole.valueOf(role.toUpperCase(Locale.ROOT)))
                .orElse(CommunityRole.NONE));
        return service;
    }

    private static CohortCommunityEntity activeCommunity() {
        return new CohortCommunityEntity(UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "ACTIVE");
    }

    private static UserIdentity student() {
        return new UserIdentity(REPORTER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
    }

    @Test
    @DisplayName("Crea un reporte PENDING sobre un POST y persiste la entidad")
    void shouldCreatePendingReportForPostTarget() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostEntity post = PostTestFactory.createWithForum(POST_ID, COHORT_ID, FORUM_ID, UUID.randomUUID(),
                "QUESTION", null, "Titulo", "Contenido", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);
        ReportResponse response = reportService.createReport(COHORT_ID, request, student());

        assertThat(response.id()).isNotNull();
        assertThat(response.cohortId()).isEqualTo(COHORT_ID);
        assertThat(response.targetType()).isEqualTo("POST");
        assertThat(response.targetId()).isEqualTo(POST_ID);
        assertThat(response.reason()).isEqualTo("SPAM");
        assertThat(response.description()).isNull();
        assertThat(response.status()).isEqualTo(ContentReportEntity.STATUS_PENDING);
        assertThat(response.createdAt()).isNotNull();

        ArgumentCaptor<ContentReportEntity> captor = ArgumentCaptor.forClass(ContentReportEntity.class);
        verify(contentReportJpaRepository).saveAndFlush(captor.capture());
        ContentReportEntity saved = captor.getValue();
        assertThat(saved.getCohortId()).isEqualTo(COHORT_ID);
        assertThat(saved.getReporterUserId()).isEqualTo(REPORTER_ID);
        assertThat(saved.getStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("Crea un reporte sobre una ANSWER resolviendo la cohorte a traves de su post")
    void shouldCreateReportForAnswerTarget() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        when(postAnswerJpaRepository.findById(ANSWER_ID)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.ANSWER, ANSWER_ID,
                ReportReason.OFFENSIVE, null);
        ReportResponse response = reportService.createReport(COHORT_ID, request, student());

        assertThat(response.targetType()).isEqualTo("ANSWER");
        assertThat(response.targetId()).isEqualTo(ANSWER_ID);
        verify(contentReportJpaRepository).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Crea un reporte sobre un COMMENT usando la cohorte del propio comentario")
    void shouldCreateReportForCommentTarget() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setCohortId(COHORT_ID);
        comment.setPostId(POST_ID);
        when(postCommentJpaRepository.findById(COMMENT_ID)).thenReturn(Optional.of(comment));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(PostTestFactory.createWithForum(POST_ID,
                COHORT_ID, FORUM_ID, UUID.randomUUID(), "QUESTION", null, "Titulo", "Contenido", false)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.COMMENT, COMMENT_ID,
                ReportReason.INAPPROPRIATE, null);
        ReportResponse response = reportService.createReport(COHORT_ID, request, student());

        assertThat(response.targetType()).isEqualTo("COMMENT");
        verify(contentReportJpaRepository).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Recorta la descripcion cuando el motivo es OTHER")
    void shouldTrimDescriptionWhenReasonIsOther() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID,
                ReportReason.OTHER, "  detalle del problema  ");
        ReportResponse response = reportService.createReport(COHORT_ID, request, student());

        assertThat(response.description()).isEqualTo("detalle del problema");
    }

    @Test
    @DisplayName("Lanza 422 cuando el motivo es OTHER sin descripcion")
    void shouldThrow422WhenReasonOtherWithoutDescription() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID,
                ReportReason.OTHER, "   ");

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        verifyNoInteractions(contentReportJpaRepository);
    }

    @Test
    @DisplayName("Lanza 409 cuando el usuario ya tiene un reporte PENDING sobre el mismo contenido")
    void shouldThrow409WhenDuplicatePendingReport() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));
        when(contentReportJpaRepository.existsByReporterUserIdAndTargetTypeAndTargetIdAndStatus(
                REPORTER_ID, "POST", POST_ID, "PENDING")).thenReturn(true);

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 404 cuando el contenido reportado no existe")
    void shouldThrow404WhenTargetDoesNotExist() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.empty());

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Lanza 404 cuando el contenido pertenece a otra cohorte")
    void shouldThrow404WhenTargetBelongsToAnotherCohort() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, OTHER_COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Lanza 404 cuando el POST reportado esta borrado logicamente")
    void shouldThrow404WhenPostIsSoftDeleted() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, true)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 404 cuando la ANSWER reportada esta borrada logicamente")
    void shouldThrow404WhenAnswerIsSoftDeleted() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setDeleted(true);
        when(postAnswerJpaRepository.findById(ANSWER_ID)).thenReturn(Optional.of(answer));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.ANSWER, ANSWER_ID,
                ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(postJpaRepository);
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 404 cuando la ANSWER reportada pertenece a un POST borrado logicamente")
    void shouldThrow404WhenAnswerParentPostIsSoftDeleted() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        when(postAnswerJpaRepository.findById(ANSWER_ID)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, true)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.ANSWER, ANSWER_ID,
                ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 404 cuando el COMMENT reportado esta borrado logicamente")
    void shouldThrow404WhenCommentIsSoftDeleted() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostCommentEntity comment = new PostCommentEntity();
        comment.setId(COMMENT_ID);
        comment.setCohortId(COHORT_ID);
        comment.setPostId(POST_ID);
        comment.setDeleted(true);
        when(postCommentJpaRepository.findById(COMMENT_ID)).thenReturn(Optional.of(comment));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.COMMENT, COMMENT_ID,
                ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 404 cuando la comunidad de la cohorte no existe")
    void shouldThrow404WhenCommunityDoesNotExist() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Lanza 409 community-read-only cuando la comunidad es de solo lectura")
    void shouldThrow409WhenCommunityIsReadOnly() {
        CohortCommunityEntity readOnly = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "READ_ONLY");
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(readOnly));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("Lanza 403 cuando el alumno no pertenece a la cohorte")
    void shouldThrow403WhenStudentIsNotMember() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.empty());

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("Permite a ADMIN y GESTOR globales reportar sin consultar membresia")
    void shouldAllowPlatformAdminWithoutCohortMembership() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);
        UserIdentity gestor = new UserIdentity(REPORTER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("GESTOR"));

        ReportResponse response = reportService.createReport(COHORT_ID, request, gestor);

        assertThat(response.status()).isEqualTo("PENDING");
        verifyNoInteractions(cohortMembershipPort);
    }

    @Test
    @DisplayName("Lanza 403 a un PROFESSOR global que no pertenece a la cohorte (issue #20)")
    void shouldThrow403WhenGlobalProfessorIsNotMember() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.create(POST_ID, COHORT_ID, UUID.randomUUID(), "QUESTION", null, false)));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.empty());

        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);
        UserIdentity professor = new UserIdentity(REPORTER_ID, TestOrganizations.ORGANIZATION_ID, Set.of("PROFESSOR"));

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, professor))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Lanza 403 cuando no hay usuario autenticado")
    void shouldThrow403WhenUserIsNull() {
        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, null))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    private void givenReportablePost() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.of("STUDENT"));
        PostEntity post = PostTestFactory.createWithForum(POST_ID, COHORT_ID, FORUM_ID, UUID.randomUUID(),
                "QUESTION", null, "Titulo", "Contenido", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
    }

    private static CreateReportRequest postReport() {
        return new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.SPAM, null);
    }

    @Test
    @DisplayName("Consulta la membresia antes de abrir la transaccion y no la consulta dentro (issue 111)")
    void shouldResolveTheMembershipBeforeTheTransaction() {
        givenReportablePost();

        reportService.createReport(COHORT_ID, postReport(), student());

        InOrder order = inOrder(cohortMembershipPort, transactionManager, contentReportJpaRepository);
        order.verify(cohortMembershipPort).findRole(COHORT_ID, REPORTER_ID);
        order.verify(transactionManager).getTransaction(any());
        order.verify(contentReportJpaRepository).saveAndFlush(any(ContentReportEntity.class));
        verify(cohortMembershipPort, org.mockito.Mockito.times(1)).findRole(any(), any());
    }

    @Test
    @DisplayName("No abre la transaccion ni lee el contenido si el alumno no es miembro")
    void shouldOpenNoTransactionWhenTheStudentIsNotMember() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(transactionManager, never()).getTransaction(any());
        verifyNoInteractions(postJpaRepository);
    }

    @Test
    @DisplayName("La membresia se comprueba antes que la descripcion obligatoria de OTHER")
    void shouldReportTheMissingMembershipBeforeTheMissingDescription() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.empty());
        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, POST_ID, ReportReason.OTHER, null);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, request, student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void shouldRejectACommunityTurnedReadOnlyAfterTheMembershipCheck() {
        givenReportablePost();
        CohortCommunityEntity readOnly = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort", "READ_ONLY");
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID))
                .thenReturn(Optional.of(activeCommunity()), Optional.of(readOnly));

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Revalida dentro de la transaccion: el contenido se borro despues de la membresia")
    void shouldRejectContentDeletedAfterTheMembershipCheck() {
        givenReportablePost();
        PostEntity deleted = PostTestFactory.createWithForum(POST_ID, COHORT_ID, FORUM_ID, UUID.randomUUID(),
                "QUESTION", null, "Titulo", "Contenido", true);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(deleted));

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        verify(contentReportJpaRepository, never()).saveAndFlush(any(ContentReportEntity.class));
    }

    @Test
    @DisplayName("Crear un reporte publica COMMUNITY_REPORT_CREATED a cada moderador de la cohorte")
    void shouldPublishTheEventToEveryModeratorWhenTheReportIsCreated() {
        givenReportablePost();
        givenModerators();

        ReportResponse response = reportService.createReport(COHORT_ID, postReport(), student());

        ArgumentCaptor<ContentReportEntity> report = ArgumentCaptor.forClass(ContentReportEntity.class);
        verify(eventPublisher).reportCreated(report.capture(), org.mockito.ArgumentMatchers.eq(STUDENT_MODERATOR_ID));
        verify(eventPublisher).reportCreated(report.getValue(), PROFESSOR_ID);
        assertThat(report.getValue().getId()).isEqualTo(response.id());
    }

    @Test
    @DisplayName("Consulta tpi-course antes de abrir la transaccion y publica dentro de ella, despues de guardar")
    void shouldCallTheCourseBeforeTheTransactionAndPublishInsideIt() {
        givenReportablePost();
        givenModerators();

        reportService.createReport(COHORT_ID, postReport(), student());

        InOrder order = inOrder(courseClient, transactionManager, contentReportJpaRepository, eventPublisher);
        order.verify(courseClient).getActiveReportManagers(COHORT_ID, TestOrganizations.ORGANIZATION_ID);
        order.verify(transactionManager).getTransaction(any());
        order.verify(contentReportJpaRepository).saveAndFlush(any(ContentReportEntity.class));
        order.verify(eventPublisher, times(2)).reportCreated(any(), any());
        order.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("No publica cuando el reporte es un duplicado PENDING")
    void shouldNotPublishWhenTheReportIsADuplicate() {
        givenReportablePost();
        givenModerators();
        when(contentReportJpaRepository.existsByReporterUserIdAndTargetTypeAndTargetIdAndStatus(
                REPORTER_ID, "POST", POST_ID, "PENDING")).thenReturn(true);

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("No publica cuando falla el guardado del reporte")
    void shouldNotPublishWhenTheReportCannotBeSaved() {
        givenReportablePost();
        givenModerators();
        doThrow(new DataIntegrityViolationException("uq_content_reports_one_pending"))
                .when(contentReportJpaRepository).saveAndFlush(any(ContentReportEntity.class));

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("No publica ni consulta los moderadores cuando el usuario no es miembro")
    void shouldNotResolveModeratorsWhenTheUserIsNotMember() {
        when(cohortCommunityJpaRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(activeCommunity()));
        when(cohortMembershipPort.findRole(COHORT_ID, REPORTER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reportService.createReport(COHORT_ID, postReport(), student()))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(courseClient, moderatorAssignments, eventPublisher);
    }

    private void givenModerators() {
        when(moderatorAssignments.findActiveStudentUserIds(any(), any())).thenReturn(List.of(STUDENT_MODERATOR_ID));
        when(courseClient.getActiveReportManagers(COHORT_ID, TestOrganizations.ORGANIZATION_ID)).thenReturn(Set.of(PROFESSOR_ID));
    }
}
