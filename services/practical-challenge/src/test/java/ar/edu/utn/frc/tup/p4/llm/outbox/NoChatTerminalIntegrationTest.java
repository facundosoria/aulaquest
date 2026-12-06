package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.LlmResultDisposition;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryEntity;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Closing an attempt whose student never opened the tutor, against a real persistence layer. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:no-chat-terminal;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "eureka.client.enabled=false", "app.assessment.deadline-freeze.enabled=false"})
class NoChatTerminalIntegrationTest {

    @Autowired private AttemptClosedOutboxService outbox;
    @Autowired private NoChatRecoveryService recovery;
    @Autowired private LlmOutboxRepository outboxEvents;
    @Autowired private MotorDeliveryRepository motorDeliveries;
    @Autowired private LlmCorrectionJpaRepository corrections;
    @Autowired private TutorTranscriptRepository transcripts;
    @Autowired private MotorAiProperties properties;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private ApplicationContext context;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private ObjectMapper mapper;

    @BeforeEach
    void setup() {
        motorDeliveries.deleteAll();
        corrections.deleteAll();
        outboxEvents.deleteAll();
        properties.setEnabled(true);
        properties.setNoChatTerminalEnabled(true);
    }

    @Test
    void closingWithoutChatStoresTheTerminalResultAndQueuesItBehindTheAnnouncement() throws Exception {
        AttemptEntity attempt = closedAttempt();

        enqueue(attempt);

        var stored = corrections.findAll().stream()
                .filter(correction -> correction.getAttempt().getId().equals(attempt.getId())).toList();
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getStatus()).isEqualTo(LlmCorrectionStatus.NOT_EVALUATED);
        assertThat(stored.get(0).getDisposition()).isEqualTo(LlmResultDisposition.APPLIED);
        assertThat(stored.get(0).getScore()).isNull();
        assertThat(motorDeliveries.findByAttemptIdAndIdentityKey(attempt.getId(), "ANNOUNCEMENT")).isPresent();
        MotorDeliveryEntity result = motorDeliveries.findByAttemptIdAndIdentityKey(
                attempt.getId(), stored.get(0).getLlmCallId()).orElseThrow();
        assertThat(result.getKind()).isEqualTo("RESULT");
        JsonNode body = mapper.readTree(result.getBody());
        assertThat(body.path("source_event_type").asText()).isEqualTo("SCORE_NOT_EVALUATED");
        assertThat(body.path("source_event_id").asText()).isEqualTo(stored.get(0).getLlmCallId());
        assertThat(body.path("reason").asText()).isEqualTo("NO_CHAT");
        assertThat(body.path("course_cohort_id").asText()).isEqualTo(attempt.getCourseCohortId());
        assertThat(body.path("learner_id").asText()).isEqualTo(attempt.getStudentId());
        assertThat(body.has("score_uso_ia")).isFalse();
        var event = outboxEvents.findByAggregateIdAndEventType(attempt.getId(), "ATTEMPT_CLOSED").orElseThrow();
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(event.getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
    }

    @Test
    void repeatingTheClosureStoresTheTerminalResultOnlyOnce() {
        AttemptEntity attempt = closedAttempt();

        enqueue(attempt);
        enqueue(attempt);

        assertThat(corrections.findAll().stream()
                .filter(correction -> correction.getAttempt().getId().equals(attempt.getId())).count()).isEqualTo(1);
        assertThat(motorDeliveries.findAll().stream()
                .filter(row -> row.getAttemptId().equals(attempt.getId())).count()).isEqualTo(2);
    }

    @Test
    void theGateKeepsTheBehaviorUnchangedWhileItIsClosed() {
        properties.setNoChatTerminalEnabled(false);
        AttemptEntity attempt = closedAttempt();

        enqueue(attempt);

        assertThat(corrections.findAll().stream()
                .filter(correction -> correction.getAttempt().getId().equals(attempt.getId())).count()).isZero();
        assertThat(motorDeliveries.findAll().stream()
                .filter(row -> row.getAttemptId().equals(attempt.getId())).map(MotorDeliveryEntity::getKind))
                .containsExactly("ANNOUNCEMENT");
    }

    @Test
    void aStudentWhoUsedTheTutorBeforeTheCloseIsNeverReportedAsNoChat() {
        AttemptEntity attempt = closedAttempt();
        Instant before = attempt.getSubmissionDatetime().minusSeconds(30);
        transcripts.saveAll(List.of(
                TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.STUDENT)
                        .content("How do I start?").position(0).createdAt(before).build(),
                TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.TUTOR)
                        .content("Identify the inputs first.").position(1).createdAt(before.plusSeconds(1)).build()));

        enqueue(attempt);

        assertThat(corrections.findAll().stream()
                .filter(correction -> correction.getAttempt().getId().equals(attempt.getId())).count()).isZero();
        // Real usage is evidence for T07: the event is deliverable, not retained.
        assertThat(outboxEvents.findByAggregateIdAndEventType(attempt.getId(), "ATTEMPT_CLOSED").orElseThrow()
                .getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
    }

    @Test
    void aQuestionBeforeCloseWithOnlyALateAnswerIsNotNoChat() {
        AttemptEntity attempt = closedAttempt();
        Instant closed = attempt.getSubmissionDatetime();
        transcripts.saveAll(List.of(
                TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.STUDENT)
                        .content("Question").position(0).createdAt(closed).build(),
                TutorTranscriptMessageEntity.builder().attempt(attempt).role(TutorTranscriptRole.TUTOR)
                        .content("Late answer").position(1).createdAt(closed.plusSeconds(1)).build()));

        enqueue(attempt);

        assertThat(corrections.findAll()).isEmpty();
        assertThat(outboxEvents.findByAggregateIdAndEventType(attempt.getId(), "ATTEMPT_CLOSED").orElseThrow()
                .getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
    }

    @Test
    void failureAfterClosureCommitDoesNotRollBackClosureAndCanBeRetried() {
        AttemptEntity attempt = closedAttempt();
        String cohort = attempt.getCourseCohortId();
        new TransactionTemplate(transactions).executeWithoutResult(status -> outbox.enqueue(attempt));
        var event = outboxEvents.findByAggregateIdAndEventType(attempt.getId(), "ATTEMPT_CLOSED").orElseThrow();
        ReflectionTestUtils.setField(attempt, "courseCohortId", "not-a-uuid");
        attempts.saveAndFlush(attempt);

        assertThatThrownBy(() -> recovery.recover(event.getId())).isInstanceOf(IllegalArgumentException.class);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getSubmissionDatetime()).isNotNull();
        assertThat(outboxEvents.findById(event.getId())).isPresent();
        assertThat(motorDeliveries.findByAttemptIdAndIdentityKey(attempt.getId(), "ANNOUNCEMENT")).isPresent();
        assertThat(corrections.findAll()).isEmpty();

        ReflectionTestUtils.setField(attempt, "courseCohortId", cohort);
        attempts.saveAndFlush(attempt);
        recovery.recover(event.getId());
        assertThat(corrections.findAll()).hasSize(1);
    }

    private void enqueue(AttemptEntity attempt) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> outbox.enqueue(attempt));
        var event = outboxEvents.findByAggregateIdAndEventType(attempt.getId(), "ATTEMPT_CLOSED").orElseThrow();
        recovery.recover(event.getId());
    }

    private AttemptEntity closedAttempt() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt(UUID.randomUUID().toString());
        ReflectionTestUtils.setField(attempt, "courseCohortId", UUID.randomUUID().toString());
        ReflectionTestUtils.setField(attempt, "submissionDatetime", Instant.now());
        return attempts.saveAndFlush(attempt);
    }
}
