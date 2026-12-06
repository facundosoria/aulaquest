package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.AnswerVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Integration test verifying vote endpoints against real PostgreSQL container.
 */
@SuppressWarnings("PMD.CommentSize")
class VoteEndpointsIT extends AbstractIntegrationTest {

    /** Upvote numeric value. */
    private static final int UPVOTE = 1;

    /** Downvote numeric value. */
    private static final int DOWNVOTE = -1;

    /** JPA repository for posts. */
    @Autowired
    private PostJpaRepository postRepository;

    /** JPA repository for post answers. */
    @Autowired
    private PostAnswerJpaRepository postAnswerRepository;

    /** JPA repository for post votes. */
    @Autowired
    private PostVoteJpaRepository postVoteRepository;

    /** JPA repository for answer votes. */
    @Autowired
    private AnswerVoteJpaRepository answerVoteRepository;

    /** JPA repository for cohort communities. */
    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    /** Mocked storage port. */
    /** Mocked cohort membership port. */
    /** Active cohort identifier. */
    private UUID cohortId;

    /** Active forum identifier. */
    private UUID forumId;

    /** Post author user identifier. */
    private UUID authorUserId;

    /** Answer author user identifier. */
    private UUID answerAuthorUserId;

    /** Voter user identifier. */
    private UUID voterUserId;

    /** Stranger user identifier without membership. */
    private UUID strangerUserId;

    /** Test post identifier. */
    private UUID postId;

