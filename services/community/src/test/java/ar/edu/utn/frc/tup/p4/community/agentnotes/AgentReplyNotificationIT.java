package ar.edu.utn.frc.tup.p4.community.agentnotes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteStatus;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentResolution;
import ar.edu.utn.frc.tup.p4.community.agentnotes.services.AgentNoteResolutionService;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class AgentReplyNotificationIT extends AbstractIntegrationTest {

    @Autowired
    private AgentNoteResolutionService resolutions;

    @Autowired
    private TransactionTemplate transactions;

    private final ObjectMapper mapper = new ObjectMapper();
    private UUID cohortId;
    private UUID postId;
    private UUID noteId;
    private UUID requesterId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        noteId = UUID.randomUUID();
        requesterId = UUID.randomUUID();
        UUID forumId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Community", TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumId, cohortId, "General", authorId);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, title, content_markdown) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                postId, cohortId, forumId, authorId, "Records en Java", "Una pregunta");
        jdbc.update("INSERT INTO post_agent_notes (id, cohort_id, post_id, trigger_type, trigger_id, "
                        + "requested_by_user_id, status) VALUES (?, ?, ?, 'POST', ?, ?, 'PENDING')",
                noteId, cohortId, postId, postId, requesterId);
    }

    private AgentResolution ready() {
        return new AgentResolution(noteId, cohortId, AgentNoteStatus.READY, "Texto privado del agente", "[]");
    }

    private int noticeCount() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events "
                + "WHERE event_type = 'COMMUNITY_AGENT_REPLY_READY'", Integer.class);
    }

    @Test
    void readyNotifiesTheRequesterOnceWithThreadAndNoteDestination() throws Exception {
        UUID eventId = UUID.randomUUID();
        assertThat(resolutions.resolve(eventId, "llm.events", TestOrganizations.ORGANIZATION_ID, ready())).isTrue();
        assertThat(resolutions.resolve(eventId, "llm.events", TestOrganizations.ORGANIZATION_ID, ready())).isFalse();
        assertThat(resolutions.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, ready())).isFalse();

        assertThat(noticeCount()).isEqualTo(1);
        String key = jdbc.queryForObject("SELECT message_key FROM outbox_events", String.class);
        JsonNode payload = mapper.readTree(jdbc.queryForObject(
                "SELECT payload::text FROM outbox_events", String.class)).get("payload");
        assertThat(key).isEqualTo(requesterId.toString());
        assertThat(payload.get("recipient_user_id").asText()).isEqualTo(requesterId.toString());
        assertThat(payload.get("cohort_id").asText()).isEqualTo(cohortId.toString());
        assertThat(payload.get("post_id").asText()).isEqualTo(postId.toString());
        assertThat(payload.get("post_title").asText()).isEqualTo("Records en Java");
        assertThat(payload.get("target_type").asText()).isEqualTo("AGENT_NOTE");
        assertThat(payload.get("target_id").asText()).isEqualTo(noteId.toString());
        assertThat(payload.get("link").asText())
                .isEqualTo("/courses/" + cohortId + "/community/posts/" + postId);
        assertThat(payload.toString()).doesNotContain("Texto privado del agente", "reply_markdown", "text");
    }

    @ParameterizedTest
    @EnumSource(value = AgentNoteStatus.class, names = {"BLOCKED", "DISCARDED", "LIMITED", "FAILED"})
    void unavailableReplyDoesNotEmitAReadyNotice(final AgentNoteStatus status) {
        resolutions.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID,
                new AgentResolution(noteId, cohortId, status, null, null));

        assertThat(noticeCount()).isZero();
    }

    @Test
    void rollbackPreservesPendingNoteAndRemovesTheNoticeAndDeduplication() {
        UUID eventId = UUID.randomUUID();
        transactions.executeWithoutResult(tx -> {
            resolutions.resolve(eventId, "llm.events", TestOrganizations.ORGANIZATION_ID, ready());
            assertThat(noticeCount()).isEqualTo(1);
            tx.setRollbackOnly();
        });

        assertThat(noticeCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?",
                String.class, noteId)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, eventId)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"POST,hidden", "POST,deleted", "ANSWER,hidden", "ANSWER,deleted",
            "COMMENT,hidden", "COMMENT,deleted", "NOTE,hidden", "NOTE,deleted"})
    void unavailableContentDoesNotEmitAReadyNotice(final String kind, final String state) {
        String column = "hidden".equals(state) ? "is_hidden" : "is_deleted";
        if ("POST".equals(kind)) {
            if ("hidden".equals(state)) {
                jdbc.update("UPDATE posts SET status = 'HIDDEN' WHERE id = ?", postId);
            } else {
                jdbc.update("UPDATE posts SET is_deleted = true WHERE id = ?", postId);
            }
        } else if ("NOTE".equals(kind)) {
            jdbc.update("UPDATE post_agent_notes SET " + column + " = true WHERE id = ?", noteId);
        } else {
            UUID triggerId = UUID.randomUUID();
            if ("ANSWER".equals(kind)) {
                jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown) "
                        + "VALUES (?, ?, ?, 'Mención')", triggerId, postId, requesterId);
                jdbc.update("UPDATE post_answers SET " + column + " = true WHERE id = ?", triggerId);
                jdbc.update("UPDATE post_agent_notes SET answer_id = ? WHERE id = ?", triggerId, noteId);
            } else {
                jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text) "
                        + "VALUES (?, ?, ?, ?, 'Mención')", triggerId, cohortId, postId, requesterId);
                jdbc.update("UPDATE post_comments SET " + column + " = true WHERE id = ?", triggerId);
                jdbc.update("UPDATE post_agent_notes SET comment_id = ? WHERE id = ?", triggerId, noteId);
            }
            jdbc.update("UPDATE post_agent_notes SET trigger_type = ?, trigger_id = ? WHERE id = ?",
                    kind, triggerId, noteId);
        }
        resolutions.resolve(UUID.randomUUID(), "llm.events", TestOrganizations.ORGANIZATION_ID, ready());
        assertThat(noticeCount()).isZero();
    }

    @Test
    void wrongOrganizationCannotCompleteOrNotifyTheNote() {
        assertThatThrownBy(() -> resolutions.resolve(UUID.randomUUID(), "llm.events",
                TestOrganizations.OTHER_ORGANIZATION_ID, ready())).isInstanceOf(IllegalArgumentException.class);
        assertThat(noticeCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?",
                String.class, noteId)).isEqualTo("PENDING");
    }

    @Test
    void failedOutboxWriteRollsBackCompletionAndAllowsRetry() {
        UUID eventId = UUID.randomUUID();
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_ready_test "
                + "CHECK (event_type <> 'COMMUNITY_AGENT_REPLY_READY')");
        try {
            assertThatThrownBy(() -> resolutions.resolve(eventId, "llm.events",
                    TestOrganizations.ORGANIZATION_ID, ready())).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_ready_test");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM post_agent_notes WHERE id = ?",
                String.class, noteId)).isEqualTo("PENDING");
        assertThat(resolutions.resolve(eventId, "llm.events", TestOrganizations.ORGANIZATION_ID, ready())).isTrue();
        assertThat(noticeCount()).isEqualTo(1);
    }
}
