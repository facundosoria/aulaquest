package ar.edu.utn.frc.tup.p4.community.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
 * Integration test against PostgreSQL 16 Testcontainers for POST /answers/{answerId}/accept.
 */
@SuppressWarnings("PMD.CommentSize")
class AnswerAcceptEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private PostAnswerJpaRepository postAnswerRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;
    private UUID answererUserId;
    private UUID otherAnswererUserId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        answererUserId = UUID.randomUUID();
        otherAnswererUserId = UUID.randomUUID();
        postId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);

        PostEntity questionPost = PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", false);
        questionPost.setStatus("OPEN");
        postRepository.saveAndFlush(questionPost);

        jdbc.update("DELETE FROM outbox_events");
    }

    private PostAnswerEntity createAnswer(UUID authorId, boolean isAccepted) {
        Instant now = Instant.now();
        PostAnswerEntity entity = new PostAnswerEntity();
        entity.setId(UUID.randomUUID());
        entity.setPostId(postId);
        entity.setAuthorUserId(authorId);
        entity.setContentMarkdown("Respuesta de prueba markdown");
        entity.setScore(0);
        entity.setUpvotesCount(0);
        entity.setDownvotesCount(0);
        entity.setAccepted(isAccepted);
        entity.setTeacherValidated(false);
        entity.setHidden(false);
        entity.setDeleted(false);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return postAnswerRepository.saveAndFlush(entity);
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept marca aceptada y emite evento al outbox")
    void acceptAnswerMarksAcceptedAndEmitsOutbox() throws Exception {
        PostAnswerEntity answer = createAnswer(answererUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.answers[0].id").value(answer.getId().toString()))
                .andExpect(jsonPath("$.answers[0].is_accepted").value(true));

        PostAnswerEntity persisted = postAnswerRepository.findById(answer.getId()).orElseThrow();
        assertThat(persisted.isAccepted()).isTrue();

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(1);

        Map<String, Object> outboxRow = jdbc.queryForMap(
                "SELECT topic, message_key, event_type, payload FROM outbox_events");
        assertThat(outboxRow.get("topic")).isEqualTo("community.events");
        assertThat(outboxRow.get("message_key")).isEqualTo(answererUserId.toString());
        assertThat(outboxRow.get("event_type")).isEqualTo("COMMUNITY_ANSWER_ACCEPTED");

        JsonNode envelopeNode = objectMapper.readTree(String.valueOf(outboxRow.get("payload")));
        assertThat(envelopeNode.get("event_type").asText()).isEqualTo("COMMUNITY_ANSWER_ACCEPTED");
        assertThat(envelopeNode.get("event_version").asInt()).isEqualTo(1);

        JsonNode payloadNode = envelopeNode.get("payload");
        assertThat(payloadNode.get("recipient_user_id").asText()).isEqualTo(answererUserId.toString());
        assertThat(payloadNode.get("actor_user_id").asText()).isEqualTo(authorUserId.toString());
        assertThat(payloadNode.get("post_id").asText()).isEqualTo(postId.toString());
        assertThat(payloadNode.get("answer_id").asText()).isEqualTo(answer.getId().toString());
        assertThat(payloadNode.get("cohort_id").asText()).isEqualTo(cohortId.toString());
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept desmarca respuesta previamente aceptada (toggle off) sin evento")
    void acceptAnswerTogglesOffAlreadyAcceptedAnswerWithoutEvent() throws Exception {
        PostAnswerEntity answer = createAnswer(answererUserId, true);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.answers[0].is_accepted").value(false));

        PostAnswerEntity persisted = postAnswerRepository.findById(answer.getId()).orElseThrow();
        assertThat(persisted.isAccepted()).isFalse();

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(0);
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept reemplaza respuesta previa respetando indice unico parcial")
    void acceptAnswerReplacesPreviouslyAcceptedAnswer() throws Exception {
        PostAnswerEntity answer1 = createAnswer(answererUserId, true);
        PostAnswerEntity answer2 = createAnswer(otherAnswererUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer2.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()));

        PostAnswerEntity persisted1 = postAnswerRepository.findById(answer1.getId()).orElseThrow();
        PostAnswerEntity persisted2 = postAnswerRepository.findById(answer2.getId()).orElseThrow();
        assertThat(persisted1.isAccepted()).isFalse();
        assertThat(persisted2.isAccepted()).isTrue();

        Integer acceptedCount = jdbc.queryForObject(
                "SELECT count(*) FROM post_answers WHERE post_id = ? AND is_accepted = true",
                Integer.class, postId);
        assertThat(acceptedCount).isEqualTo(1);

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(1);

        Map<String, Object> outboxRow = jdbc.queryForMap(
                "SELECT message_key, event_type FROM outbox_events");
        assertThat(outboxRow.get("message_key")).isEqualTo(otherAnswererUserId.toString());
        assertThat(outboxRow.get("event_type")).isEqualTo("COMMUNITY_ANSWER_ACCEPTED");
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept en auto-respuesta responde 422 y no emite evento al outbox")
    void acceptAnswerSelfAnswerIsRejected() throws Exception {
        PostAnswerEntity selfAnswer = createAnswer(authorUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept", selfAnswer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-acceptance"));

        PostAnswerEntity persisted = postAnswerRepository.findById(selfAnswer.getId()).orElseThrow();
        assertThat(persisted.isAccepted()).isFalse();

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(0);
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept responde 403 cuando el actor no es autor de la pregunta")
    void acceptAnswerNonAuthorReturns403() throws Exception {
        PostAnswerEntity answer = createAnswer(answererUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        PostAnswerEntity persisted = postAnswerRepository.findById(answer.getId()).orElseThrow();
        assertThat(persisted.isAccepted()).isFalse();
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept responde 409 cuando la publicacion esta bloqueada")
    void acceptAnswerPostLockedReturns409() throws Exception {
        PostAnswerEntity answer = createAnswer(answererUserId, false);
        jdbc.update("UPDATE posts SET status = 'LOCKED' WHERE id = ?", postId);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept responde 409 cuando la comunidad es de solo lectura")
    void acceptAnswerCommunityReadOnlyReturns409() throws Exception {
        PostAnswerEntity answer = createAnswer(answererUserId, false);
        jdbc.update("UPDATE cohort_communities SET status = 'READ_ONLY' WHERE cohort_id = ?", cohortId);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept responde 404 cuando la respuesta no existe")
    void acceptAnswerNotFoundReturns404() throws Exception {
        mvc.perform(post("/api/community/answers/{answerId}/accept", UUID.randomUUID())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept responde 409 cuando la publicacion no es de tipo QUESTION")
    void acceptAnswerNonQuestionPostReturns409() throws Exception {
        jdbc.update("UPDATE posts SET post_type = 'CHALLENGE_RESOLUTION' WHERE id = ?", postId);
        PostAnswerEntity answer = createAnswer(answererUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Concurrencia: accept simultaneo sobre la misma respuesta alterna estado sin duplicar eventos")
    void concurrentAcceptOnSameAnswerTogglesWithoutDuplicateEvents() throws Exception {
        final PostAnswerEntity answer = createAnswer(answererUserId, false);
        final int threadCount = 2;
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
                    final int status = mvc.perform(post("/api/community/answers/{answerId}/accept", answer.getId())
                                    .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                                    .accept(MediaType.APPLICATION_JSON))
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

        final PostAnswerEntity persisted = postAnswerRepository.findById(answer.getId()).orElseThrow();
        assertThat(persisted.isAccepted()).isFalse();

        final Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Concurrencia: accept simultaneo en respuestas distintas serializa sin violar constraint parcial")
    void concurrentAcceptOnDifferentAnswersSerializesCorrectly() throws Exception {
        final PostAnswerEntity answer1 = createAnswer(answererUserId, false);
        final PostAnswerEntity answer2 = createAnswer(otherAnswererUserId, false);
        final int threadCount = 2;
        final ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch readyLatch = new CountDownLatch(threadCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(threadCount);
        final List<Integer> statusCodes = Collections.synchronizedList(new ArrayList<>());

        final UUID[] targetAnswers = {answer1.getId(), answer2.getId()};
        for (int i = 0; i < threadCount; i++) {
            final UUID targetId = targetAnswers[i];
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    final int status = mvc.perform(post("/api/community/answers/{answerId}/accept", targetId)
                                    .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                                    .accept(MediaType.APPLICATION_JSON))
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

        final Integer acceptedCount = jdbc.queryForObject(
                "SELECT count(*) FROM post_answers WHERE post_id = ? AND is_accepted = true",
                Integer.class, postId);
        assertThat(acceptedCount).isEqualTo(1);

        final Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(2);
    }

    @Test
    @DisplayName("POST /answers/{answerId}/accept respeta parametros page y size")
    void acceptAnswerWithPaginationReturnsRequestedSlice() throws Exception {
        PostAnswerEntity answer1 = createAnswer(answererUserId, false);
        createAnswer(otherAnswererUserId, false);

        mvc.perform(post("/api/community/answers/{answerId}/accept?page=0&size=1", answer1.getId())
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(postId.toString()))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total_answers").value(2))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.answers.length()").value(1));
    }
}
