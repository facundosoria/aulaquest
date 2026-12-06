package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.domain.VoteCounts;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.AnswerVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

@SuppressWarnings("PMD.CommentSize")
class VoteServiceTest {

    private PostJpaRepository postJpaRepository;
    private PostAnswerJpaRepository answerJpaRepository;
    private PostVoteJpaRepository postVoteJpaRepository;
    private AnswerVoteJpaRepository answerVoteJpaRepository;
    private CohortPermissionService cohortPermissionService;
    private PostVisibilityService postVisibilityService;
    private VoteService voteService;

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID VOTER_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        postJpaRepository = mock(PostJpaRepository.class);
        answerJpaRepository = mock(PostAnswerJpaRepository.class);
        postVoteJpaRepository = mock(PostVoteJpaRepository.class);
        answerVoteJpaRepository = mock(AnswerVoteJpaRepository.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        postVisibilityService = mock(PostVisibilityService.class);
        when(postVisibilityService.canViewPostThread(any(), any())).thenReturn(true);

        voteService = new VoteService(
                postJpaRepository,
                answerJpaRepository,
                postVoteJpaRepository,
                answerVoteJpaRepository,
                cohortPermissionService,
                postVisibilityService,
                mock(PlatformTransactionManager.class)
        );
    }

    private PostEntity createPost(String status, boolean isDeleted) {
        PostEntity post = PostTestFactory.createWithForum(
                POST_ID, COHORT_ID, FORUM_ID, AUTHOR_ID, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", isDeleted
        );
        post.setStatus(status);
        return post;
    }

    private PostAnswerEntity createAnswer(boolean isDeleted) {
        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(ANSWER_ID);
        answer.setPostId(POST_ID);
        answer.setAuthorUserId(AUTHOR_ID);
        answer.setContentMarkdown("Esta es una respuesta explicativa.");
        answer.setDeleted(isDeleted);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        return answer;
    }

