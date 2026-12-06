package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorTranscriptService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real persistence proves freeze-time serialization and unchanged stored retries. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:tutor-snapshot;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.evaluation-snapshot.enabled=true",
        "eureka.client.enabled=false"})
@Transactional
class TutorEvaluationSnapshotIntegrationTest {
    @Autowired private ApplicationContext context;
    @Autowired private TutorInteractionRepository interactions;
    @Autowired private TutorTranscriptService transcripts;
    @Autowired private AttemptFreezeService freeze;
    @Autowired private LlmOutboxRepository outbox;
    @Autowired private ObjectMapper mapper;

    @Test
    void closurePersistsOneEnrichedEventAndLaterEvidenceCannotRewriteItsBody() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt(UUID.randomUUID().toString());
        Instant startedAt = Instant.now().minusSeconds(10);
        var completed = reserve(attempt, "How do I start?", startedAt);
        var response = new TutorMessage("Identify the inputs.", TutorState.COMPLETED, UUID.randomUUID().toString());
        transcripts.appendExchange(attempt.getId(), completed.getContext().getContent(), response);
        completed.complete(response);
        interactions.saveAndFlush(completed);
        var quota = reserve(attempt, "What next?", startedAt.plusSeconds(1));
        quota.fail(TutorInteractionOutcome.QUOTA_REJECTED, "120");
        interactions.saveAndFlush(quota);
        var pending = reserve(attempt, "One more question", startedAt.plusSeconds(2));

        freeze.freeze(attempt.getId(), "a".repeat(40));

        var events = outbox.findAll().stream().filter(row -> row.getAggregateId().equals(attempt.getId())).toList();
        assertThat(events).hasSize(1);
        var event = events.getFirst();
        String storedBody = event.getEventBody();
        var payload = mapper.readTree(storedBody).path("payload");
        assertThat(payload.path("challenge_id").asText()).isEqualTo(attempt.getPracticalChallenge().getId());
        assertThat(payload.path("conversation_id").asText()).isEqualTo(response.conversationId());
        assertThat(payload.path("transcript").size()).isEqualTo(4);
        assertThat(payload.path("transcript").get(2).path("outcome").asText()).isEqualTo("unavailable");
        assertThat(payload.path("transcript").get(3).path("interaction_id").asText()).isEqualTo(pending.getId().toString());
        assertThatThrownBy(() -> freeze.freeze(attempt.getId(), "b".repeat(40)))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        pending.fail(TutorInteractionOutcome.TIMED_OUT, null);
        interactions.saveAndFlush(pending);
        assertThat(outbox.findById(event.getId()).orElseThrow().getEventBody()).isEqualTo(storedBody);
        assertThat(outbox.findAll().stream().filter(row -> row.getAggregateId().equals(attempt.getId()))).hasSize(1);
    }

    private TutorInteractionEntity reserve(AttemptEntity attempt, String content, Instant createdAt) {
        var request = new TutorInteractionRequest(attempt.getId(), attempt.getStudentId(), content,
                UUID.randomUUID(), null, null);
        var command = new TutorMessageCommand(attempt.getId(), attempt.getPracticalChallenge().getId(),
                attempt.getCourseCohortId(), attempt.getStudentId(), ChallengeType.CODE_COMPLETION,
                TutorRiskLevel.HIGH, content, attempt.getLlmConversationId(), null);
        var interaction = new TutorInteractionEntity(request, command);
        ReflectionTestUtils.setField(interaction, "createdAt", createdAt);
        return interactions.saveAndFlush(interaction);
    }

    @Test
    void deadlineFreezeUsesTheSameSnapshotAndKeepsNoChatEmpty() throws Exception {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt(UUID.randomUUID().toString());
        Instant closedAt = Instant.now();
        freeze.freezeAtDeadline(attempt.getId(), null, "NO_DELIVERY", closedAt);
        var event = outbox.findAll().stream().filter(row -> row.getAggregateId().equals(attempt.getId()))
                .findFirst().orElseThrow();
        var payload = mapper.readTree(event.getEventBody()).path("payload");
        assertThat(payload.path("transcript")).isEmpty();
        // Kept as an explicit null (not absent) on purpose: the shape of the event is not changed by the rename.
        assertThat(payload.path("conversation_id").isNull()).isTrue();
        assertThat(event.getCreatedAt()).isEqualTo(closedAt);
    }
}
