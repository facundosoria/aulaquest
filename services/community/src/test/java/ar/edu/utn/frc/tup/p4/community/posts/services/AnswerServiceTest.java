package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteRequestService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

@SuppressWarnings("PMD.CommentSize")
class AnswerServiceTest {

    private PostJpaRepository postJpaRepository;
    private PostAnswerJpaRepository answerRepository;
    private PostVisibilityService postVisibilityService;
    private PlatformTransactionManager transactionManager;
    private CommunityEventPublisher communityEventPublisher;
    private CohortPermissionService cohortPermissionService;
    private ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService moderationAuditService;
    private ContentRevisionService contentRevisionService;
    private EditWindow editWindow;
    private AgentNoteRequestService agentNoteRequestService;
    private AnswerService answerService;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID ANSWERER_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        postJpaRepository = mock(PostJpaRepository.class);
        answerRepository = mock(PostAnswerJpaRepository.class);
        postVisibilityService = mock(PostVisibilityService.class);
        transactionManager = mock(PlatformTransactionManager.class);
        communityEventPublisher = mock(CommunityEventPublisher.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        moderationAuditService = mock(
                ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService.class);
        contentRevisionService = mock(ContentRevisionService.class);
        editWindow = mock(EditWindow.class);
        agentNoteRequestService = mock(AgentNoteRequestService.class);

        answerService = new AnswerService(
                postJpaRepository,
                answerRepository,
                postVisibilityService,
                new ForumMessageEvents(communityEventPublisher, agentNoteRequestService, mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class)),
                cohortPermissionService,
                moderationAuditService,
                contentRevisionService,
                editWindow,
               
                transactionManager
        );

