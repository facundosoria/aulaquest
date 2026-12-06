package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentMention;
import ar.edu.utn.frc.tup.p4.community.agentnotes.domain.AgentNoteTrigger;
import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.PendingReportReminder;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.posts.PostTestFactory;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostAnswerJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Serializes each COMMUNITY_* event with the real publisher and outbox writer
 * and compares the resulting envelope against the committed example JSON in
 * {@code src/test/resources/contracts/}: same fields, same order, same types.
 * The fixtures are the versioned contract of {@code docs/KAFKA-EVENT-CONTRACTS.md}.
 */
class CommunityEventContractTest {

    private static final String TOPIC = "community.events";
    private static final String PRODUCER = "tema-14-community-service";
    private static final String POST_TITLE = "NullPointerException al guardar la entidad";
    private static final String REASON = "Contenido ofensivo";

    private static final UUID POST_AUTHOR_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID POST_ID = UUID.fromString("9b1d7c3e-2222-4a8b-8c1d-000000000010");
    private static final UUID ANSWER_ID = UUID.fromString("a3e4f5b6-3333-4d5e-9f6a-000000000020");
    private static final UUID ANSWER_AUTHOR_ID = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final UUID COMMENT_ID = UUID.fromString("d1e2f3a4-5555-4b6c-8d7e-000000000040");
    private static final UUID ORGANIZATION_ID =
            TestOrganizations.ORGANIZATION_ID;
    private static final UUID NOTE_ID = UUID.fromString("e5f6a7b8-6666-4c7d-9e8f-000000000050");
    private static final UUID REPORT_ID = UUID.fromString("f7a8b9c0-7777-4d8e-9f0a-000000000060");

