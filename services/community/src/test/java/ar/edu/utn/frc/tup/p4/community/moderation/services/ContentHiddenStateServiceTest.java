package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContentHiddenStateServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID NOTE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("STUDENT"));
    private static final CommunityRole MODERATOR_ROLE = CommunityRole.STUDENT_MODERATOR;

    private PostJpaRepository posts;
    private PostAnswerJpaRepository answers;
    private PostCommentJpaRepository comments;
    private CohortAccessGuard accessGuard;
    private CohortPermissionService permissionService;
    private ModerationAuditService auditService;
    private PostAgentNoteJpaRepository agentNotes;
    private ContentHiddenStateService service;

    @BeforeEach
    void setUp() {
        posts = mock(PostJpaRepository.class);
        answers = mock(PostAnswerJpaRepository.class);
        comments = mock(PostCommentJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        permissionService = mock(CohortPermissionService.class);
        auditService = mock(ModerationAuditService.class);
        agentNotes = mock(PostAgentNoteJpaRepository.class);

        service = new ContentHiddenStateService(
                posts, answers, comments, accessGuard, permissionService, auditService, agentNotes);

        when(permissionService.resolveRole(eq(COHORT_ID), any())).thenReturn(MODERATOR_ROLE);
        // authorize reads the content without a lock; the stubs of the locking read serve both.
        when(posts.findById(any())).thenAnswer(call -> posts.findByIdForUpdate(call.getArgument(0)));
        when(answers.findById(any())).thenAnswer(call -> answers.findByIdForUpdate(call.getArgument(0)));
        when(comments.findById(any())).thenAnswer(call -> comments.findByIdForUpdate(call.getArgument(0)));
        when(agentNotes.findById(any())).thenAnswer(call -> agentNotes.findByIdForUpdate(call.getArgument(0)));
    }

    private ContentStateChange authorizeAndApply(final ReportTargetType type, final UUID id,
            final ModerationAction action, final GatewayPrincipal caller) {
        return service.apply(type, id, action, service.authorize(type, id, caller));
    }

    private PostEntity postWithStatus(final String status) {
        PostEntity post = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, status, false);
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(post));
        return post;
    }

    private PostAnswerEntity answer(final boolean hidden, final boolean deleted) {
        PostAnswerEntity entity = new PostAnswerEntity();
        entity.setId(ANSWER_ID);
        entity.setPostId(POST_ID);
        entity.setAuthorUserId(AUTHOR_ID);
        entity.setContentMarkdown("respuesta");
        entity.setHidden(hidden);
        entity.setDeleted(deleted);
        when(answers.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.of(entity));
        return entity;
    }

    private PostCommentEntity comment(final boolean hidden, final boolean deleted) {
        PostCommentEntity entity = new PostCommentEntity();
        entity.setId(COMMENT_ID);
        entity.setCohortId(COHORT_ID);
        entity.setPostId(POST_ID);
        entity.setAuthorUserId(AUTHOR_ID);
        entity.setContentText("comentario");
        entity.setHidden(hidden);
        entity.setDeleted(deleted);
        when(comments.findByIdForUpdate(COMMENT_ID)).thenReturn(Optional.of(entity));
        return entity;
    }

    private void parentPostExists() {
        final var post = PostTestFactory.create(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, false);
        post.setTitle("Titulo del hilo");
        when(posts.findById(POST_ID)).thenReturn(Optional.of(post));
    }

    @Test
    @DisplayName("HIDE sobre una publicacion OPEN la oculta y devuelve antes y despues")
    void hideOpenPost() {
        PostEntity post = postWithStatus("OPEN");

        ContentStateChange change = authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR);

        assertThat(post.getStatus()).isEqualTo("HIDDEN");
        assertThat(change.hidden()).isTrue();
        assertThat(change.targetType()).isEqualTo(ReportTargetType.POST);
        assertThat(change.targetId()).isEqualTo(POST_ID);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.authorUserId()).isEqualTo(AUTHOR_ID);
        assertThat(change.role()).isEqualTo(MODERATOR_ROLE);
        assertThat(change.before()).isEqualTo(Map.of("status", "OPEN"));
        assertThat(change.after()).isEqualTo(Map.of("status", "HIDDEN"));
        verify(posts).save(post);
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.HIDE_CONTENT);
        verify(permissionService, times(2)).checkCommunityNotReadOnly(COHORT_ID);
        verify(posts).adjustTagUsage(POST_ID, -1);
    }

    @Test
    @DisplayName("HIDE sobre una publicacion ya oculta es un conflicto")
    void hideHiddenPostConflicts() {
        PostEntity post = postWithStatus("HIDDEN");

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.getStatus()).isEqualTo("HIDDEN");
        verify(posts, never()).save(any());
        verify(posts, never()).adjustTagUsage(any(), anyInt());
    }

    @Test
    @DisplayName("RESTORE devuelve la publicacion al estado previo auditado")
    void restorePostUsesAuditedPreviousStatus() {
        PostEntity post = postWithStatus("HIDDEN");
        when(auditService.previousStatusBeforeHide("POST", POST_ID, "OPEN")).thenReturn("CLOSED");

        ContentStateChange change = authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(post.getStatus()).isEqualTo("CLOSED");
        assertThat(change.hidden()).isFalse();
        assertThat(change.before()).isEqualTo(Map.of("status", "HIDDEN"));
        assertThat(change.after()).isEqualTo(Map.of("status", "CLOSED"));
        verify(posts).save(post);
        verify(posts).adjustTagUsage(POST_ID, 1);
    }

    @Test
    @DisplayName("RESTORE sin auditoria previa abre la publicacion")
    void restorePostWithoutAuditFallsBackToOpen() {
        PostEntity post = postWithStatus("HIDDEN");
        when(auditService.previousStatusBeforeHide("POST", POST_ID, "OPEN")).thenReturn("OPEN");

        ContentStateChange change = authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(post.getStatus()).isEqualTo("OPEN");
        assertThat(change.hidden()).isFalse();
    }

    @Test
    @DisplayName("RESTORE con una auditoria sin estado vuelve a abrir la publicacion")
    void restorePostWithNullAuditFallsBackToOpen() {
        PostEntity post = postWithStatus("HIDDEN");
        when(auditService.previousStatusBeforeHide("POST", POST_ID, "OPEN")).thenReturn(null);

        ContentStateChange change = authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(post.getStatus()).isEqualTo("OPEN");
        assertThat(change.hidden()).isFalse();
    }

    @Test
    @DisplayName("RESTORE con un estado auditado corrupto vuelve a abrir la publicacion")
    void restorePostWithCorruptAuditFallsBackToOpen() {
        PostEntity post = postWithStatus("HIDDEN");
        when(auditService.previousStatusBeforeHide("POST", POST_ID, "OPEN")).thenReturn("HIDDEN");

        ContentStateChange change = authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(post.getStatus()).isEqualTo("OPEN");
        assertThat(change.hidden()).isFalse();
    }

    @Test
    @DisplayName("RESTORE sobre una publicacion visible es un conflicto")
    void restoreVisiblePostConflicts() {
        PostEntity post = postWithStatus("OPEN");

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.RESTORE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
        verify(posts, never()).adjustTagUsage(any(), anyInt());
    }

    @Test
    @DisplayName("HIDE oculta una respuesta y toma la cohorte de su publicacion")
    void hideAnswer() {
        parentPostExists();
        PostAnswerEntity entity = answer(false, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.ANSWER, ANSWER_ID, ModerationAction.HIDE, MODERATOR);

        assertThat(entity.isHidden()).isTrue();
        assertThat(change.hidden()).isTrue();
        assertThat(change.targetType()).isEqualTo(ReportTargetType.ANSWER);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.postTitle()).isEqualTo("Titulo del hilo");
        assertThat(change.authorUserId()).isEqualTo(AUTHOR_ID);
        assertThat(change.before()).isEqualTo(Map.of("is_hidden", false));
        assertThat(change.after()).isEqualTo(Map.of("is_hidden", true));
        verify(answers).save(entity);
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.HIDE_CONTENT);
    }

    @Test
    @DisplayName("HIDE sobre una respuesta ya oculta es un conflicto")
    void hideHiddenAnswerConflicts() {
        parentPostExists();
        answer(true, false);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.ANSWER, ANSWER_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        verify(answers, never()).save(any());
    }

    @Test
    @DisplayName("RESTORE devuelve una respuesta oculta a la vista")
    void restoreAnswer() {
        parentPostExists();
        PostAnswerEntity entity = answer(true, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.ANSWER, ANSWER_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(entity.isHidden()).isFalse();
        assertThat(change.hidden()).isFalse();
        verify(answers).save(entity);
    }

    @Test
    @DisplayName("HIDE oculta un comentario de su propia cohorte")
    void hideComment() {
        parentPostExists();
        PostCommentEntity entity = comment(false, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.HIDE, MODERATOR);

        assertThat(entity.isHidden()).isTrue();
        assertThat(change.hidden()).isTrue();
        assertThat(change.targetType()).isEqualTo(ReportTargetType.COMMENT);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.postTitle()).isEqualTo("Titulo del hilo");
        assertThat(change.before()).isEqualTo(Map.of("is_hidden", false));
        assertThat(change.after()).isEqualTo(Map.of("is_hidden", true));
        verify(comments).save(entity);
    }

    @Test
    @DisplayName("HIDE sobre un comentario ya oculto es un conflicto")
    void hideHiddenCommentConflicts() {
        parentPostExists();
        comment(true, false);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("RESTORE devuelve un comentario oculto a la vista")
    void restoreComment() {
        parentPostExists();
        PostCommentEntity entity = comment(true, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(entity.isHidden()).isFalse();
        assertThat(change.hidden()).isFalse();
        verify(comments).save(entity);
    }

    @Test
    @DisplayName("Moderar un comentario cuya publicacion esta borrada responde 404")
    void hideCommentOfDeletedPostIsNotFound() {
        comment(false, false);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.createWithStatus(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", true)));

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("Moderar un comentario sin publicacion responde 404")
    void hideCommentWithoutPostIsNotFound() {
        comment(false, false);
        when(posts.findById(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    @DisplayName("Moderar una publicacion inexistente responde 404")
    void hideMissingPostIsNotFound() {
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Moderar una publicacion borrada responde 404")
    void hideDeletedPostIsNotFound() {
        when(posts.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.createWithStatus(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", true)));

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Moderar una respuesta inexistente responde 404")
    void hideMissingAnswerIsNotFound() {
        when(answers.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.ANSWER, ANSWER_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Moderar una respuesta cuya publicacion esta borrada responde 404")
    void hideAnswerOfDeletedPostIsNotFound() {
        answer(false, false);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(
                PostTestFactory.createWithStatus(POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", true)));

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.ANSWER, ANSWER_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Moderar un comentario borrado responde 404")
    void hideDeletedCommentIsNotFound() {
        comment(false, true);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.COMMENT, COMMENT_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Un rol sin HIDE_CONTENT no puede moderar")
    void userWithoutPermissionIsDenied() {
        postWithStatus("OPEN");
        doThrow(CommunityException.accessDenied("No tienes permiso para ocultar contenido"))
                .when(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.HIDE_CONTENT);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED));

        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Una comunidad de solo lectura no admite acciones de moderacion")
    void readOnlyCommunityBlocksModeration() {
        postWithStatus("OPEN");
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(posts, never()).save(any());
    }

    private PostAgentNoteEntity agentNote(final boolean hidden, final boolean deleted) {
        PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        note.setPostId(POST_ID);
        note.setStatus("READY");
        note.setHidden(hidden);
        note.setDeleted(deleted);
        when(agentNotes.findByIdForUpdate(NOTE_ID)).thenReturn(Optional.of(note));
        return note;
    }

    @Test
    @DisplayName("HIDE oculta una nota del agente, que no tiene autor a quien avisar")
    void hideAgentNote() {
        parentPostExists();
        PostAgentNoteEntity note = agentNote(false, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.AGENT_NOTE, NOTE_ID, ModerationAction.HIDE, MODERATOR);

        assertThat(note.isHidden()).isTrue();
        assertThat(change.targetType()).isEqualTo(ReportTargetType.AGENT_NOTE);
        assertThat(change.cohortId()).isEqualTo(COHORT_ID);
        assertThat(change.authorUserId()).isNull();
        assertThat(change.before()).isEqualTo(Map.of("is_hidden", false));
        assertThat(change.after()).isEqualTo(Map.of("is_hidden", true));
        verify(agentNotes).save(note);
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.HIDE_CONTENT);
    }

    @Test
    @DisplayName("RESTORE devuelve una nota del agente oculta a la vista")
    void restoreAgentNote() {
        parentPostExists();
        PostAgentNoteEntity note = agentNote(true, false);

        ContentStateChange change =
                authorizeAndApply(ReportTargetType.AGENT_NOTE, NOTE_ID, ModerationAction.RESTORE, MODERATOR);

        assertThat(note.isHidden()).isFalse();
        assertThat(change.hidden()).isFalse();
    }

    @Test
    @DisplayName("HIDE sobre una nota del agente ya oculta es un conflicto")
    void hideHiddenAgentNoteConflicts() {
        parentPostExists();
        agentNote(true, false);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.AGENT_NOTE, NOTE_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        verify(agentNotes, never()).save(any());
    }

    @Test
    @DisplayName("Moderar una nota del agente borrada o inexistente responde 404")
    void hideMissingAgentNoteIsNotFound() {
        agentNote(false, true);

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.AGENT_NOTE, NOTE_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));
    }

    @Test
    @DisplayName("Moderar una nota del agente de una publicacion borrada responde 404")
    void hideAgentNoteOfDeletedPostIsNotFound() {
        agentNote(false, false);
        when(posts.findById(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authorizeAndApply(ReportTargetType.AGENT_NOTE, NOTE_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(agentNotes, never()).save(any());
    }

    @Test
    @DisplayName("Un target_type nulo responde 422")
    void nullTargetTypeFailsValidation() {
        assertThatThrownBy(() -> authorizeAndApply(null, POST_ID, ModerationAction.HIDE, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));
    }

    @Test
    @DisplayName("authorize resuelve el rol sin bloquear el contenido")
    void authorizeDoesNotLockTheContent() {
        PostEntity post = PostTestFactory.createWithStatus(
                POST_ID, COHORT_ID, AUTHOR_ID, "QUESTION", null, "OPEN", false);
        doReturn(Optional.of(post)).when(posts).findById(POST_ID);

        ModerationAuthorization authorization = service.authorize(ReportTargetType.POST, POST_ID, MODERATOR);

        assertThat(authorization).isEqualTo(new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE));
        verify(posts, never()).findByIdForUpdate(any());
        verify(accessGuard).require(COHORT_ID, MODERATOR, CohortPermission.HIDE_CONTENT);
    }

    @Test
    @DisplayName("apply no vuelve a resolver el rol ni llama al guard de la cohorte")
    void applyDoesNotResolveTheRoleAgain() {
        postWithStatus("OPEN");
        ModerationAuthorization authorization = new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE);

        service.apply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE, authorization);

        verifyNoInteractions(accessGuard);
        verify(permissionService, never()).resolveRole(any(), any());
    }

    @Test
    @DisplayName("apply vuelve a validar el modo solo lectura bajo el bloqueo")
    void applyRechecksReadOnlyUnderTheLock() {
        PostEntity post = postWithStatus("OPEN");
        doThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.apply(ReportTargetType.POST, POST_ID, ModerationAction.HIDE,
                new ModerationAuthorization(COHORT_ID, MODERATOR_ROLE)))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        assertThat(post.getStatus()).isEqualTo("OPEN");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("apply rechaza contenido que cambio de cohorte tras autorizar")
    void applyRejectsContentOfAnotherCohort() {
        postWithStatus("OPEN");
        answer(false, false);
        parentPostExists();
        comment(false, false);
        agentNote(false, false);
        ModerationAuthorization other = new ModerationAuthorization(UUID.randomUUID(), MODERATOR_ROLE);

        for (ReportTargetType type : ReportTargetType.values()) {
            UUID id = switch (type) {
                case POST -> POST_ID;
                case ANSWER -> ANSWER_ID;
                case COMMENT -> COMMENT_ID;
                case AGENT_NOTE -> NOTE_ID;
            };
            assertThatThrownBy(() -> service.apply(type, id, ModerationAction.HIDE, other))
                    .isInstanceOfSatisfying(CommunityException.class,
                            e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));
        }

        verify(posts, never()).save(any());
        verify(answers, never()).save(any());
        verify(comments, never()).save(any());
        verify(agentNotes, never()).save(any());
    }
}
