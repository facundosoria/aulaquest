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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Real integration test with PostgreSQL 16 container for POST /posts/{postId}/answers.
 */
class AnswerEndpointIT extends AbstractIntegrationTest {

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
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        answererUserId = UUID.randomUUID();
        postId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));

        // 1. Cohort Community
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));

        // 2. Forum
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);

        // 3. Question Post
        PostEntity questionPost = PostTestFactory.createWithForum(
                postId, cohortId, forumId, authorUserId, "QUESTION", null,
                "Como resolver NullPointerException", "Detalle del error...", false);
        questionPost.setStatus("OPEN");
        postRepository.saveAndFlush(questionPost);
    }

    @Test
    @DisplayName("POST /answers crea respuesta en BD, incrementa contador y emite evento al outbox")
    void createAnswerSuccessfullyPersistsAndEmitsOutbox() throws Exception {
        String answerContent = "Debes validar con Objects.nonNull o un condicional if.";

        String responseJson = mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"" + answerContent + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.post_id").value(postId.toString()))
                .andExpect(jsonPath("$.author_user_id").value(answererUserId.toString()))
                .andExpect(jsonPath("$.author.user_id").value(answererUserId.toString()))
                .andExpect(jsonPath("$.content_markdown").value(answerContent))
                .andExpect(jsonPath("$.is_accepted").value(false))
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.my_vote").value(0))
                .andReturn().getResponse().getContentAsString();

        JsonNode root = objectMapper.readTree(responseJson);
        UUID createdAnswerId = UUID.fromString(root.get("id").asText());

        // 1. Verify in post_answers table
        Optional<PostAnswerEntity> persistedAnswer = postAnswerRepository.findById(createdAnswerId);
        assertThat(persistedAnswer).isPresent();
        assertThat(persistedAnswer.get().getContentMarkdown()).isEqualTo(answerContent);
        assertThat(persistedAnswer.get().getAuthorUserId()).isEqualTo(answererUserId);
        assertThat(persistedAnswer.get().getPostId()).isEqualTo(postId);

        // 2. Verify posts.answers_count incremented to 1
        PostEntity updatedPost = postRepository.findById(postId).orElseThrow();
        assertThat(updatedPost.getAnswersCount()).isEqualTo(1);

        // 3. Verify outbox_events row
        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(1);

        Map<String, Object> outboxRow = jdbc.queryForMap(
                "SELECT topic, message_key, event_type, payload, published_at FROM outbox_events");
        assertThat(outboxRow.get("topic")).isEqualTo("community.events");
        assertThat(outboxRow.get("message_key")).isEqualTo(authorUserId.toString());
        assertThat(outboxRow.get("event_type")).isEqualTo("COMMUNITY_ANSWER_RECEIVED");
        assertThat(outboxRow.get("published_at")).isNull();

        String payloadJson = String.valueOf(outboxRow.get("payload"));
        JsonNode envelopeNode = objectMapper.readTree(payloadJson);
        assertThat(envelopeNode.get("event_type").asText()).isEqualTo("COMMUNITY_ANSWER_RECEIVED");
        assertThat(envelopeNode.get("event_version").asInt()).isEqualTo(1);

        JsonNode payloadNode = envelopeNode.get("payload");
        assertThat(payloadNode.get("recipient_user_id").asText()).isEqualTo(authorUserId.toString());
        assertThat(payloadNode.get("actor_user_id").asText()).isEqualTo(answererUserId.toString());
        assertThat(payloadNode.get("post_id").asText()).isEqualTo(postId.toString());
        assertThat(payloadNode.get("post_title").asText()).isEqualTo("Como resolver NullPointerException");
        assertThat(payloadNode.get("cohort_id").asText()).isEqualTo(cohortId.toString());
        assertThat(payloadNode.get("answer_id").asText()).isEqualTo(createdAnswerId.toString());
    }

    @Test
    @DisplayName("POST /answers cuando el autor responde su propia publicacion no genera evento en outbox (no auto-aviso)")
    void createAnswerByAuthorDoesNotEmitOutboxEvent() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Ya encontre la solucion, era un typo.\"}"))
                .andExpect(status().isCreated());

        PostEntity updatedPost = postRepository.findById(postId).orElseThrow();
        assertThat(updatedPost.getAnswersCount()).isEqualTo(1);

        Integer outboxCount = jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
        assertThat(outboxCount).isEqualTo(0);
    }

    @Test
    @DisplayName("POST /answers responde 409 cuando el post esta en estado CLOSED")
    void createAnswerWhenPostClosedReturnsConflict() throws Exception {
        PostEntity post = postRepository.findById(postId).orElseThrow();
        post.setStatus("CLOSED");
        postRepository.saveAndFlush(post);

        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"No deberia permitir responder.\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("POST /answers responde 409 cuando la comunidad de cohorte esta en READ_ONLY")
    void createAnswerWhenCohortReadOnlyReturnsConflict() throws Exception {
        CohortCommunityEntity cohort = cohortRepository.findByCohortId(cohortId).orElseThrow();
        cohort.setStatus("READ_ONLY");
        cohortRepository.saveAndFlush(cohort);

        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Comunidad cerrada por fin de cursado.\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("POST /answers responde 403 cuando el usuario no pertenece a la cohorte")
    void createAnswerWhenNonMemberReturnsAccessDenied() throws Exception {
        when(cohortMembershipPort.findRole(cohortId, answererUserId)).thenReturn(Optional.empty());

        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Usuario externo a la cohorte.\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("POST /answers responde 404 cuando la publicacion no existe")
    void createAnswerWhenPostNotFoundReturnsNotFound() throws Exception {
        UUID nonexistentPostId = UUID.randomUUID();

        mvc.perform(post("/api/community/posts/{postId}/answers", nonexistentPostId)
                        .with(IdentityRequests.asUser(answererUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Publicacion inexistente.\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }
}