    private JdbcTemplate jdbcTemplate;
    private ObjectMapper objectMapper;
    private CommunityEventPublisher publisher;
    private CommunityActivityPublisher activities;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        objectMapper = new ObjectMapper();
        when(jdbcTemplate.queryForObject(anyString(), eq(UUID.class), eq(COHORT_ID))).thenReturn(ORGANIZATION_ID);
        PostJpaRepository posts = mock(PostJpaRepository.class);
        PostAnswerJpaRepository answers = mock(PostAnswerJpaRepository.class);
        PostEntity contextPost = PostTestFactory.create(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, false);
        contextPost.setTitle(POST_TITLE);
        when(posts.findById(POST_ID)).thenReturn(Optional.of(contextPost));
        when(answers.findById(ANSWER_ID)).thenReturn(Optional.of(answer(ANSWER_AUTHOR_ID)));
        CommunityNotificationContext context = new CommunityNotificationContext(posts, answers,
                mock(PostCommentJpaRepository.class), mock(PostAgentNoteJpaRepository.class));
        OutboxWriter outbox = new OutboxWriter(jdbcTemplate, objectMapper, PRODUCER);
        publisher = new CommunityEventPublisher(outbox, context);
        activities = new CommunityActivityPublisher(outbox, context);
    }

    @Test
    @DisplayName("COMMUNITY_ANSWER_RECEIVED respeta el contrato versionado")
    void answerReceivedMatchesTheVersionedContract() {
        PostEntity post = PostTestFactory.create(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, false);
        post.setTitle(POST_TITLE);

        publisher.answerReceived(post, answer(ANSWER_AUTHOR_ID));

        assertMatchesContract("community_answer_received.json");
    }

    @Test
    @DisplayName("COMMUNITY_COMMENT_RECEIVED respeta el contrato versionado")
    void commentReceivedMatchesTheVersionedContract() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.ANSWER, ANSWER_ID, ANSWER_AUTHOR_ID, POST_TITLE);

        publisher.commentReceived(comment(POST_AUTHOR_ID), target);

        assertMatchesContract("community_comment_received.json");
    }

    @Test
    @DisplayName("COMMUNITY_ANSWER_ACCEPTED respeta el contrato versionado")
    void answerAcceptedMatchesTheVersionedContract() {
        PostEntity post = PostTestFactory.create(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, false);
        post.setTitle(POST_TITLE);

        publisher.answerAccepted(post, answer(ANSWER_AUTHOR_ID), POST_AUTHOR_ID);

        assertMatchesContract("community_answer_accepted.json");
    }

    @Test
    @DisplayName("COMMUNITY_CONTENT_MODERATED respeta el contrato versionado")
    void contentModeratedMatchesTheVersionedContract() {
        CommunityEventTarget target = new CommunityEventTarget(COHORT_ID,
                CommunityEventTargetType.ANSWER, ANSWER_ID, ANSWER_AUTHOR_ID, POST_TITLE);

        publisher.contentModerated(target, "HIDE", REASON);

        assertMatchesContract("community_content_moderated.json");
    }

    @Test
    @DisplayName("COMMUNITY_REPORT_CREATED respeta el contrato versionado")
    void reportCreatedMatchesTheVersionedContract() {
        ContentReportEntity report = new ContentReportEntity();
        report.setId(REPORT_ID);
        report.setCohortId(COHORT_ID);
        report.setTargetType("ANSWER");
        report.setTargetId(ANSWER_ID);
        report.setReporterUserId(POST_AUTHOR_ID);
        report.setReason("OFFENSIVE");

        publisher.reportCreated(report, ANSWER_AUTHOR_ID);

        assertMatchesContract("community_report_created.json");
    }

    @Test
    @DisplayName("COMMUNITY_AGENT_MENTIONED respeta el contrato versionado y va con key request_id")
    void agentMentionedMatchesTheVersionedContract() {
        PostAgentNoteEntity note = note(AgentNoteTrigger.ANSWER, ANSWER_ID, ANSWER_AUTHOR_ID);
        note.setAnswerId(ANSWER_ID);
        AgentMention mention = new AgentMention(COHORT_ID, POST_ID, "QUESTION", "OPEN", POST_TITLE,
                AgentNoteTrigger.ANSWER, ANSWER_ID, ANSWER_ID, null,
                "Probé con Optional y sigue fallando, @agente ¿qué dice el apunte?",
                "Al llamar a save() me tira NullPointerException.");

        publisher.agentMentioned(note, mention, "student");

        assertMatchesContract("community_agent_mentioned.json", "request_id");
        assertThat(capturedEnvelope().get("organization_id").asText()).isEqualTo(ORGANIZATION_ID.toString());
    }

    @Test
    @DisplayName("COMMUNITY_AGENT_MENTIONED recorta el texto a 4000 y el padre a 2000 caracteres")
    void agentMentionedTruncatesLongTexts() {
        AgentMention mention = new AgentMention(COHORT_ID, POST_ID, "QUESTION", null, POST_TITLE,
                AgentNoteTrigger.POST, POST_ID, null, null, "@agente " + "a".repeat(5000), "b".repeat(3000));

        publisher.agentMentioned(note(AgentNoteTrigger.POST, POST_ID, POST_AUTHOR_ID), mention, "teacher");

        JsonNode payload = capturedPayload();
        assertThat(payload.get("text").asText()).hasSize(4000);
        assertThat(payload.get("context").get("parent_text").asText()).hasSize(2000);
        assertThat(payload.get("context_type").asText()).isEqualTo("FORUM_POST");
        assertThat(payload.get("sender_role").asText()).isEqualTo("teacher");
    }

    @Test
    @DisplayName("COMMUNITY_AGENT_MENTIONED de un post no manda parent_text")
    void agentMentionedWithoutParentOmitsParentText() {
        AgentMention mention = new AgentMention(COHORT_ID, POST_ID, "QUESTION", null, POST_TITLE,
                AgentNoteTrigger.POST, POST_ID, null, null, "@agente ayuda", null);

        publisher.agentMentioned(note(AgentNoteTrigger.POST, POST_ID, POST_AUTHOR_ID), mention, "student");

        assertThat(fieldNames(capturedPayload().get("context"))).containsExactly("thread_title");
    }

    @Test
    void challengeResolutionsReleasedMatchesTheVersionedContract() {
        activities.resolutionsReleased(COHORT_ID,
                UUID.fromString("11111111-2222-4333-8444-555555555555"), ANSWER_AUTHOR_ID, POST_ID);
        assertMatchesContract("community_challenge_resolutions_released.json");
    }

    @Test
    void agentReplyReadyMatchesTheVersionedContract() {
        PostEntity post = PostTestFactory.create(POST_ID, COHORT_ID, POST_AUTHOR_ID, "QUESTION", null, false);
        post.setTitle(POST_TITLE);
        publisher.agentReplyReady(note(AgentNoteTrigger.POST, POST_ID, ANSWER_AUTHOR_ID), post);
        assertMatchesContract("community_agent_reply_ready.json");
    }

    @Test
    void pendingReportsMatchesTheVersionedContract() {
        publisher.reportsPending(new PendingReportReminder(COHORT_ID, ANSWER_AUTHOR_ID, 3));
        assertMatchesContract("community_reports_pending_reminder.json");
    }

    @Test
    void validationChangedMatchesTheVersionedContract() {
        activities.validationChanged(new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.ANSWER,
                ANSWER_ID, ANSWER_AUTHOR_ID, null), true, POST_AUTHOR_ID);
        assertMatchesContract("community_teacher_validation_changed.json");
    }

    @Test
    void reportReviewedMatchesTheVersionedContract() {
        var report = new ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity();
        report.setId(NOTE_ID);
        report.setCohortId(COHORT_ID);
        report.setTargetType("POST");
        report.setTargetId(POST_ID);
        report.setReporterUserId(ANSWER_AUTHOR_ID);
        report.setStatus("DISMISSED");
        activities.reportReviewed(report, POST_AUTHOR_ID);
        assertMatchesContract("community_report_reviewed.json");
    }

    @Test
    void moderatorChangedMatchesTheVersionedContract() {
        var assignment = new ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity();
        assignment.setId(NOTE_ID);
        assignment.setCohortId(COHORT_ID);
        assignment.setStudentUserId(ANSWER_AUTHOR_ID);
        activities.moderatorChanged(assignment, "ASSIGNED", null, POST_AUTHOR_ID);
        assertMatchesContract("community_moderator_assignment_changed.json");
    }

    @Test
    void contentEditedMatchesTheVersionedContract() {
        activities.contentEdited(new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.POST,
                POST_ID, ANSWER_AUTHOR_ID, null), List.of("title", "tags"), POST_AUTHOR_ID);
        assertMatchesContract("community_content_edited.json");
    }

    private PostAgentNoteEntity note(final AgentNoteTrigger trigger, final UUID triggerId, final UUID requester) {
        PostAgentNoteEntity note = new PostAgentNoteEntity();
        note.setId(NOTE_ID);
        note.setCohortId(COHORT_ID);
        note.setPostId(POST_ID);
        note.setTriggerType(trigger.name());
        note.setTriggerId(triggerId);
        note.setRequestedByUserId(requester);
        note.setCreatedAt(Instant.parse("2026-10-15T18:10:00Z"));
        return note;
    }

    private JsonNode capturedPayload() {
        ArgumentCaptor<Object> jsonCaptor = ArgumentCaptor.forClass(Object.class);
        verify(jdbcTemplate).update(anyString(), any(), eq(TOPIC), any(), any(), jsonCaptor.capture(), any(),
                eq(ORGANIZATION_ID), isNull(), isNull());
        return parseEnvelope(jsonCaptor.getValue()).get("payload");
    }

    private JsonNode capturedEnvelope() {
        ArgumentCaptor<Object> jsonCaptor = ArgumentCaptor.forClass(Object.class);
        verify(jdbcTemplate).update(anyString(), any(), eq(TOPIC), any(), any(), jsonCaptor.capture(), any(),
                eq(ORGANIZATION_ID), isNull(), isNull());
        return parseEnvelope(jsonCaptor.getValue());
    }

    private PostAnswerEntity answer(final UUID authorUserId) {
        PostAnswerEntity entity = new PostAnswerEntity();
        entity.setId(ANSWER_ID);
        entity.setPostId(POST_ID);
        entity.setAuthorUserId(authorUserId);
        return entity;
    }

    private PostCommentEntity comment(final UUID authorUserId) {
        PostCommentEntity entity = new PostCommentEntity();
        entity.setId(COMMENT_ID);
        entity.setCohortId(COHORT_ID);
        entity.setPostId(POST_ID);
        entity.setAuthorUserId(authorUserId);
        return entity;
    }

    /**
     * Reads the committed example JSON that acts as the contract for one event.
     *
     * @param fixtureName file name under {@code src/test/resources/contracts/}
     * @return fixture content as a tree
     */
    private JsonNode readFixture(final String fixtureName) {
        try (InputStream stream = getClass().getResourceAsStream("/contracts/" + fixtureName)) {
            assertThat(stream).as("contract fixture %s", fixtureName).isNotNull();
            return objectMapper.readTree(stream);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read contract fixture " + fixtureName, e);
        }
    }

    /**
     * Asserts the captured outbox row of a notification event, keyed by its recipient.
     *
     * @param fixtureName fixture file the published envelope must match
     */
    private void assertMatchesContract(final String fixtureName) {
        assertMatchesContract(fixtureName, "recipient_user_id");
    }

    /**
     * Asserts the captured outbox row against the fixture: topic, message key,
     * event type, envelope fields and payload.
     *
     * @param fixtureName fixture file the published envelope must match
     * @param keyField payload field the message key must equal
     */
    private void assertMatchesContract(final String fixtureName, final String keyField) {
        JsonNode expected = readFixture(fixtureName);

        ArgumentCaptor<Object> keyCaptor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> typeCaptor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> jsonCaptor = ArgumentCaptor.forClass(Object.class);

        verify(jdbcTemplate).update(anyString(), any(), eq(TOPIC),
                keyCaptor.capture(), typeCaptor.capture(), jsonCaptor.capture(), any(), eq(ORGANIZATION_ID),
                isNull(), isNull());
        assertThat(keyCaptor.getValue())
                .as("message key is %s", keyField)
                .isEqualTo(expected.get("payload").get(keyField).asText());
        assertThat(typeCaptor.getValue()).isEqualTo(expected.get("event_type").asText());

        JsonNode envelope = parseEnvelope(jsonCaptor.getValue());
        assertThat(fieldNames(envelope)).containsExactly(
                "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");
        assertThat(envelope.get("event_type")).isEqualTo(expected.get("event_type"));
        assertThat(envelope.get("event_version")).isEqualTo(expected.get("event_version"));
        assertThat(envelope.get("producer")).isEqualTo(expected.get("producer"));
        assertThat(envelope.get("organization_id")).isEqualTo(expected.get("organization_id"));
        assertThatCode(() -> UUID.fromString(envelope.get("event_id").asText()))
                .as("event_id is a UUID").doesNotThrowAnyException();
        assertThatCode(() -> Instant.parse(envelope.get("timestamp").asText()))
                .as("timestamp is ISO-8601 UTC").doesNotThrowAnyException();

        JsonNode payload = envelope.get("payload");
        assertThat(fieldNames(payload)).containsExactlyElementsOf(fieldNames(expected.get("payload")));
        assertThat(payload).isEqualTo(expected.get("payload"));
    }

    private JsonNode parseEnvelope(final Object envelopeJson) {
        try {
            return objectMapper.readTree(envelopeJson.toString());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Outbox envelope is not valid JSON", e);
        }
    }

    private static List<String> fieldNames(final JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
