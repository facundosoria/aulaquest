package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

// No @MockitoBean on purpose: it reuses KafkaMessagingIT's context instead of adding one (issue #41).
class LlmEventsConsumerIT extends AbstractKafkaIntegrationTest {

    private static final String LLM_PRODUCER = "tema-07-llm-service";
    private static final long AWAIT_MS = 15_000L;
    private static final long SETTLE_MS = 1_500L;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    private UUID cohortId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();
        final UUID userId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Llm consumer community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", userId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                + "VALUES (?, ?, ?, ?, ?, ?)", postId, cohortId, forumId, userId, "Records", "@agente ayuda");
    }

    private UUID pendingNote() {
        final UUID noteId = UUID.randomUUID();
        // Each note gets its own trigger: only one PENDING note per mentioning message is allowed.
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id, "
                + "requested_by_user_id, status) VALUES (?, ?, ?, 'POST', ?, ?, 'PENDING')",
                noteId, cohortId, postId, UUID.randomUUID(), UUID.randomUUID());
        return noteId;
    }

    @Test
    @DisplayName("AGENT_MENTION_RESOLVED por llm.events completa la nota una sola vez por event_id")
    void resolvedEventCompletesTheNoteOnce() throws Exception {
        final UUID noteId = pendingNote();
        final String eventId = UUID.randomUUID().toString();

        publish(eventId, resolved(noteId, "COMMUNITY", "ANSWERED"));
        publish(eventId, resolved(noteId, "COMMUNITY", "FAILED"));
        awaitStatus(noteId, "READY");
        Thread.sleep(SETTLE_MS);

        final Map<String, Object> note = jdbc.queryForMap(
                "SELECT status, reply_markdown, citations::text AS citations FROM post_agent_notes WHERE id = ?",
                noteId);
        assertThat(note.get("status")).isEqualTo("READY");
        assertThat(note.get("reply_markdown")).isEqualTo("Un record es inmutable.");
        assertThat(parseJson(String.valueOf(note.get("citations"))).get(0).get("document_name").asText())
                .isEqualTo("Unidad 3.pdf");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, UUID.fromString(eventId))).isEqualTo(1);
    }

    @Test
    @DisplayName("Una respuesta del chat o para una nota ajena se ignora sin romper el consumo")
    void foreignAnswersAreIgnored() throws Exception {
        final UUID noteId = pendingNote();
        final UUID sentinelId = pendingNote();

        publish(UUID.randomUUID().toString(), resolved(noteId, "CHAT", "ANSWERED"));
        publish(UUID.randomUUID().toString(), resolved(UUID.randomUUID(), "COMMUNITY", "ANSWERED"));
        publish(UUID.randomUUID().toString(), resolved(sentinelId, "COMMUNITY", "BLOCKED"));
        awaitStatus(sentinelId, "BLOCKED");

        assertThat(jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?", String.class, noteId))
                .isEqualTo("PENDING");
    }

    @Test
    @DisplayName("Un payload invalido termina en llm.events.DLT y la nota sigue pendiente")
    void invalidPayloadGoesToTheDeadLetterTopic() throws Exception {
        final UUID noteId = pendingNote();
        final Map<String, Object> invalid = resolved(noteId, "COMMUNITY", "SOMETHING_ELSE");
        final String eventId = UUID.randomUUID().toString();

        publish(eventId, invalid);

        final List<String> deadLetters = consumeRaw(TOPIC_LLM_DLT);
        assertThat(deadLetters).anySatisfy(record -> assertThat(record).contains(eventId));
        assertThat(jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?", String.class, noteId))
                .isEqualTo("PENDING");
    }

    private static Map<String, Object> resolved(final UUID noteId, final String source, final String status) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", noteId.toString());
        body.put("source", source);
        body.put("status", status);
        body.put("reply_text", "Un record es inmutable.");
        body.put("citations", List.of(Map.of("document_name", "Unidad 3.pdf", "chunk_index", 1)));
        body.put("resolved_at", "2026-10-22T18:00:05Z");
        return body;
    }

    private void publish(final String eventId, final Map<String, Object> body) throws Exception {
        final Map<String, Object> payload = new LinkedHashMap<>(body);
        payload.put("course_cohort_id", cohortId.toString());
        final Envelope envelope = new Envelope(eventId, "AGENT_MENTION_RESOLVED", 1, "2026-10-22T18:00:05Z",
                LLM_PRODUCER, objectMapper.valueToTree(payload), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_LLM, String.valueOf(body.get("request_id")),
                objectMapper.writeValueAsString(envelope)).get();
    }

    private void awaitStatus(final UUID noteId, final String status) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline && !status.equals(jdbc.queryForObject(
                "SELECT status FROM post_agent_notes WHERE id = ?", String.class, noteId))) {
            Thread.sleep(200);
        }
    }
}
