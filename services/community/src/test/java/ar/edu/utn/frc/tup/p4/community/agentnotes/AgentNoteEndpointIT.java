package ar.edu.utn.frc.tup.p4.community.agentnotes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteResolutionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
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
 * Agent notes end to end on PostgreSQL (D19): a mention stores a pending note
 * and its outbox event in the write transaction, the answer of llm-service
 * completes it, and the thread shows it with the usual masking and moderation.
 */
class AgentNoteEndpointIT extends AbstractIntegrationTest {

    private static final String CITATIONS =
            "[{\"document_id\":\"0f8e7d6c-1111-4a2b-9c3d-000000000001\",\"document_name\":\"Unidad 3.pdf\","
                    + "\"page_number\":12,\"chunk_index\":4,\"excerpt\":\"Un record es inmutable\"}]";

    @Autowired
    private PostJpaRepository postRepository;

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    @Autowired
    private AgentNoteResolutionService resolutionService;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID cohortId;
    private UUID forumId;
    private UUID authorUserId;
    private UUID studentId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        forumId = UUID.randomUUID();
        authorUserId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        postId = UUID.randomUUID();

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortId, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE"));
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General Forum", authorUserId);
        postRepository.saveAndFlush(question("QUESTION"));
    }

    private PostEntity question(final String postType) {
        PostEntity post = PostTestFactory.createWithForum(postId, cohortId, forumId, authorUserId, postType,
                "CHALLENGE_RESOLUTION".equals(postType) ? UUID.randomUUID() : null,
                "Que es un record", "No entiendo los records de Java", false);
        post.setStatus("OPEN");
        return post;
    }

    private UUID answerWithMention() throws Exception {
        String body = mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Yo tampoco, @agente nos ayudas?\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(body).get("id").asText());
    }

    private UUID noteId() {
        return jdbc.queryForObject("SELECT id FROM post_agent_notes WHERE post_id = ?", UUID.class, postId);
    }

    @Test
    @DisplayName("Una respuesta con @agente crea la nota PENDING y emite COMMUNITY_AGENT_MENTIONED con key request_id")
    void mentionStoresPendingNoteAndOutboxEvent() throws Exception {
        UUID answerId = answerWithMention();

        Map<String, Object> note = jdbc.queryForMap(
                "SELECT id, status, trigger_type, trigger_id, answer_id, requested_by_user_id "
                        + "FROM post_agent_notes WHERE post_id = ?", postId);
        assertThat(note.get("status")).isEqualTo("PENDING");
        assertThat(note.get("trigger_type")).isEqualTo("ANSWER");
        assertThat(note.get("trigger_id")).isEqualTo(answerId);
        assertThat(note.get("answer_id")).isEqualTo(answerId);
        assertThat(note.get("requested_by_user_id")).isEqualTo(studentId);

        Map<String, Object> outbox = jdbc.queryForMap("SELECT topic, message_key, payload FROM outbox_events "
                + "WHERE event_type = 'COMMUNITY_AGENT_MENTIONED'");
        assertThat(outbox.get("topic")).isEqualTo("community.events");
        assertThat(outbox.get("message_key")).isEqualTo(note.get("id").toString());
        JsonNode payload = objectMapper.readTree(String.valueOf(outbox.get("payload"))).get("payload");
        assertThat(payload.get("request_id").asText()).isEqualTo(note.get("id").toString());
        assertThat(payload.get("course_cohort_id").asText()).isEqualTo(cohortId.toString());
        assertThat(payload.get("context_type").asText()).isEqualTo("FORUM_ANSWER");
        assertThat(payload.get("context_id").asText()).isEqualTo(postId.toString());
        assertThat(payload.get("message_id").asText()).isEqualTo(answerId.toString());
        assertThat(payload.get("sender_role").asText()).isEqualTo("student");
        assertThat(payload.get("context").get("parent_text").asText()).isEqualTo("No entiendo los records de Java");

        PostEntity post = postRepository.findById(postId).orElseThrow();
        assertThat(post.getAnswersCount()).as("the note is not an answer").isEqualTo(1);
    }

    @Test
    @DisplayName("La cuarta mencion en el hilo deja una nota LIMITED con rate_limited y sin evento")
    void mentionsPastTheLimitStoreLimitedNotesWithoutEvents() throws Exception {
        UUID first = answerWithMention();
        UUID second = answerWithMention();
        UUID third = answerWithMention();
        UUID fourth = answerWithMention();
        UUID fifth = answerWithMention();

        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[?(@.status == 'PENDING')].rate_limited").value(
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(false))))
                .andExpect(jsonPath("$.items[?(@.status == 'PENDING')].trigger_id").value(
                        org.hamcrest.Matchers.containsInAnyOrder(first.toString(), second.toString(),
                                third.toString())))
                .andExpect(jsonPath("$.items[?(@.status == 'LIMITED')].trigger_id").value(
                        org.hamcrest.Matchers.containsInAnyOrder(fourth.toString(), fifth.toString())))
                .andExpect(jsonPath("$.items[?(@.status == 'LIMITED')].rate_limited").value(
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(true))))
                .andExpect(jsonPath("$.items[?(@.status == 'LIMITED')].content_markdown").value(
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.nullValue())));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = "
                + "'COMMUNITY_AGENT_MENTIONED'", Integer.class)).as("only the 3 PENDING notes call llm-service")
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes WHERE is_rate_limited "
                + "AND status = 'LIMITED'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_answers WHERE post_id = ?", Integer.class, postId))
                .as("the limited mentions are stored as messages anyway").isEqualTo(5);
    }

    @Test
    @DisplayName("Un post CHALLENGE_RESOLUTION con @agente no crea nota ni evento")
    void challengeResolutionNeverCallsTheAgent() throws Exception {
        jdbc.update("UPDATE posts SET post_type = 'CHALLENGE_RESOLUTION', challenge_id = ? WHERE id = ?",
                UUID.randomUUID(), postId);
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) "
                + "SELECT cohort_id, challenge_id, now() FROM posts WHERE id = ?", postId);

        mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"@agente esta bien mi solucion?\"}"))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = "
                + "'COMMUNITY_AGENT_MENTIONED'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("El hilo y GET /agent-notes muestran la nota pendiente y luego la respuesta con fuentes")
    void threadShowsPendingThenResolvedNote() throws Exception {
        answerWithMention();
        UUID noteId = noteId();

        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(noteId.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].content_markdown").doesNotExist())
                .andExpect(jsonPath("$.items[0].agent.display_name").value("Agente"));

        resolutionService.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, new AgentResolution(noteId, cohortId,
                AgentNoteStatus.READY, "Un record es una clase inmutable.", CITATIONS));

        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answers_count").value(1))
                .andExpect(jsonPath("$.agent_notes.length()").value(1))
                .andExpect(jsonPath("$.agent_notes[0].status").value("READY"))
                .andExpect(jsonPath("$.agent_notes[0].trigger_type").value("ANSWER"))
                .andExpect(jsonPath("$.agent_notes[0].content_markdown").value("Un record es una clase inmutable."))
                .andExpect(jsonPath("$.agent_notes[0].citations[0].document_name").value("Unidad 3.pdf"))
                .andExpect(jsonPath("$.agent_notes[0].citations[0].page_number").value(12))
                .andExpect(jsonPath("$.agent_notes[0].citations[0].chunk_index").value(4))
                .andExpect(jsonPath("$.agent_notes[0].is_hidden").value(false))
                .andExpect(jsonPath("$.agent_notes[0].score").doesNotExist());
    }

    @Test
    @DisplayName("Si se oculta la respuesta que llamo al agente, la nota tambien queda oculta para un alumno")
    void hiddenTriggerHidesTheNote() throws Exception {
        UUID answerId = answerWithMention();
        resolutionService.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, new AgentResolution(noteId(), cohortId,
                AgentNoteStatus.READY, "Respuesta", null));
        jdbc.update("UPDATE post_answers SET is_hidden = true WHERE id = ?", answerId);

        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId)
                        .with(IdentityRequests.asUser(UUID.randomUUID(), "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].is_hidden").value(true))
                .andExpect(jsonPath("$.items[0].content_markdown").doesNotExist());
    }

    @Test
    @DisplayName("Un docente oculta la nota del agente, se audita y un alumno ya no ve su texto")
    void professorHidesAgentNote() throws Exception {
        answerWithMention();
        UUID noteId = noteId();
        resolutionService.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, new AgentResolution(noteId, cohortId,
                AgentNoteStatus.READY, "Respuesta del agente", null));
        UUID professorId = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, professorId)).thenReturn(Optional.of("PROFESSOR"));

        mvc.perform(post("/api/community/agent-notes/{noteId}/moderation", noteId)
                        .with(IdentityRequests.asUser(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"Respuesta incorrecta\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("AGENT_NOTE"))
                .andExpect(jsonPath("$.hidden").value(true));

        assertThat(jdbc.queryForObject("SELECT target_type FROM moderation_audit_logs", String.class))
                .isEqualTo("AGENT_NOTE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = "
                + "'COMMUNITY_CONTENT_MODERATED'", Integer.class)).as("a note has no author to notify").isZero();
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(jsonPath("$.items[0].is_hidden").value(true))
                .andExpect(jsonPath("$.items[0].content_markdown").doesNotExist());
    }

    @Test
    @DisplayName("Un alumno puede reportar una nota del agente y el reporte la resume")
    void studentReportsAgentNote() throws Exception {
        answerWithMention();
        UUID noteId = noteId();
        resolutionService.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, new AgentResolution(noteId, cohortId,
                AgentNoteStatus.READY, "Texto dudoso del agente", null));

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_type\":\"AGENT_NOTE\",\"target_id\":\"" + noteId
                                + "\",\"reason\":\"OTHER\",\"description\":\"Dice algo falso\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.target_type").value("AGENT_NOTE"));

        assertThat(jdbc.queryForObject("SELECT target_type FROM content_reports", String.class))
                .isEqualTo("AGENT_NOTE");
    }

    @Test
    @DisplayName("Una pregunta nueva con @agente crea su nota con context_type FORUM_POST")
    void questionMentionCreatesPostNote() throws Exception {
        String body = mvc.perform(post("/api/community/forums/{forumId}/posts", forumId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Herencia en Java\",\"content_markdown\":\"@agente que es super()?\","
                                + "\"tags\":[\"java\"],\"post_type\":\"QUESTION\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID newPostId = UUID.fromString(objectMapper.readTree(body).get("id").asText());

        assertThat(jdbc.queryForObject("SELECT trigger_type FROM post_agent_notes WHERE post_id = ?",
                String.class, newPostId)).isEqualTo("POST");
        JsonNode payload = objectMapper.readTree(jdbc.queryForObject("SELECT payload::text FROM outbox_events "
                + "WHERE event_type = 'COMMUNITY_AGENT_MENTIONED'", String.class)).get("payload");
        assertThat(payload.get("context_type").asText()).isEqualTo("FORUM_POST");
        assertThat(payload.get("context").get("thread_title").asText()).isEqualTo("Herencia en Java");
        assertThat(payload.get("context").has("parent_text")).isFalse();
    }

    @Test
    @DisplayName("Un comentario con @agente y la edicion de un comentario crean notas FORUM_COMMENT")
    void commentMentionsCreateCommentNotes() throws Exception {
        mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"@agente lo explicas?\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/api/community/posts/{postId}/comments", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Sin mencion\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID commentId = UUID.fromString(objectMapper.readTree(body).get("id").asText());

        mvc.perform(patch("/api/community/comments/{commentId}", commentId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Ahora con @agente\"}"))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes WHERE trigger_type = 'COMMENT' "
                + "AND comment_id IS NOT NULL", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes WHERE trigger_id = ?",
                Integer.class, commentId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Editar la pregunta para agregar @agente crea una nota FORUM_POST")
    void postEditAddingMentionCreatesNote() throws Exception {
        mvc.perform(patch("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(authorUserId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"No entiendo los records, @agente\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agent_notes[0].status").value("PENDING"));

        assertThat(jdbc.queryForObject("SELECT trigger_type FROM post_agent_notes WHERE trigger_id = ?",
                String.class, postId)).isEqualTo("POST");
    }

    @Test
    @DisplayName("GET /agent-notes de un hilo inexistente responde 404")
    void agentNotesOfMissingPostIsNotFound() throws Exception {
        mvc.perform(get("/api/community/posts/{postId}/agent-notes", UUID.randomUUID())
                        .with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Editar una respuesta para agregar @agente crea la nota; volver a editarla no crea otra")
    void editAddingMentionCreatesOneNote() throws Exception {
        String body = mvc.perform(post("/api/community/posts/{postId}/answers", postId)
                        .with(IdentityRequests.asUser(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta sin mencion\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID answerId = UUID.fromString(objectMapper.readTree(body).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes", Integer.class)).isZero();

        for (String content : new String[] {"Ahora con @agente", "Ahora con @agente y mas texto"}) {
            mvc.perform(patch("/api/community/answers/{answerId}", answerId)
                            .with(IdentityRequests.asUser(studentId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content_markdown\":\"" + content + "\"}"))
                    .andExpect(status().isOk());
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_agent_notes WHERE trigger_id = ?",
                Integer.class, answerId)).isEqualTo(1);
    }
}