    private void stubPost(final PostEntity post) {
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.ofNullable(post));
        when(postJpaRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.ofNullable(post));
    }

    private void stubAnswer(final PostAnswerEntity answer) {
        when(answerJpaRepository.findById(ANSWER_ID)).thenReturn(Optional.ofNullable(answer));
        when(answerJpaRepository.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.ofNullable(answer));
    }

    private UserIdentity createVoter() {
        return new UserIdentity(VOTER_ID, Set.of("STUDENT"));
    }

    // ==========================================
    // Tests for votePost
    // ==========================================

    @Test
    @DisplayName("Inserta voto positivo en post cuando no habia voto previo")
    void shouldInsertUpvoteWhenNoPreviousVoteOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.empty());
        when(postJpaRepository.updateVoteCounters(POST_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        VoteResponse response = voteService.votePost(POST_ID, request, user);

        assertThat(response).isNotNull();
        assertThat(response.score()).isEqualTo(1);
        assertThat(response.upvotesCount()).isEqualTo(1);
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.myVote()).isEqualTo(1);

        ArgumentCaptor<PostVoteEntity> captor = ArgumentCaptor.forClass(PostVoteEntity.class);
        verify(postVoteJpaRepository).save(captor.capture());
        assertThat(captor.getValue().getPostId()).isEqualTo(POST_ID);
        assertThat(captor.getValue().getUserId()).isEqualTo(VOTER_ID);
        assertThat(captor.getValue().getVoteValue()).isEqualTo((short) 1);
    }

    @Test
    @DisplayName("Inserta voto negativo en post cuando no habia voto previo")
    void shouldInsertDownvoteWhenNoPreviousVoteOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(-1);

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.empty());
        when(postJpaRepository.updateVoteCounters(POST_ID, -1, 0, 1)).thenReturn(new VoteCounts(-1, 0, 1));

        VoteResponse response = voteService.votePost(POST_ID, request, user);

        assertThat(response.score()).isEqualTo(-1);
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isEqualTo(1);
        assertThat(response.myVote()).isEqualTo(-1);

        verify(postVoteJpaRepository).save(any(PostVoteEntity.class));
    }

    @Test
    @DisplayName("Anula voto en post al enviar el mismo valor previo (toggle off)")
    void shouldCancelVoteWhenSameValueRepeatedOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);
        PostVoteEntity existingVote = new PostVoteEntity(POST_ID, VOTER_ID, (short) 1, Instant.now());

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.of(existingVote));
        when(postJpaRepository.updateVoteCounters(POST_ID, -1, -1, 0)).thenReturn(new VoteCounts(0, 0, 0));

        VoteResponse response = voteService.votePost(POST_ID, request, user);

        assertThat(response.score()).isZero();
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.myVote()).isZero();

        verify(postVoteJpaRepository).delete(existingVote);
        verify(postVoteJpaRepository, never()).save(any());
    }

    @Test
    @DisplayName("Alterna voto de negativo a positivo en post (delta score +2)")
    void shouldSwitchVoteWhenOppositeValueSentOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);
        PostVoteEntity existingVote = new PostVoteEntity(POST_ID, VOTER_ID, (short) -1, Instant.now());

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.of(existingVote));
        when(postJpaRepository.updateVoteCounters(POST_ID, 2, 1, -1)).thenReturn(new VoteCounts(1, 1, 0));

        VoteResponse response = voteService.votePost(POST_ID, request, user);

        assertThat(response.score()).isEqualTo(1);
        assertThat(response.upvotesCount()).isEqualTo(1);
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.myVote()).isEqualTo(1);

        assertThat(existingVote.getVoteValue()).isEqualTo((short) 1);
        verify(postVoteJpaRepository).save(existingVote);
    }

    @Test
    @DisplayName("Alterna voto de positivo a negativo en post (delta score -2)")
    void shouldSwitchVoteFromUpToDownOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(-1);
        PostVoteEntity existingVote = new PostVoteEntity(POST_ID, VOTER_ID, (short) 1, Instant.now());

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.of(existingVote));
        when(postJpaRepository.updateVoteCounters(POST_ID, -2, -1, 1)).thenReturn(new VoteCounts(-1, 0, 1));

        VoteResponse response = voteService.votePost(POST_ID, request, user);

        assertThat(response.score()).isEqualTo(-1);
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isEqualTo(1);
        assertThat(response.myVote()).isEqualTo(-1);

        assertThat(existingVote.getVoteValue()).isEqualTo((short) -1);
        verify(postVoteJpaRepository).save(existingVote);
    }

    @Test
    @DisplayName("Lanza 422 self-vote cuando el autor intenta votar su propio post")
    void shouldThrowSelfVoteWhenAuthorVotesOwnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        VoteRequest request = new VoteRequest(1);

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus().value()).isEqualTo(422);
                    assertThat(ce.getType().toString()).contains("self-vote");
                });

        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("Lanza 409 post-locked cuando el post esta en estado LOCKED")
    void shouldThrowPostLockedWhenPostIsLocked() {
        PostEntity post = createPost("LOCKED", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getType().toString()).contains("conflict");
                });

        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("Lanza 409 community-read-only cuando la comunidad esta en modo solo lectura")
    void shouldThrowCommunityReadOnlyWhenCommunityIsReadOnlyOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubPost(post);
        doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getType().toString()).contains("community-read-only");
                });
    }

    @Test
    @DisplayName("Lanza 403 access-denied cuando el usuario no es miembro de la cohorte")
    void shouldThrowAccessDeniedWhenUserNotMemberOnPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(ce.getType().toString()).contains("access-denied");
                });
    }

    @Test
    @DisplayName("Lanza 404 not-found cuando el post no existe o esta borrado")
    void shouldThrowNotFoundWhenPostDoesNotExistOrIsDeleted() {
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubPost(null);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        PostEntity deletedPost = createPost("OPEN", true);
        stubPost(deletedPost);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ==========================================
    // Tests for voteAnswer
    // ==========================================

    @Test
    @DisplayName("Inserta voto positivo en respuesta cuando no habia voto previo")
    void shouldInsertUpvoteWhenNoPreviousVoteOnAnswer() {
        PostEntity post = createPost("OPEN", false);
        PostAnswerEntity answer = createAnswer(false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(answerVoteJpaRepository.findByAnswerIdAndUserId(ANSWER_ID, VOTER_ID)).thenReturn(Optional.empty());
        when(answerJpaRepository.updateVoteCounters(ANSWER_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        VoteResponse response = voteService.voteAnswer(ANSWER_ID, request, user);

        assertThat(response).isNotNull();
        assertThat(response.score()).isEqualTo(1);
        assertThat(response.upvotesCount()).isEqualTo(1);
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.myVote()).isEqualTo(1);

        ArgumentCaptor<AnswerVoteEntity> captor = ArgumentCaptor.forClass(AnswerVoteEntity.class);
        verify(answerVoteJpaRepository).save(captor.capture());
        assertThat(captor.getValue().getAnswerId()).isEqualTo(ANSWER_ID);
        assertThat(captor.getValue().getUserId()).isEqualTo(VOTER_ID);
        assertThat(captor.getValue().getVoteValue()).isEqualTo((short) 1);
    }

    @Test
    @DisplayName("Anula voto en respuesta al enviar el mismo valor previo (toggle off)")
    void shouldCancelVoteWhenSameValueRepeatedOnAnswer() {
        PostEntity post = createPost("OPEN", false);
        PostAnswerEntity answer = createAnswer(false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(-1);
        AnswerVoteEntity existingVote = new AnswerVoteEntity(ANSWER_ID, VOTER_ID, (short) -1, Instant.now());

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(answerVoteJpaRepository.findByAnswerIdAndUserId(ANSWER_ID, VOTER_ID)).thenReturn(Optional.of(existingVote));
        when(answerJpaRepository.updateVoteCounters(ANSWER_ID, 1, 0, -1)).thenReturn(new VoteCounts(0, 0, 0));

        VoteResponse response = voteService.voteAnswer(ANSWER_ID, request, user);

        assertThat(response.score()).isZero();
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isZero();
        assertThat(response.myVote()).isZero();

        verify(answerVoteJpaRepository).delete(existingVote);
    }

    @Test
    @DisplayName("Alterna voto de positivo a negativo en respuesta")
    void shouldSwitchVoteWhenOppositeValueSentOnAnswer() {
        PostEntity post = createPost("OPEN", false);
        PostAnswerEntity answer = createAnswer(false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(-1);
        AnswerVoteEntity existingVote = new AnswerVoteEntity(ANSWER_ID, VOTER_ID, (short) 1, Instant.now());

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(answerVoteJpaRepository.findByAnswerIdAndUserId(ANSWER_ID, VOTER_ID)).thenReturn(Optional.of(existingVote));
        when(answerJpaRepository.updateVoteCounters(ANSWER_ID, -2, -1, 1)).thenReturn(new VoteCounts(-1, 0, 1));

        VoteResponse response = voteService.voteAnswer(ANSWER_ID, request, user);

        assertThat(response.score()).isEqualTo(-1);
        assertThat(response.upvotesCount()).isZero();
        assertThat(response.downvotesCount()).isEqualTo(1);
        assertThat(response.myVote()).isEqualTo(-1);

        assertThat(existingVote.getVoteValue()).isEqualTo((short) -1);
        verify(answerVoteJpaRepository).save(existingVote);
    }

    @Test
    @DisplayName("Lanza 422 self-vote cuando el autor de la respuesta intenta votarla")
    void shouldThrowSelfVoteWhenAuthorVotesOwnAnswer() {
        PostEntity post = createPost("OPEN", false);
        PostAnswerEntity answer = createAnswer(false);
        UserIdentity authorUser = new UserIdentity(AUTHOR_ID, Set.of("STUDENT"));
        VoteRequest request = new VoteRequest(1);

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, authorUser)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, authorUser))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus().value()).isEqualTo(422);
                    assertThat(ce.getType().toString()).contains("self-vote");
                });

        verifyNoInteractions(answerVoteJpaRepository);
    }

    @Test
    @DisplayName("Lanza 409 post-locked al votar respuesta si la pregunta padre esta en LOCKED")
    void shouldThrowPostLockedWhenParentPostIsLocked() {
        PostEntity post = createPost("LOCKED", false);
        PostAnswerEntity answer = createAnswer(false);
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> {
                    CommunityException ce = (CommunityException) ex;
                    assertThat(ce.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ce.getType().toString()).contains("conflict");
                });

        verifyNoInteractions(answerVoteJpaRepository);
    }

    @Test
    @DisplayName("Lanza 404 not-found cuando la respuesta no existe o esta borrada")
    void shouldThrowNotFoundWhenAnswerDoesNotExistOrIsDeleted() {
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);

        stubAnswer(null);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));

        PostAnswerEntity deletedAnswer = createAnswer(true);
        stubAnswer(deletedAnswer);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Lanza 404 not-found cuando el post padre de la respuesta no existe")
    void shouldThrowNotFoundWhenAnswerParentPostDoesNotExist() {
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);
        PostAnswerEntity answer = createAnswer(false);

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Lanza 404 not-found cuando el post padre de la respuesta esta borrado")
    void shouldThrowNotFoundWhenAnswerParentPostIsDeleted() {
        UserIdentity user = createVoter();
        VoteRequest request = new VoteRequest(1);
        PostAnswerEntity answer = createAnswer(false);
        PostEntity deletedPost = createPost("OPEN", true);

        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(deletedPost));

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, request, user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ==========================================
    // Remote role resolution happens before the row lock (issue #110)
    // ==========================================

    @Test
    @DisplayName("Resuelve el rol de la cohorte antes de bloquear el post")
    void shouldResolveRoleBeforeLockingPost() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.updateVoteCounters(POST_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        voteService.votePost(POST_ID, new VoteRequest(1), user);

        InOrder order = inOrder(cohortPermissionService, postJpaRepository);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(postJpaRepository).findByIdForUpdate(POST_ID);
    }

    @Test
    @DisplayName("No bloquea el post cuando el usuario no tiene acceso a la cohorte")
    void shouldNotLockPostWhenRoleHasNoAccess() {
        UserIdentity user = createVoter();
        stubPost(createPost("OPEN", false));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class);

        verify(postJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Vuelve a validar el modo solo lectura dentro de la transaccion del voto en post")
    void shouldRecheckReadOnlyInsideTransactionOnPost() {
        UserIdentity user = createVoter();
        stubPost(createPost("OPEN", false));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        doNothing().doThrow(CommunityException.communityReadOnly("Solo lectura"))
                .when(cohortPermissionService).checkCommunityNotReadOnly(COHORT_ID);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("Rechaza el voto en post si el contenido cambio de cohorte tras resolver el rol")
    void shouldRejectPostWhoseCohortChangedAfterRoleResolution() {
        UserIdentity user = createVoter();
        PostEntity before = createPost("OPEN", false);
        PostEntity locked = createPost("OPEN", false);
        locked.setCohortId(UUID.randomUUID());
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(before));
        when(postJpaRepository.findByIdForUpdate(POST_ID)).thenReturn(Optional.of(locked));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("Resuelve el rol de la cohorte antes de bloquear la respuesta")
    void shouldResolveRoleBeforeLockingAnswer() {
        UserIdentity user = createVoter();
        stubAnswer(createAnswer(false));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(answerJpaRepository.updateVoteCounters(ANSWER_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user);

        InOrder order = inOrder(cohortPermissionService, answerJpaRepository);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(answerJpaRepository).findByIdForUpdate(ANSWER_ID);
    }

    @Test
    @DisplayName("No bloquea la respuesta cuando el usuario no tiene acceso a la cohorte")
    void shouldNotLockAnswerWhenRoleHasNoAccess() {
        UserIdentity user = createVoter();
        stubAnswer(createAnswer(false));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class);

        verify(answerJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Rechaza el voto en respuesta si el post cambio de cohorte tras resolver el rol")
    void shouldRejectAnswerWhoseCohortChangedAfterRoleResolution() {
        UserIdentity user = createVoter();
        PostEntity before = createPost("OPEN", false);
        PostEntity moved = createPost("OPEN", false);
        moved.setCohortId(UUID.randomUUID());
        stubAnswer(createAnswer(false));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(before), Optional.of(moved));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(answerVoteJpaRepository);
    }

    // ==========================================
    // Visibility (issue 120)
    // ==========================================

    @Test
    @DisplayName("Votar un post que el usuario no puede ver responde 404 sin registrar el voto")
    void shouldRejectVoteOnPostTheUserCannotSee() {
        PostEntity post = createPost("HIDDEN", false);
        UserIdentity user = createVoter();
        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(postVoteJpaRepository);
        verify(postJpaRepository, never()).updateVoteCounters(any(), anyInt(), anyInt(), anyInt());
        verify(postJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("La visibilidad del voto se evalua con el rol de cohorte agregado a la identidad")
    void shouldEvaluateVisibilityWithTheCohortRole() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT_MODERATOR);
        when(postVoteJpaRepository.findByPostIdAndUserId(POST_ID, VOTER_ID)).thenReturn(Optional.empty());
        when(postJpaRepository.updateVoteCounters(POST_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        voteService.votePost(POST_ID, new VoteRequest(1), user);

        ArgumentCaptor<UserIdentity> viewer = ArgumentCaptor.forClass(UserIdentity.class);
        verify(postVisibilityService).canViewPostThread(eq(post), viewer.capture());
        assertThat(viewer.getValue().hasRole("STUDENT_MODERATOR")).isTrue();
    }

    @Test
    @DisplayName("Evalua la visibilidad del hilo antes de bloquear el post y no la repite bajo el lock")
    void shouldEvaluateVisibilityBeforeLockingThePostAndOnlyOnce() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.updateVoteCounters(POST_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        voteService.votePost(POST_ID, new VoteRequest(1), user);

        InOrder order = inOrder(cohortPermissionService, postVisibilityService, postJpaRepository);
        order.verify(cohortPermissionService).resolveRole(COHORT_ID, user);
        order.verify(postVisibilityService).canViewPostThread(eq(post), any());
        order.verify(postJpaRepository).findByIdForUpdate(POST_ID);
        verify(postVisibilityService, times(1)).canViewPostThread(any(), any());
    }

    @Test
    @DisplayName("Un post ocultado mientras se resolvia el rol responde 404 bajo el lock")
    void shouldRejectPostHiddenAfterTheVisibilityWasResolved() {
        PostEntity post = createPost("HIDDEN", false);
        UserIdentity user = createVoter();
        stubPost(post);
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.hidesFrom(eq(post), any())).thenReturn(true);

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(postVoteJpaRepository);
    }

    @Test
    @DisplayName("Votar una respuesta oculta responde 404 a quien no ve contenido oculto")
    void shouldRejectVoteOnHiddenAnswerForWhoCannotSeeIt() {
        PostAnswerEntity answer = createAnswer(false);
        answer.setHidden(true);
        UserIdentity user = createVoter();
        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.seesHiddenContent(any())).thenReturn(false);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(answerVoteJpaRepository);
        verify(answerJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Quien ve contenido oculto puede votar una respuesta oculta")
    void shouldAcceptVoteOnHiddenAnswerForWhoCanSeeIt() {
        PostAnswerEntity answer = createAnswer(false);
        answer.setHidden(true);
        UserIdentity user = createVoter();
        stubAnswer(answer);
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.PROFESSOR);
        when(postVisibilityService.seesHiddenContent(any())).thenReturn(true);
        when(answerVoteJpaRepository.findByAnswerIdAndUserId(ANSWER_ID, VOTER_ID)).thenReturn(Optional.empty());
        when(answerJpaRepository.updateVoteCounters(ANSWER_ID, 1, 1, 0)).thenReturn(new VoteCounts(1, 1, 0));

        assertThat(voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user).score()).isEqualTo(1);
    }

    @Test
    @DisplayName("Votar la respuesta de un post que el usuario no puede ver responde 404")
    void shouldRejectVoteOnAnswerOfAPostTheUserCannotSee() {
        PostEntity post = createPost("OPEN", false);
        UserIdentity user = createVoter();
        stubAnswer(createAnswer(false));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(post));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postVisibilityService.canViewPostThread(eq(post), any())).thenReturn(false);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(answerVoteJpaRepository);
        verify(answerJpaRepository, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("Una respuesta ocultada mientras se resolvia el rol responde 404 bajo el lock")
    void shouldRejectAnswerHiddenAfterTheVisibilityWasResolved() {
        PostAnswerEntity visible = createAnswer(false);
        PostAnswerEntity hidden = createAnswer(false);
        hidden.setHidden(true);
        UserIdentity user = createVoter();
        when(answerJpaRepository.findById(ANSWER_ID)).thenReturn(Optional.of(visible));
        when(answerJpaRepository.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.of(hidden));
        when(postJpaRepository.findById(POST_ID)).thenReturn(Optional.of(createPost("OPEN", false)));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> voteService.voteAnswer(ANSWER_ID, new VoteRequest(1), user))
                .isInstanceOf(CommunityException.class)
                .satisfies(ex -> assertThat(((CommunityException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(answerVoteJpaRepository);
    }

    @Test
    @DisplayName("Un foro archivado rechaza el voto en un post con 409, tambien al quitarlo")
    void shouldThrow409WhenForumIsArchivedOnPost() {
        UserIdentity user = createVoter();
        stubPost(createPost("OPEN", false));
        when(cohortPermissionService.resolveRole(COHORT_ID, user)).thenReturn(CommunityRole.STUDENT);
        when(postJpaRepository.lockForumArchived(POST_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> voteService.votePost(POST_ID, new VoteRequest(1), user))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        verifyNoInteractions(postVoteJpaRepository);
    }

}