    /** Test answer identifier. */
    private UUID answerId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        answerAuthorUserId = UUID.randomUUID();
        voterUserId = UUID.randomUUID();
        strangerUserId = UUID.randomUUID();
        postId = UUID.randomUUID();
        answerId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        when(cohortMembershipPort.findRole(any(), eq(strangerUserId))).thenReturn(Optional.empty());

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);

        PostEntity post = PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Como funciona el voting toggle", "Detalle de la consulta...", false);
        post.setStatus("OPEN");
        postRepository.saveAndFlush(post);

        PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(answerId);
        answer.setPostId(postId);
        answer.setAuthorUserId(answerAuthorUserId);
        answer.setContentMarkdown("Esta es una solucion detallada.");
        answer.setDeleted(false);
        answer.setAccepted(false);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        postAnswerRepository.saveAndFlush(answer);
    }

    @Test
    @DisplayName("Ciclo completo de voto en publicacion: toggle inicial, cambio de signo y cancelacion")
    void postVoteCycleWithToggleAndSwitch() throws Exception {
        // 1. Upvote inicial (+1)
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.upvotes_count").value(1))
                .andExpect(jsonPath("$.downvotes_count").value(0))
                .andExpect(jsonPath("$.my_vote").value(UPVOTE));

        PostEntity postAfterUpvote = postRepository.findById(postId).orElseThrow();
        assertThat(postAfterUpvote.getScore()).isEqualTo(1);
        assertThat(postAfterUpvote.getUpvotesCount()).isEqualTo(1);
        assertThat(postAfterUpvote.getDownvotesCount()).isZero();

        Optional<PostVoteEntity> voteAfterUpvote = postVoteRepository.findByPostIdAndUserId(postId, voterUserId);
        assertThat(voteAfterUpvote).isPresent();
        assertThat(voteAfterUpvote.get().getVoteValue()).isEqualTo((short) UPVOTE);

        // 2. Cambio a Downvote (-1)
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":-1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(-1))
                .andExpect(jsonPath("$.upvotes_count").value(0))
                .andExpect(jsonPath("$.downvotes_count").value(1))
                .andExpect(jsonPath("$.my_vote").value(DOWNVOTE));

        PostEntity postAfterSwitch = postRepository.findById(postId).orElseThrow();
        assertThat(postAfterSwitch.getScore()).isEqualTo(-1);
        assertThat(postAfterSwitch.getUpvotesCount()).isZero();
        assertThat(postAfterSwitch.getDownvotesCount()).isEqualTo(1);

        Optional<PostVoteEntity> voteAfterSwitch = postVoteRepository.findByPostIdAndUserId(postId, voterUserId);
        assertThat(voteAfterSwitch).isPresent();
        assertThat(voteAfterSwitch.get().getVoteValue()).isEqualTo((short) DOWNVOTE);

        // 3. Cancelacion de voto enviando mismo valor (-1)
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":-1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.upvotes_count").value(0))
                .andExpect(jsonPath("$.downvotes_count").value(0))
                .andExpect(jsonPath("$.my_vote").value(0));

        PostEntity postAfterCancel = postRepository.findById(postId).orElseThrow();
        assertThat(postAfterCancel.getScore()).isZero();
        assertThat(postAfterCancel.getUpvotesCount()).isZero();
        assertThat(postAfterCancel.getDownvotesCount()).isZero();

        Optional<PostVoteEntity> voteAfterCancel = postVoteRepository.findByPostIdAndUserId(postId, voterUserId);
        assertThat(voteAfterCancel).isEmpty();
    }

    @Test
    @DisplayName("Ciclo completo de voto en respuesta: toggle inicial, cambio de signo y cancelacion")
    void answerVoteCycleWithToggleAndSwitch() throws Exception {
        // 1. Downvote inicial (-1)
        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":-1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(-1))
                .andExpect(jsonPath("$.upvotes_count").value(0))
                .andExpect(jsonPath("$.downvotes_count").value(1))
                .andExpect(jsonPath("$.my_vote").value(DOWNVOTE));

        PostAnswerEntity answerAfterDownvote = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answerAfterDownvote.getScore()).isEqualTo(-1);
        assertThat(answerAfterDownvote.getUpvotesCount()).isZero();
        assertThat(answerAfterDownvote.getDownvotesCount()).isEqualTo(1);

        // 2. Cambio a Upvote (+1)
        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.upvotes_count").value(1))
                .andExpect(jsonPath("$.downvotes_count").value(0))
                .andExpect(jsonPath("$.my_vote").value(UPVOTE));

        PostAnswerEntity answerAfterSwitch = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answerAfterSwitch.getScore()).isEqualTo(1);
        assertThat(answerAfterSwitch.getUpvotesCount()).isEqualTo(1);
        assertThat(answerAfterSwitch.getDownvotesCount()).isZero();

        // 3. Cancelacion de voto (+1)
        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.upvotes_count").value(0))
                .andExpect(jsonPath("$.downvotes_count").value(0))
                .andExpect(jsonPath("$.my_vote").value(0));

        PostAnswerEntity answerAfterCancel = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answerAfterCancel.getScore()).isZero();
        assertThat(answerAfterCancel.getUpvotesCount()).isZero();
        assertThat(answerAfterCancel.getDownvotesCount()).isZero();

        Optional<AnswerVoteEntity> voteAfterCancel = answerVoteRepository.findByAnswerIdAndUserId(
                answerId, voterUserId);
        assertThat(voteAfterCancel).isEmpty();
    }

    @Test
    @DisplayName("Rechazo de auto-voto en publicacion con 422 self-vote")
    void selfVoteOnPostRejectedWith422() throws Exception {
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-vote"));

        PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.getScore()).isZero();
    }

    @Test
    @DisplayName("Rechazo de auto-voto en respuesta con 422 self-vote")
    void selfVoteOnAnswerRejectedWith422() throws Exception {
        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(answerAuthorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-vote"));

        PostAnswerEntity answer = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answer.getScore()).isZero();
    }

    @Test
    @DisplayName("Rechazo de voto en publicacion bloqueada con 409 conflict")
    void voteOnLockedPostRejectedWith409() throws Exception {
        PostEntity post = postRepository.findById(postId).orElseThrow();
        post.setStatus("LOCKED");
        postRepository.saveAndFlush(post);

        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Rechazo de voto en comunidad read-only con 409 conflict")
    void voteInReadOnlyCommunityRejectedWith409() throws Exception {
        CohortCommunityEntity cohort = cohortRepository.findByCohortId(cohortId).orElseThrow();
        cohort.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(cohort);

        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("Rechazo de voto con 403 Forbidden cuando el usuario no pertenece a la cohorte")
    void voteForbiddenWhenNoCohortMembership() throws Exception {
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(strangerUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("Rechazo de payload invalido con 422")
    void voteInvalidPayloadRejectedWith422() throws Exception {
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":0}"))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":5}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("Votar una publicacion oculta responde 404 a quien no la puede ver")
    void voteOnHiddenPostRejectedWith404() throws Exception {
        jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);

        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotFound());

        assertThat(postVoteRepository.findByPostIdAndUserId(postId, voterUserId)).isEmpty();
        assertThat(postRepository.findById(postId).orElseThrow().getScore()).isZero();
    }

    @Test
    @DisplayName("Votar una respuesta oculta responde 404 al alumno y la acepta del docente")
    void voteOnHiddenAnswerOnlyByWhoCanSeeIt() throws Exception {
        final UUID professorId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(any(), eq(professorId))).thenReturn(Optional.of("PROFESSOR"));
        jdbc.update("UPDATE post_answers SET is_hidden = true WHERE id = ?", answerId);

        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(1));
    }

    @Test
    @DisplayName("Votar una resolucion no liberada responde 404 y una liberada se acepta (D18)")
    void voteOnResolutionFollowsItsRelease() throws Exception {
        final UUID locked = insertResolution(UUID.randomUUID());
        final UUID releasedChallenge = UUID.randomUUID();
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) VALUES (?, ?, now())",
                cohortId, releasedChallenge);
        final UUID released = insertResolution(releasedChallenge);

        mvc.perform(put("/api/community/posts/{postId}/vote", locked)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/community/posts/{postId}/vote", released)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk());
    }

    private UUID insertResolution(final UUID challengeId) {
        final UUID resolutionId = UUID.randomUUID();
        final PostEntity resolution = PostTestFactory.createWithForum(
                resolutionId, cohortId, forumId, authorUserId, "CHALLENGE_RESOLUTION", challengeId,
                "Mi resolucion del desafio", "Codigo de la resolucion", false);
        resolution.setStatus("OPEN");
        postRepository.saveAndFlush(resolution);
        return resolutionId;
    }

    @Test
    @DisplayName("Rechazo de voto en respuesta cuando el post padre esta borrado con 404")
    void voteOnAnswerRejectedWhenParentPostIsDeletedWith404() throws Exception {
        final PostEntity post = postRepository.findById(postId).orElseThrow();
        post.setDeleted(true);
        postRepository.saveAndFlush(post);

        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("Concurrencia: votos simultaneos del mismo usuario en post alternan sin race condition")
    void concurrentPostVotesFromSameUserShouldToggleWithoutConflict() throws Exception {
        final int threadCount = 8;
        final ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch readyLatch = new CountDownLatch(threadCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(threadCount);
        final List<Integer> statusCodes = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    final int status = mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                                    .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"value\":1}"))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    statusCodes.add(status);
                } catch (Exception e) {
                    statusCodes.add(500);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown();
        doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(statusCodes).hasSize(threadCount).allMatch(code -> code == 200);

        final PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.getScore()).isZero();
        assertThat(post.getUpvotesCount()).isZero();
        assertThat(post.getDownvotesCount()).isZero();
        assertThat(postVoteRepository.findByPostIdAndUserId(postId, voterUserId)).isEmpty();
    }

    @Test
    @DisplayName("Concurrencia: multiples usuarios votando simultaneamente en post actualizan contadores")
    void concurrentPostVotesFromDistinctUsersShouldUpdateCountersAtomically() throws Exception {
        final int userCount = 10;
        final List<UUID> voters = new ArrayList<>();
        for (int i = 0; i < userCount; i++) {
            voters.add(UUID.randomUUID());
        }

        final ExecutorService executor = Executors.newFixedThreadPool(userCount);
        final CountDownLatch readyLatch = new CountDownLatch(userCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(userCount);
        final List<Integer> statusCodes = Collections.synchronizedList(new ArrayList<>());

        for (final UUID voterId : voters) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    final int status = mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                                    .with(IdentityRequests.asUser(voterId, "STUDENT"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"value\":1}"))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    statusCodes.add(status);
                } catch (Exception e) {
                    statusCodes.add(500);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown();
        doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(statusCodes).hasSize(userCount).allMatch(code -> code == 200);

        final PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.getScore()).isEqualTo(userCount);
        assertThat(post.getUpvotesCount()).isEqualTo(userCount);
        assertThat(post.getDownvotesCount()).isZero();
        assertThat(postVoteRepository.findAll()).hasSize(userCount);
    }

    @Test
    @DisplayName("Concurrencia: multiples usuarios votando simultaneamente en respuesta actualizan contadores")
    void concurrentAnswerVotesFromDistinctUsersShouldUpdateCountersAtomically() throws Exception {
        final int userCount = 10;
        final List<UUID> voters = new ArrayList<>();
        for (int i = 0; i < userCount; i++) {
            voters.add(UUID.randomUUID());
        }

        final ExecutorService executor = Executors.newFixedThreadPool(userCount);
        final CountDownLatch readyLatch = new CountDownLatch(userCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(userCount);
        final List<Integer> statusCodes = Collections.synchronizedList(new ArrayList<>());

        for (final UUID voterId : voters) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    final int status = mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                                    .with(IdentityRequests.asUser(voterId, "STUDENT"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"value\":1}"))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                    statusCodes.add(status);
                } catch (Exception e) {
                    statusCodes.add(500);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown();
        doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(statusCodes).hasSize(userCount).allMatch(code -> code == 200);

        final PostAnswerEntity answer = postAnswerRepository.findById(answerId).orElseThrow();
        assertThat(answer.getScore()).isEqualTo(userCount);
        assertThat(answer.getUpvotesCount()).isEqualTo(userCount);
        assertThat(answer.getDownvotesCount()).isZero();
        assertThat(answerVoteRepository.findAll()).hasSize(userCount);
    }

    @Test
    @DisplayName("GET /posts/{id} devuelve my_vote en post y en respuestas segun el usuario autenticado")
    void threadDetailReturnsMyVoteForPostAndAnswers() throws Exception {
        UUID secondAnswerId = UUID.randomUUID();
        PostAnswerEntity secondAnswer = new PostAnswerEntity();
        secondAnswer.setId(secondAnswerId);
        secondAnswer.setPostId(postId);
        secondAnswer.setAuthorUserId(authorUserId);
        secondAnswer.setContentMarkdown("Segunda respuesta para verificar voto");
        secondAnswer.setDeleted(false);
        secondAnswer.setAccepted(false);
        secondAnswer.setCreatedAt(Instant.now());
        secondAnswer.setUpdatedAt(Instant.now());
        postAnswerRepository.saveAndFlush(secondAnswer);

        // voter votes +1 on post and -1 on first answer
        mvc.perform(put("/api/community/posts/{postId}/vote", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}"))
                .andExpect(status().isOk());

        mvc.perform(put("/api/community/answers/{answerId}/vote", answerId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":-1}"))
                .andExpect(status().isOk());

        // voter views thread
        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(voterUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.my_vote").value(1))
                .andExpect(jsonPath("$.answers[?(@.id == '" + answerId + "')].my_vote").value(-1))
                .andExpect(jsonPath("$.answers[?(@.id == '" + secondAnswerId + "')].my_vote").value(0));

        // other user views thread: both post and answers have my_vote = 0
        UUID otherUserId = UUID.randomUUID();
        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(otherUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.my_vote").value(0))
                .andExpect(jsonPath("$.answers[?(@.id == '" + answerId + "')].my_vote").value(0))
                .andExpect(jsonPath("$.answers[?(@.id == '" + secondAnswerId + "')].my_vote").value(0));
    }
}
