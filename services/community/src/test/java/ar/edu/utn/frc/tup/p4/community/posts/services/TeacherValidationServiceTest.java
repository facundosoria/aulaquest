package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.TeacherValidationResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

@SuppressWarnings("PMD.CommentSize")
class TeacherValidationServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();

    private PostJpaRepository postRepository;
    private PostAnswerJpaRepository answerRepository;
    private CohortAccessGuard guard;
    private CohortPermissionService permissionService;
    private TeacherValidationService service;
    private GatewayPrincipal caller;

    @BeforeEach
    void setUp() {
        postRepository = mock(PostJpaRepository.class);
        answerRepository = mock(PostAnswerJpaRepository.class);
        guard = mock(CohortAccessGuard.class);
        permissionService = mock(CohortPermissionService.class);
        service = new TeacherValidationService(postRepository, answerRepository, guard, permissionService,
                mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class),
                mock(PlatformTransactionManager.class));
        caller = GatewayPrincipal.person(UUID.randomUUID(), Set.of("PROFESSOR"));
    }

    private void stubPost(final PostEntity post) {
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(postRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(post));
    }

    private void stubAnswer(final PostAnswerEntity answer) {
        when(answerRepository.findById(ANSWER_ID)).thenReturn(Optional.of(answer));
        when(answerRepository.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.of(answer));
    }

    private PostEntity post(final boolean validated, final boolean deleted) {
        final PostEntity post = PostTestFactory.createWithForum(
                POST_ID, COHORT_ID, FORUM_ID, AUTHOR_ID, "QUESTION", null, "Titulo", "Detalle", deleted);
        post.setTeacherValidated(validated);
        return post;
    }

    private PostAnswerEntity answer(final boolean validated, final boolean deleted) {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setTeacherValidated(validated);
        answer.setDeleted(deleted);
        answer.setUpdatedAt(Instant.EPOCH);
        return answer;
    }

    @Test
    @DisplayName("Dar el sello a una publicacion lo guarda tras pedir VALIDATE_OFFICIALLY")
    void validatesPost() {
        final PostEntity post = post(false, false);
        stubPost(post);

        final TeacherValidationResponse response = service.applyPostValidation(POST_ID, true, caller);

        assertThat(response.isTeacherValidated()).isTrue();
        assertThat(response.targetType()).isEqualTo("POST");
        assertThat(response.targetId()).isEqualTo(POST_ID);
        verify(guard).require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);
        verify(permissionService, times(2)).checkCommunityNotReadOnly(COHORT_ID);
        verify(postRepository).save(post);
    }

    @Test
    @DisplayName("Repetir el estado actual de una publicacion no guarda nada")
    void postWithSameStateIsNotSaved() {
        stubPost(post(true, false));

        final TeacherValidationResponse response = service.applyPostValidation(POST_ID, true, caller);

        assertThat(response.isTeacherValidated()).isTrue();
        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("Quitar el sello a una respuesta lo guarda y actualiza updated_at")
    void unvalidatesAnswer() {
        final PostAnswerEntity answer = answer(true, false);
        stubAnswer(answer);
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)));

        final TeacherValidationResponse response = service.applyAnswerValidation(ANSWER_ID, false, caller);

        assertThat(response.isTeacherValidated()).isFalse();
        assertThat(response.targetType()).isEqualTo("ANSWER");
        assertThat(answer.getUpdatedAt()).isAfter(Instant.EPOCH);
        verify(guard).require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);
        verify(answerRepository).save(answer);
    }

    @Test
    @DisplayName("Repetir el estado actual de una respuesta no guarda nada")
    void answerWithSameStateIsNotSaved() {
        stubAnswer(answer(false, false));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)));

        service.applyAnswerValidation(ANSWER_ID, false, caller);

        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Si el rol no puede validar no se toca nada")
    void forbiddenCallerChangesNothing() {
        final PostAnswerEntity answer = answer(false, false);
        stubAnswer(answer);
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)));
        doThrow(CommunityException.accessDenied("no")).when(guard)
                .require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);

        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        assertThat(answer.isTeacherValidated()).isFalse();
        verify(answerRepository, never()).save(any());
        verifyNoInteractions(permissionService);
    }

    @Test
    @DisplayName("Publicacion borrada o inexistente responde 404 sin chequear permisos")
    void missingPostIsNotFound() {
        stubPost(post(false, true));

        assertThatThrownBy(() -> service.applyPostValidation(POST_ID, true, caller))
                .isInstanceOf(CommunityException.class);
        assertThatThrownBy(() -> service.applyPostValidation(UUID.randomUUID(), true, caller))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(guard);
    }

    @Test
    @DisplayName("Respuesta borrada, inexistente o con la publicacion borrada responde 404")
    void missingAnswerIsNotFound() {
        stubAnswer(answer(false, true));
        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        stubAnswer(answer(false, false));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, true)));
        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(guard);
    }

    @Test
    @DisplayName("Autoriza al docente antes de bloquear la publicacion")
    void authorizesBeforeLockingPost() {
        stubPost(post(false, false));

        service.applyPostValidation(POST_ID, true, caller);

        InOrder order = inOrder(guard, postRepository);
        order.verify(guard).require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);
        order.verify(postRepository).findByIdForUpdate(POST_ID);
    }

    @Test
    @DisplayName("Autoriza al docente antes de bloquear la respuesta")
    void authorizesBeforeLockingAnswer() {
        stubAnswer(answer(false, false));
        stubPost(post(false, false));

        service.applyAnswerValidation(ANSWER_ID, true, caller);

        InOrder order = inOrder(guard, answerRepository);
        order.verify(guard).require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);
        order.verify(answerRepository).findByIdForUpdate(ANSWER_ID);
    }

    @Test
    @DisplayName("Un rol sin permiso no llega a bloquear la publicacion")
    void forbiddenCallerDoesNotLockPost() {
        stubPost(post(false, false));
        doThrow(CommunityException.accessDenied("no")).when(guard)
                .require(COHORT_ID, caller, CohortPermission.VALIDATE_OFFICIALLY);

        assertThatThrownBy(() -> service.applyPostValidation(POST_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verify(postRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Una comunidad que pasa a solo lectura mientras se autoriza rechaza el sello de la publicacion")
    void readOnlyAfterAuthorizationRejectsPostSeal() {
        final PostEntity post = post(false, false);
        stubPost(post);
        doNothing().doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.applyPostValidation(POST_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        assertThat(post.isTeacherValidated()).isFalse();
        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("Una comunidad que pasa a solo lectura mientras se autoriza rechaza el sello de la respuesta")
    void readOnlyAfterAuthorizationRejectsAnswerSeal() {
        final PostAnswerEntity answer = answer(false, false);
        stubAnswer(answer);
        stubPost(post(false, false));
        doNothing().doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(permissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rechaza el sello de una publicacion que cambio de cohorte tras autorizar")
    void postMovedToAnotherCohortIsRejected() {
        final PostEntity moved = post(false, false);
        moved.setCohortId(UUID.randomUUID());
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)));
        when(postRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(moved));

        assertThatThrownBy(() -> service.applyPostValidation(POST_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verify(postRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rechaza el sello de una respuesta cuya publicacion cambio de cohorte tras autorizar")
    void answerPostMovedToAnotherCohortIsRejected() {
        final PostEntity moved = post(false, false);
        moved.setCohortId(UUID.randomUUID());
        stubAnswer(answer(false, false));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)), Optional.of(moved));

        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verify(answerRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rechaza el sello de una respuesta borrada mientras se autorizaba")
    void answerDeletedAfterAuthorizationIsRejected() {
        when(answerRepository.findById(ANSWER_ID)).thenReturn(Optional.of(answer(false, false)));
        when(answerRepository.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.of(answer(false, true)));
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(false, false)));

        assertThatThrownBy(() -> service.applyAnswerValidation(ANSWER_ID, true, caller))
                .isInstanceOf(CommunityException.class);

        verify(answerRepository, never()).save(any());
    }
}