        when(postVisibilityService.canViewPostThread(any(), any())).thenReturn(true);
        when(answerRepository.findByIdForUpdate(any())).thenAnswer(inv ->
                answerRepository.findById(inv.getArgument(0)));
        when(answerRepository.findPostIdById(any())).thenAnswer(inv ->
                answerRepository.findById(inv.getArgument(0))
                        .filter(a -> !a.isDeleted())
                        .map(PostAnswerEntity::getPostId));
    }

    private void stubPost(final PostEntity post) {
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.ofNullable(post));
        when(postJpaRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.ofNullable(post));
    }

    private PostEntity createPost(String status, boolean isDeleted) {
        PostEntity post = PostTestFactory.createWithForum(
                POST_ID, COHORT_ID, FORUM_ID, AUTHOR_ID, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", isDeleted
        );
        post.setStatus(status);
        return post;
    }

    @Test
    @DisplayName("Crea respuesta y delega el aviso en el publisher cuando el actor es distinto al autor")
    void shouldCreateAnswerAndDelegateEventWhenActorIsDifferentFromAuthor() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.incrementAndGetAnswersCount(POST_ID)).thenReturn(1);

        CreateAnswerRequest request = new CreateAnswerRequest("Debes verificar que el objeto no sea nulo antes de invocarlo.");
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        PostAnswerResponse response = answerService.createAnswer(POST_ID, request, user);

        assertThat(response).isNotNull();
        assertThat(response.postId()).isEqualTo(POST_ID);
        assertThat(response.authorUserId()).isEqualTo(ANSWERER_ID);
        assertThat(response.contentMarkdown()).isEqualTo(request.contentMarkdown());
        assertThat(response.score()).isZero();
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.isAccepted()).isFalse();
        assertThat(response.isTeacherValidated()).isFalse();
        assertThat(response.isHidden()).isFalse();
        assertThat(response.isDeleted()).isFalse();
        assertThat(response.comments()).isEmpty();

        verify(answerRepository).save(any(PostAnswerEntity.class));
        verify(postJpaRepository).incrementAndGetAnswersCount(POST_ID);

        ArgumentCaptor<PostAnswerEntity> publishedAnswer = ArgumentCaptor.forClass(PostAnswerEntity.class);
        verify(communityEventPublisher).answerReceived(eq(post), publishedAnswer.capture());

        assertThat(publishedAnswer.getValue().getId()).isEqualTo(response.id());
        assertThat(publishedAnswer.getValue().getPostId()).isEqualTo(POST_ID);
        assertThat(publishedAnswer.getValue().getAuthorUserId()).isEqualTo(ANSWERER_ID);
    }

    @Test
    @DisplayName("Delega tambien la respuesta del autor sobre su propia pregunta al publisher")
    void shouldDelegateEventEvenWhenQuestionAuthorAnswersOwnQuestion() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.incrementAndGetAnswersCount(POST_ID)).thenReturn(1);

        CreateAnswerRequest request = new CreateAnswerRequest("Ya lo pude resolver yo mismo.");
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        PostAnswerResponse response = answerService.createAnswer(POST_ID, request, authorUser);

        assertThat(response).isNotNull();
        verify(answerRepository).save(any(PostAnswerEntity.class));
        verify(postJpaRepository).incrementAndGetAnswersCount(POST_ID);

        // El auto-aviso se suprime dentro del publisher, no en el servicio.
        ArgumentCaptor<PostAnswerEntity> publishedAnswer = ArgumentCaptor.forClass(PostAnswerEntity.class);
        verify(communityEventPublisher).answerReceived(eq(post), publishedAnswer.capture());
        assertThat(publishedAnswer.getValue().getAuthorUserId()).isEqualTo(AUTHOR_ID);
    }

    @Test
    @DisplayName("Permite a ADMIN y GESTOR globales responder sin consultar membresia")
    void shouldAllowPlatformAdminToAnswerWithoutCohortMembership() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetAnswersCount(POST_ID)).thenReturn(1);

        CreateAnswerRequest request = new CreateAnswerRequest("Respuesta de la administracion.");
        UserIdentity admin = new UserIdentity(ANSWERER_ID, Set.of("ADMIN"));
        when(cohortPermissionService.resolveRole(COHORT_ID, admin)).thenReturn(CommunityRole.ADMIN);

        PostAnswerResponse response = answerService.createAnswer(POST_ID, request, admin);

        assertThat(response).isNotNull();
        verify(answerRepository).save(any(PostAnswerEntity.class));
    }

    @Test
    @DisplayName("Lanza 403 a un PROFESSOR global que no pertenece a la cohorte (issue #20)")
    void shouldThrow403WhenGlobalProfessorIsNotMemberOfCohort() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(postJpaRepository.incrementAndGetAnswersCount(POST_ID)).thenReturn(1);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.NONE);

        CreateAnswerRequest request = new CreateAnswerRequest("Respuesta en una cohorte ajena.");
        UserIdentity professor = new UserIdentity(ANSWERER_ID, Set.of("PROFESSOR"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, professor))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(answerRepository);
    }

    @Test
    @DisplayName("Lanza 403 access-denied si un alumno no pertenece a la cohorte")
    void shouldThrow403WhenStudentIsNotMemberOfCohort() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.NONE);

        CreateAnswerRequest request = new CreateAnswerRequest("Mi respuesta...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                });

        verifyNoInteractions(answerRepository);
        verifyNoInteractions(communityEventPublisher);
    }

    @Test
    @DisplayName("Lanza 409 community-read-only si la comunidad esta archivada")
    void shouldThrow409WhenCommunityIsReadOnly() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        CreateAnswerRequest request = new CreateAnswerRequest("Intento responder...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getMessage()).containsIgnoringCase("solo lectura");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLOSED", "DUPLICATE", "LOCKED"})
    @DisplayName("Lanza 409 conflict ante estados bloqueantes CLOSED, DUPLICATE o LOCKED")
    void shouldThrow409WhenPostStatusIsBlocking(String blockingStatus) {
        PostEntity post = createPost(blockingStatus, false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);

        CreateAnswerRequest request = new CreateAnswerRequest("Intento responder a post bloqueado...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    @Test
    @DisplayName("Lanza 404 not-found si la publicacion no existe")
    void shouldThrow404WhenPostDoesNotExist() {
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.empty());

        CreateAnswerRequest request = new CreateAnswerRequest("Texto...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("Lanza 404 not-found si la publicacion tiene soft delete")
    void shouldThrow404WhenPostIsSoftDeleted() {
        PostEntity post = createPost("OPEN", true);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        CreateAnswerRequest request = new CreateAnswerRequest("Texto...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("Lanza 404 not-found si la publicacion no es visible para el usuario")
    void shouldThrow404WhenPostIsNotVisibleToUser() {
        PostEntity post = createPost("HIDDEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        CreateAnswerRequest request = new CreateAnswerRequest("Texto...");
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, request, student))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("updateAnswer throws NotFound when answer is missing or deleted")
    void updateAnswer_notFound() {
        UUID answerId = UUID.randomUUID();
        when(answerRepository.findById(answerId)).thenReturn(Optional.empty());

        UpdateAnswerRequest req = new UpdateAnswerRequest("Updated text");
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Respuesta no encontrada");

        PostAnswerEntity deletedAnswer = new PostAnswerEntity();
        deletedAnswer.setDeleted(true);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(deletedAnswer));

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Respuesta no encontrada");
    }

    @Test
    @DisplayName("updateAnswer throws NotFound when parent post is missing or deleted")
    void updateAnswer_parentPostMissingOrDeleted() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.empty());

        UpdateAnswerRequest req = new UpdateAnswerRequest("Updated text");
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");

        PostEntity deletedPost = createPost("OPEN", true);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(deletedPost));

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Publicacion no encontrada");
    }

    @Test
    @DisplayName("updateAnswer throws Conflict when post is LOCKED and caller is non-staff")
    void updateAnswer_lockedPost_nonStaff_throwsConflict() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("LOCKED", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Updated text");
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("esta bloqueada y no admite modificaciones");
    }

    @Test
    @DisplayName("updateAnswer allows author to update markdown when post is not locked")
    void updateAnswer_author_success() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("Old markdown");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        UpdateAnswerRequest req = new UpdateAnswerRequest("New markdown");
        PostAnswerResponse response = answerService.updateAnswer(answerId, req, user);

        assertThat(response.contentMarkdown()).isEqualTo("New markdown");
        assertThat(answer.getContentMarkdown()).isEqualTo("New markdown");
        verify(answerRepository).save(answer);
        verify(moderationAuditService, never()).recordAudit(any());
        verify(contentRevisionService).record(COHORT_ID, ReportTargetType.ANSWER, answerId, ANSWERER_ID,
                new ContentVersion(null, "Old markdown"));
    }

    @Test
    @DisplayName("updateAnswer does not record a revision when the content does not change")
    void updateAnswer_sameContent_recordsNoRevision() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("Same markdown");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.updateAnswer(answerId, new UpdateAnswerRequest("Same markdown"), user);

        verifyNoInteractions(contentRevisionService);
    }

    @Test
    @DisplayName("updateAnswer allows professor to update third-party answer with reason and audit")
    void updateAnswer_professor_thirdParty_success() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("Original text");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("LOCKED", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID profId = UUID.randomUUID();
        UserIdentity profUser = new UserIdentity(profId, Set.of("PROFESSOR"));
        when(cohortPermissionService.resolveRole(COHORT_ID, profUser)).thenReturn(CommunityRole.PROFESSOR);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Teacher corrected text", "Moderation correction");
        PostAnswerResponse response = answerService.updateAnswer(answerId, req, profUser);

        assertThat(response.contentMarkdown()).isEqualTo("Teacher corrected text");
        verify(answerRepository).save(answer);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry> captor =
                ArgumentCaptor.forClass(ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.cohortId()).isEqualTo(COHORT_ID);
        assertThat(entry.user()).isEqualTo(profUser);
        assertThat(entry.role()).isEqualTo(CommunityRole.PROFESSOR);
        assertThat(entry.action()).isEqualTo("EDIT_BODY");
        assertThat(entry.targetType()).isEqualTo("ANSWER");
        assertThat(entry.targetId()).isEqualTo(answerId);
        assertThat(entry.reason()).isEqualTo("Moderation correction");
        assertThat(entry.before()).isEqualTo("Original text");
        assertThat(entry.after()).isEqualTo("Teacher corrected text");
    }

    @Test
    @DisplayName("updateAnswer throws validation error when third-party edit lacks reason")
    void updateAnswer_thirdPartyWithoutReason_throwsValidation() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID profId = UUID.randomUUID();
        UserIdentity profUser = new UserIdentity(profId, Set.of("PROFESSOR"));
        when(cohortPermissionService.resolveRole(COHORT_ID, profUser)).thenReturn(CommunityRole.PROFESSOR);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Teacher text", null);
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, profUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("reason");
    }

    @Test
    @DisplayName("updateAnswer throws AccessDenied before reason check when student attempts third-party edit without reason")
    void updateAnswer_studentModeratorWithoutReason_throwsAccessDeniedBeforeValidation() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID modId = UUID.randomUUID();
        UserIdentity modUser = new UserIdentity(modId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Moderator modified text", null);
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar el contenido");
    }

    @Test
    @DisplayName("updateAnswer throws Conflict before reason check when post is locked and caller is not staff")
    void updateAnswer_lockedPostWithoutReason_throwsConflictBeforeValidation() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("LOCKED", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID studentId = UUID.randomUUID();
        UserIdentity studentUser = new UserIdentity(studentId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, studentUser)).thenReturn(CommunityRole.STUDENT);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Student modified text", null);
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, studentUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("La publicacion esta bloqueada y no admite modificaciones");
    }

    @Test
    @DisplayName("updateAnswer throws AccessDenied when student moderator attempts to edit third-party answer")
    void updateAnswer_studentModerator_thirdParty_throwsAccessDenied() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID modId = UUID.randomUUID();
        UserIdentity modUser = new UserIdentity(modId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        UpdateAnswerRequest req = new UpdateAnswerRequest("Moderator modified text", "Trying to moderate");
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para modificar el contenido");
    }

    @Test
    @DisplayName("updateAnswer throws validation error when content is blank")
    void updateAnswer_blankContent_throwsValidation() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        UpdateAnswerRequest req = new UpdateAnswerRequest("   ");
        assertThatThrownBy(() -> answerService.updateAnswer(answerId, req, user))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("content_markdown must not be blank");
    }

    @Test
    @DisplayName("deleteAnswer allows author to soft delete their own answer")
    void deleteAnswer_author_success() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.deleteAnswer(answerId, user);

        assertThat(answer.isDeleted()).isTrue();
        verify(answerRepository).save(answer);
        verify(postJpaRepository).decrementAndGetAnswersCount(POST_ID);
    }

    @Test
    @DisplayName("deleteAnswer revalida bajo lock: moderacion oculto la respuesta despues de los chequeos")
    void deleteAnswer_rejectsAnAnswerHiddenAfterTheChecks() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity visible = new PostAnswerEntity();
        visible.setId(answerId);
        visible.setPostId(POST_ID);
        visible.setAuthorUserId(ANSWERER_ID);
        PostAnswerEntity hidden = new PostAnswerEntity();
        hidden.setId(answerId);
        hidden.setPostId(POST_ID);
        hidden.setAuthorUserId(ANSWERER_ID);
        hidden.setHidden(true);
        // doReturn: the setUp stub of findByIdForUpdate reads findById, and when() would stub that one instead.
        doReturn(Optional.of(visible)).when(answerRepository).findById(answerId);
        doReturn(Optional.of(hidden)).when(answerRepository).findByIdForUpdate(answerId);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewHiddenContent(any(), any())).thenReturn(true);
        doThrow(CommunityException.conflict("El contenido fue ocultado por moderacion y no puede editarse"))
                .when(postVisibilityService).requireEditable(any(), eq(true), any());

        assertThatThrownBy(() -> answerService.deleteAnswer(answerId, user))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT));

        assertThat(hidden.isDeleted()).isFalse();
        verify(answerRepository, never()).save(any());
        verify(postJpaRepository, never()).decrementAndGetAnswersCount(any());
    }

    @Test
    @DisplayName("deleteAnswer allows professor to soft delete third-party answer")
    void deleteAnswer_professor_success() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID profId = UUID.randomUUID();
        UserIdentity profUser = new UserIdentity(profId, Set.of("PROFESSOR"));
        when(cohortPermissionService.resolveRole(COHORT_ID, profUser)).thenReturn(CommunityRole.PROFESSOR);

        answerService.deleteAnswer(answerId, profUser);

        assertThat(answer.isDeleted()).isTrue();
        verify(answerRepository).save(answer);
        verify(postJpaRepository).decrementAndGetAnswersCount(POST_ID);
    }

    @Test
    @DisplayName("deleteAnswer throws AccessDenied when student moderator attempts to delete third-party answer")
    void deleteAnswer_studentModerator_throwsAccessDenied() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));

        UUID modId = UUID.randomUUID();
        UserIdentity modUser = new UserIdentity(modId, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, modUser)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        assertThatThrownBy(() -> answerService.deleteAnswer(answerId, modUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("No tienes permisos para eliminar esta respuesta");
        verify(postJpaRepository, never()).decrementAndGetAnswersCount(any());
    }

    @Test
    @DisplayName("acceptAnswer accepts unaccepted answer and publishes event")
    void acceptAnswer_success_acceptsUnacceptedAnswer_andPublishesEvent() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setAccepted(false);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);
        when(answerRepository.findByPostIdAndIsAcceptedTrue(POST_ID)).thenReturn(Optional.empty());

        UUID result = answerService.acceptAnswer(answerId, authorUser);

        assertThat(result).isEqualTo(POST_ID);
        assertThat(answer.isAccepted()).isTrue();
        verify(answerRepository).save(answer);
        verify(communityEventPublisher).answerAccepted(post, answer, AUTHOR_ID);
    }

    @Test
    @DisplayName("acceptAnswer toggles off already accepted answer without event")
    void acceptAnswer_success_togglesOff_alreadyAcceptedAnswer_noEvent() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setAccepted(true);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        UUID result = answerService.acceptAnswer(answerId, authorUser);

        assertThat(result).isEqualTo(POST_ID);
        assertThat(answer.isAccepted()).isFalse();
        verify(answerRepository).save(answer);
        verify(communityEventPublisher, never()).answerAccepted(any(), any(), any());
    }

    @Test
    @DisplayName("acceptAnswer replaces previously accepted answer, unmarking previous first")
    void acceptAnswer_success_replacesPreviouslyAcceptedAnswer() {
        UUID answerAId = UUID.randomUUID();
        PostAnswerEntity answerA = new PostAnswerEntity();
        answerA.setId(answerAId);
        answerA.setPostId(POST_ID);
        answerA.setAuthorUserId(UUID.randomUUID());
        answerA.setAccepted(true);
        answerA.setDeleted(false);

        UUID answerBId = UUID.randomUUID();
        PostAnswerEntity answerB = new PostAnswerEntity();
        answerB.setId(answerBId);
        answerB.setPostId(POST_ID);
        answerB.setAuthorUserId(ANSWERER_ID);
        answerB.setAccepted(false);
        answerB.setDeleted(false);

        when(answerRepository.findById(answerBId)).thenReturn(Optional.of(answerB));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);
        when(answerRepository.findByPostIdAndIsAcceptedTrue(POST_ID)).thenReturn(Optional.of(answerA));

        UUID result = answerService.acceptAnswer(answerBId, authorUser);

        assertThat(result).isEqualTo(POST_ID);
        assertThat(answerA.isAccepted()).isFalse();
        verify(answerRepository).saveAndFlush(answerA);
        assertThat(answerB.isAccepted()).isTrue();
        verify(answerRepository).save(answerB);
        verify(communityEventPublisher).answerAccepted(post, answerB, AUTHOR_ID);
    }

    @Test
    @DisplayName("acceptAnswer throws CommunityException when question author attempts to accept their own answer")
    void acceptAnswer_success_selfAnswer() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setAccepted(false);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus().value()).isEqualTo(422);
                    assertThat(ce.getCode()).isEqualTo(ErrorCode.COMMUNITY_SELF_ACCEPTANCE);
                });
    }

    @Test
    @DisplayName("acceptAnswer allows unmarking (toggle off) even for own previously accepted answer")
    void acceptAnswer_toggleOff_allowsOwnAnswer() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setAccepted(true);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        UUID result = answerService.acceptAnswer(answerId, authorUser);

        assertThat(result).isEqualTo(POST_ID);
        assertThat(answer.isAccepted()).isFalse();
        verify(answerRepository).save(answer);
    }

    @Test
    @DisplayName("acceptAnswer throws AccessDenied when non-author attempts acceptance")
    void acceptAnswer_throwsAccessDenied_whenUserIsNotQuestionAuthor() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity nonAuthor = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, nonAuthor))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ce.getMessage()).contains("Solo el autor de la pregunta");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws AccessDenied when user has no access to cohort")
    void acceptAnswer_throwsAccessDenied_whenUserHasNoCohortAccess() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ce.getMessage()).contains("No tienes acceso a esta comunidad");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws Conflict when post is locked")
    void acceptAnswer_throwsConflict_whenPostIsLocked() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("LOCKED", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getMessage()).contains("bloqueada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws Conflict when community is read-only")
    void acceptAnswer_throwsConflict_whenCommunityIsReadOnly() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        doThrow(CommunityException.conflict("Comunidad en solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when answer does not exist")
    void acceptAnswer_throwsNotFound_whenAnswerDoesNotExist() {
        UUID answerId = UUID.randomUUID();
        when(answerRepository.findById(answerId)).thenReturn(Optional.empty());

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("Respuesta no encontrada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when answer is soft-deleted")
    void acceptAnswer_throwsNotFound_whenAnswerIsDeleted() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(true);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("Respuesta no encontrada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when post does not exist")
    void acceptAnswer_throwsNotFound_whenPostDoesNotExist() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        stubPost(null);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("Publicacion no encontrada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when post is soft-deleted")
    void acceptAnswer_throwsNotFound_whenPostIsDeleted() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", true);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("Publicacion no encontrada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws Conflict when post is not of type QUESTION")
    void acceptAnswer_throwsConflict_whenPostIsNotQuestion() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        post.setPostType("CHALLENGE_RESOLUTION");
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getMessage()).contains("Solo las preguntas admiten una respuesta aceptada");
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when post thread is not visible to user")
    void acceptAnswer_throwsNotFound_whenPostThreadNotVisible() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when answer is soft-deleted while waiting on lock")
    void acceptAnswer_throwsNotFound_whenAnswerSoftDeletedUnderLock() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));

        PostAnswerEntity deletedAnswer = new PostAnswerEntity();
        deletedAnswer.setId(answerId);
        deletedAnswer.setPostId(POST_ID);
        deletedAnswer.setDeleted(true);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(deletedAnswer));

        PostEntity post = createPost("OPEN", false);
        stubPost(post);

        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ce.getMessage()).contains("Respuesta no encontrada");
                });
    }

    // ==========================================
    // Remote checks happen before the row locks (issue #110)
    // ==========================================

    private PostAnswerEntity answerOf(final UUID answerId) {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setAccepted(false);
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        return answer;
    }

    @Test
    @DisplayName("acceptAnswer checks visibility and resolves the role before locking the post")
    void acceptAnswer_checksVisibilityAndRoleBeforeLockingPost() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        PostEntity post = createPost("OPEN", false);
        stubPost(post);
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        answerService.acceptAnswer(answerId, authorUser);

        InOrder order = inOrder(postVisibilityService, cohortPermissionService, postJpaRepository);
        order.verify(postVisibilityService).canViewPostThread(post, authorUser);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, authorUser);
        order.verify(postJpaRepository).findByIdForUpdate(POST_ID);
    }

    @Test
    @DisplayName("acceptAnswer does not lock the post when the user has no access to the cohort")
    void acceptAnswer_doesNotLockPost_whenUserHasNoCohortAccess() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        stubPost(createPost("OPEN", false));
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class);

        verify(postJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("acceptAnswer does not resolve the role of a non-author")
    void acceptAnswer_doesNotResolveRole_whenUserIsNotQuestionAuthor() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        stubPost(createPost("OPEN", false));
        UserIdentity nonAuthor = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, nonAuthor))
                .isInstanceOf(CommunityException.class);

        verify(cohortPermissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("acceptAnswer checks the read-only mode again once the post is locked")
    void acceptAnswer_recheckReadOnlyInsideTransaction() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        stubPost(createPost("OPEN", false));
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(answerRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("acceptAnswer rejects a post whose cohort changed after the role was resolved")
    void acceptAnswer_rejectsPostMovedToAnotherCohort() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        PostEntity moved = createPost("OPEN", false);
        moved.setCohortId(UUID.randomUUID());
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(postJpaRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(moved));
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("acceptAnswer rejects the user when the question author changed under the lock")
    void acceptAnswer_rejectsAuthorChangedUnderLock() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        PostEntity reassigned = createPost("OPEN", false);
        reassigned.setAuthorUserId(ANSWERER_ID);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(postJpaRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(reassigned));
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(answerRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("acceptAnswer throws NotFound when the answer belongs to another post under the lock")
    void acceptAnswer_throwsNotFound_whenAnswerBelongsToAnotherPost() {
        UUID answerId = UUID.randomUUID();
        answerOf(answerId);
        PostAnswerEntity foreign = new PostAnswerEntity();
        foreign.setId(answerId);
        foreign.setPostId(UUID.randomUUID());
        foreign.setDeleted(false);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(foreign));
        stubPost(createPost("OPEN", false));
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.acceptAnswer(answerId, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private PostAnswerEntity storedAnswer(final UUID answerId, final UUID authorId) {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(authorId);
        answer.setContentMarkdown("Old markdown");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        return answer;
    }

    @Test
    @DisplayName("createAnswer resuelve visibilidad y rol antes de abrir la transaccion y no los pide dentro (issue 111)")
    void createAnswer_resolvesVisibilityAndRoleBeforeTheTransaction() {
        PostEntity post = createPost("OPEN", false);
        stubPost(post);
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.createAnswer(POST_ID, new CreateAnswerRequest("Una respuesta"), user);

        InOrder order = inOrder(postVisibilityService, cohortPermissionService, transactionManager, answerRepository);
        order.verify(postVisibilityService).canViewPostThread(post, user);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(transactionManager).getTransaction(any());
        order.verify(answerRepository).save(any(PostAnswerEntity.class));
        verify(cohortPermissionService, times(1)).resolveRole(any(), any());
        verify(postVisibilityService, times(1)).canViewPostThread(any(), any());
    }

    @Test
    @DisplayName("createAnswer pasa el rol resuelto al pedido de nota del agente en vez de resolverlo dentro")
    void createAnswer_passesTheResolvedRoleToTheAgentNote() {
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT_MODERATOR);

        answerService.createAnswer(POST_ID, new CreateAnswerRequest("@agente ayuda"), user);

        verify(agentNoteRequestService).onNewMessage(any(), eq(user), eq(CommunityRole.STUDENT_MODERATOR));
    }

    @Test
    @DisplayName("createAnswer no abre la transaccion cuando el acceso se rechaza")
    void createAnswer_opensNoTransactionWhenAccessIsRejected() {
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class);

        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    @DisplayName("createAnswer revalida dentro de la transaccion: el post se elimino")
    void createAnswer_rejectsAPostDeletedAfterTheChecks() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post), Optional.of(createPost("OPEN", true)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("createAnswer revalida dentro de la transaccion: moderacion oculto el post")
    void createAnswer_rejectsAPostHiddenAfterTheChecks() {
        PostEntity post = createPost("OPEN", false);
        stubPost(post);
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.hidesFrom(post, user)).thenReturn(true);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("createAnswer revalida dentro de la transaccion: el post paso a CLOSED")
    void createAnswer_rejectsAPostClosedAfterTheChecks() {
        PostEntity open = createPost("OPEN", false);
        PostEntity closed = createPost("CLOSED", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(open), Optional.of(closed));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("createAnswer revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void createAnswer_rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("createAnswer rechaza un post que cambio de cohorte despues de autorizar")
    void createAnswer_rejectsAPostMovedToAnotherCohort() {
        PostEntity post = createPost("OPEN", false);
        PostEntity moved = PostTestFactory.createWithForum(POST_ID, UUID.randomUUID(), FORUM_ID, AUTHOR_ID,
                "QUESTION", null, "Titulo", "Contenido", false);
        moved.setStatus("OPEN");
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post), Optional.of(moved));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("x"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("updateAnswer resuelve el rol antes de abrir la transaccion y no lo pide dentro (issue 111)")
    void updateAnswer_resolvesTheRoleBeforeTheTransaction() {
        UUID answerId = UUID.randomUUID();
        storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user);

        InOrder order = inOrder(cohortPermissionService, transactionManager, answerRepository);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(transactionManager).getTransaction(any());
        order.verify(answerRepository).save(any(PostAnswerEntity.class));
        verify(cohortPermissionService, times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("updateAnswer revalida dentro de la transaccion: el post paso a LOCKED")
    void updateAnswer_rejectsAPostLockedAfterTheChecks() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = storedAnswer(answerId, ANSWERER_ID);
        when(postJpaRepository.findById(POST_ID))
                .thenReturn(Optional.of(createPost("OPEN", false)), Optional.of(createPost("LOCKED", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(answer.getContentMarkdown()).isEqualTo("Old markdown");
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("updateAnswer revalida dentro de la transaccion: la respuesta se elimino")
    void updateAnswer_rejectsAnAnswerDeletedAfterTheChecks() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = storedAnswer(answerId, ANSWERER_ID);
        PostAnswerEntity deleted = new PostAnswerEntity();
        deleted.setDeleted(true);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer), Optional.of(deleted));
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("updateAnswer revalida dentro de la transaccion: la comunidad paso a solo lectura")
    void updateAnswer_rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        UUID answerId = UUID.randomUUID();
        storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteAnswer resuelve el rol antes de abrir la transaccion y de bloquear la respuesta (issue 111)")
    void deleteAnswer_resolvesTheRoleBeforeTheTransactionAndTheLock() {
        UUID answerId = UUID.randomUUID();
        storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.deleteAnswer(answerId, user);

        InOrder order = inOrder(cohortPermissionService, transactionManager, answerRepository);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(transactionManager).getTransaction(any());
        order.verify(answerRepository).findByIdForUpdate(answerId);
        verify(cohortPermissionService, times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("deleteAnswer no abre la transaccion ni bloquea cuando el rol no alcanza")
    void deleteAnswer_opensNoTransactionWhenTheRoleIsNotEnough() {
        UUID answerId = UUID.randomUUID();
        storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity other = new UserIdentity(UUID.randomUUID(), Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, other)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.deleteAnswer(answerId, other))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(transactionManager, never()).getTransaction(any());
        verify(answerRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("deleteAnswer revalida con la fila bloqueada: otra solicitud ya la elimino")
    void deleteAnswer_rejectsAnAnswerDeletedByAConcurrentRequest() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = storedAnswer(answerId, ANSWERER_ID);
        PostAnswerEntity deleted = new PostAnswerEntity();
        deleted.setDeleted(true);
        when(answerRepository.findByIdForUpdate(answerId)).thenReturn(Optional.of(deleted));
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> answerService.deleteAnswer(answerId, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(answer.isDeleted()).isFalse();
        verify(postJpaRepository, never()).decrementAndGetAnswersCount(any());
    }

    @Test
    @DisplayName("deleteAnswer revalida con la fila bloqueada: la comunidad paso a solo lectura")
    void deleteAnswer_rejectsACommunityTurnedReadOnlyAfterTheChecks() {
        UUID answerId = UUID.randomUUID();
        storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> answerService.deleteAnswer(answerId, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(postJpaRepository, never()).decrementAndGetAnswersCount(any());
    }

    @Test
    @DisplayName("updateAnswer: el autor fuera de plazo recibe el 409 de plazo vencido sin abrir la transaccion (issue 101)")
    void updateAnswer_authorOutsideTheEditWindow_isRejectedBeforeTheTransaction() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doThrow(CommunityException.editWindowExpired("vencido", 15))
                .when(editWindow).requireOpen(answer.getCreatedAt());

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(transactionManager, never()).getTransaction(any());
        verify(contentRevisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("updateAnswer revalida el plazo dentro de la transaccion y no deja revision si vence")
    void updateAnswer_recheckTheEditWindowInsideTheTransaction() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = storedAnswer(answerId, ANSWERER_ID);
        stubPost(createPost("OPEN", false));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.editWindowExpired("vencido", 15))
                .when(editWindow).requireOpen(answer.getCreatedAt());

        assertThatThrownBy(() -> answerService.updateAnswer(answerId, new UpdateAnswerRequest("Nuevo"), user))
                .isInstanceOf(CommunityException.class);

        verify(answerRepository, never()).save(any());
        verify(contentRevisionService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Un foro archivado rechaza la respuesta con 409 dentro de la transaccion y no la guarda")
    void shouldThrow409WhenForumIsArchived() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("Respuesta"), student))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verify(answerRepository, never()).save(any());
        verify(postJpaRepository, never()).incrementAndGetAnswersCount(any());
    }

    @Test
    @DisplayName("El modo solo lectura de la comunidad se evalua antes que el foro archivado")
    void communityReadOnlyHasPriorityOverArchivedForum() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);
        UserIdentity student = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        assertThatThrownBy(() -> answerService.createAnswer(POST_ID, new CreateAnswerRequest("Respuesta"), student))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getType().toString()).contains("community-read-only"));

        verify(postJpaRepository, never()).lockForumArchived(any());
    }

    @Test
    @DisplayName("createAnswer stores the requested format and the response carries it")
    void createAnswer_storesTheRequestedFormat() {
        PostEntity post = createPost("OPEN", false);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(true);
        when(cohortPermissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.incrementAndGetAnswersCount(POST_ID)).thenReturn(1);
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));

        PostAnswerResponse html = answerService.createAnswer(POST_ID, new CreateAnswerRequest("<p>Hola</p>", "HTML"), user);
        PostAnswerResponse markdown = answerService.createAnswer(POST_ID, new CreateAnswerRequest("Hola"), user);

        assertThat(html.contentFormat()).isEqualTo("HTML");
        assertThat(markdown.contentFormat()).isEqualTo("MARKDOWN");
        ArgumentCaptor<PostAnswerEntity> saved = ArgumentCaptor.forClass(PostAnswerEntity.class);
        verify(answerRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(PostAnswerEntity::getContentFormat)
                .containsExactly("HTML", "MARKDOWN");
    }

    @Test
    @DisplayName("updateAnswer changes the format and keeps the previous one in the revision")
    void updateAnswer_formatChange_recordsThePreviousFormat() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("Old markdown");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        PostAnswerResponse response = answerService.updateAnswer(
                answerId, new UpdateAnswerRequest("<p>New</p>", null, "HTML"), user);

        assertThat(response.contentFormat()).isEqualTo("HTML");
        assertThat(answer.getContentFormat()).isEqualTo("HTML");
        verify(contentRevisionService).record(COHORT_ID, ReportTargetType.ANSWER, answerId, ANSWERER_ID,
                new ContentVersion(null, "Old markdown", "MARKDOWN"));
    }

    @Test
    @DisplayName("updateAnswer without content_format keeps the stored format")
    void updateAnswer_withoutFormat_keepsTheStoredFormat() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("<p>Old</p>");
        answer.setContentFormat("HTML");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        PostAnswerResponse response = answerService.updateAnswer(answerId, new UpdateAnswerRequest("<p>New</p>"), user);

        assertThat(response.contentFormat()).isEqualTo("HTML");
        verify(contentRevisionService).record(COHORT_ID, ReportTargetType.ANSWER, answerId, ANSWERER_ID,
                new ContentVersion(null, "<p>Old</p>", "HTML"));
    }

    @Test
    @DisplayName("updateAnswer records a revision when only the format changes")
    void updateAnswer_sameBodyOtherFormat_recordsARevision() {
        UUID answerId = UUID.randomUUID();
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(ANSWERER_ID);
        answer.setContentMarkdown("Same");
        answer.setDeleted(false);
        when(answerRepository.findById(answerId)).thenReturn(Optional.of(answer));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        UserIdentity user = new UserIdentity(ANSWERER_ID, Set.of("STUDENT"));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        answerService.updateAnswer(answerId, new UpdateAnswerRequest("Same", null, "HTML"), user);

        verify(contentRevisionService).record(COHORT_ID, ReportTargetType.ANSWER, answerId, ANSWERER_ID,
                new ContentVersion(null, "Same", "MARKDOWN"));
    }
}
