package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.reset;

/** Actual transactions prove recovery, rollback isolation and concurrent identity. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:tutor-outbox-recovery;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true", "eureka.client.enabled=false",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.outbox-recovery.enabled=false",
        "app.llm.evaluation-snapshot.enabled=true"})
class AttemptClosedRecoveryIntegrationTest {
    @Autowired protected ApplicationContext context;
    @Autowired protected AttemptJpaRepository attempts;
    @MockitoSpyBean protected LlmOutboxRepository outbox;
    @Autowired protected MissingAttemptClosedRepository missing;
    @Autowired protected AttemptClosedRecoveryService recovery;
    @Autowired protected AttemptFreezeService freeze;
    @Autowired protected TutorInteractionRepository interactions;
    @Autowired protected TutorTranscriptRepository transcripts;
    @Autowired protected PlatformTransactionManager transactions;
    @Autowired protected ObjectMapper mapper;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected TutorEvaluationDeliveryService delivery;
    @MockitoBean protected EventPublisher publisher;
    @MockitoSpyBean protected TutorEvaluationSnapshotBuilder snapshots;

    @BeforeEach
    void clearsOwnedRows() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            outbox.deleteAll();
            transcripts.deleteAll();
            interactions.deleteAll();
        });
    }

    @Test
    void recoversAFailedCloseWithOriginalTimestampAndNoSecondFinalization() throws Exception {
        String id = createAttempt();
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> reserve(attempts.findById(id).orElseThrow(), "Original question", Instant.EPOCH));
        doThrow(new IllegalStateException("Transient preparation failure")).doCallRealMethod().when(snapshots).build(any());
        freeze.freeze(id, "a".repeat(40));
        Instant closedAt = attempts.findById(id).orElseThrow().getSubmissionDatetime();
        assertThat(events(id)).isEmpty();
        assertThat(missing.findMissing("", PageRequest.of(0, 100))).contains(id);
        tx.executeWithoutResult(status -> reserve(attempts.findById(id).orElseThrow(), "Late question", closedAt.plusSeconds(1)));

        recovery.recover(id);

        var event = events(id).getFirst();
        var body = mapper.readTree(event.getEventBody());
        assertThat(Instant.parse(body.path("timestamp").asText())).isEqualTo(closedAt);
        assertThat(body.path("payload").path("transcript").size()).isEqualTo(1);
        assertThat(body.path("payload").path("transcript").get(0).path("content").asText()).isEqualTo("Original question");
        assertThat(event.getTraceparent()).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
        assertThat(event.getRequestId()).isNotBlank();
        assertThat(attempts.findById(id).orElseThrow().getSubmittedSha()).isEqualTo("a".repeat(40));
        assertThat(attempts.findById(id).orElseThrow().getSubmissionDatetime()).isEqualTo(closedAt);
        recovery.recover(id);
        assertThat(events(id)).hasSize(1);
        assertThat(events(id).getFirst().getEventBody()).isEqualTo(event.getEventBody());
        verify(publisher, times(1)).publishAttemptFinalized(any());
    }

    @ParameterizedTest
    @EnumSource(LlmOutboxStatus.class)
    void neverReplacesAnExistingEventRegardlessOfDeliveryState(LlmOutboxStatus state) {
        String id = createAttempt();
        freeze.freeze(id, "a".repeat(40));
        Instant closedAt = attempts.findById(id).orElseThrow().getSubmissionDatetime();
        var original = events(id).getFirst();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var stored = outbox.findById(original.getId()).orElseThrow();
            ReflectionTestUtils.setField(stored, "status", state);
            outbox.saveAndFlush(stored);
        });
        recovery.recover(id);
        assertThat(events(id)).singleElement().satisfies(event -> {
            assertThat(event.getId()).isEqualTo(original.getId());
            assertThat(event.getEventBody()).isEqualTo(original.getEventBody());
            assertThat(event.getStatus()).isEqualTo(state);
        });
        assertThat(missing.findMissing("", PageRequest.of(0, 100))).doesNotContain(id);
        assertThat(attempts.findById(id).orElseThrow().getSubmissionDatetime()).isEqualTo(closedAt);
    }

    @Test
    void deliveryPreparationIgnoresAnEventWithAStaleOrganization() {
        String id = createAttempt();
        freeze.freeze(id, "a".repeat(40));
        var event = events(id).getFirst();
        LlmOutboxStatus originalStatus = event.getStatus();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            ReflectionTestUtils.setField(event, "organizationId", UUID.randomUUID());
            outbox.saveAndFlush(event);
        });

        assertThat(delivery.prepare(event.getId())).isEmpty();
        assertThat(outbox.findById(event.getId()).orElseThrow().getStatus()).isEqualTo(originalStatus);
    }

    @Test
    void twoIndependentRecoveryTransactionsCreateExactlyOneEvent() throws Exception {
        String id = createAttempt();
        closeWithoutOutbox(id);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(); recovery.recover(id); return true; });
            var second = pool.submit(() -> { start.await(); recovery.recover(id); return true; });
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(events(id)).hasSize(1);
    }

    @Test
    void permanentlyBadProjectionDoesNotRollBackAnotherRecoveryAndRemainsRetryable() {
        String bad = createAttempt();
        String good = createAttempt();
        closeWithoutOutbox(bad);
        closeWithoutOutbox(good);
        new TransactionTemplate(transactions).executeWithoutResult(status -> transcripts.saveAndFlush(
                TutorTranscriptMessageEntity.builder().attempt(attempts.findById(bad).orElseThrow())
                        .position(0).role(TutorTranscriptRole.STUDENT).content("Legacy question")
                        .createdAt(Instant.EPOCH).build()));
        var job = new AttemptClosedRecoveryJob(missing, recovery,
                new AttemptClosedRecoveryProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 100, 1));
        job.recoverMissing();
        assertThat(events(bad)).isEmpty();
        assertThat(events(good)).hasSize(1);
        assertThat(missing.findMissing("", PageRequest.of(0, 100))).contains(bad).doesNotContain(good);
    }

    @Test
    void aDisabledAttemptIsNeitherStartedNorRecovered() {
        String id = createAttempt();
        jdbc.update("UPDATE attempts SET llm_allowed = false WHERE attempt_id = ?", id);

        freeze.freeze(id, "a".repeat(40));

        assertThat(events(id)).isEmpty();
        assertThat(missing.findMissing("", PageRequest.of(0, 100))).doesNotContain(id);
        recovery.recover(id);
        assertThat(events(id)).isEmpty();
    }

    @Test
    void aJpaUpdateCannotChangeTheStoredSnapshot() {
        String id = createAttempt();
        AttemptEntity managed = attempts.findById(id).orElseThrow();
        assertThat(managed.isLlmAllowed()).isTrue();

        ReflectionTestUtils.setField(managed, "llmAllowed", false);
        attempts.saveAndFlush(managed);

        assertThat(jdbc.queryForObject("SELECT llm_allowed FROM attempts WHERE attempt_id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    void activeAttemptsAreNeverRecovered() {
        String id = createAttempt();
        recovery.recover(id);
        assertThat(events(id)).isEmpty();
        assertThat(missing.findMissing("", PageRequest.of(0, 100))).doesNotContain(id);
    }

    @Test
    void emptyChatDoesNotBlockSubmissionAndItsHeldIdentitySurvivesRecovery() {
        String id = createAttempt();
        freeze.freeze(id, "a".repeat(40));
        var event = events(id).getFirst();
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(event.getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(event.getAttempts()).isZero();
        assertThat(attempts.findById(id).orElseThrow().getSubmittedSha()).isEqualTo("a".repeat(40));
        String body = event.getEventBody();
        recovery.recover(id);
        assertThat(delivery.prepare(event.getId())).isEmpty();
        assertThat(events(id)).singleElement().satisfies(stored -> {
            assertThat(stored.getId()).isEqualTo(event.getId());
            assertThat(stored.getEventBody()).isEqualTo(body);
            assertThat(stored.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
            assertThat(stored.getAttempts()).isZero();
        });
        verify(publisher, times(1)).publishAttemptFinalized(any());
    }

    @Test
    void databaseWriteFailureRollsBackItsRecoveryAndCanBeRetried() {
        String id = createAttempt();
        closeWithoutOutbox(id);
        doThrow(new DataIntegrityViolationException("transient write failure"))
                .when(outbox).save(any(LlmOutboxEventEntity.class));
        assertThatThrownBy(() -> recovery.recover(id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(events(id)).isEmpty();
        reset(outbox);
        recovery.recover(id);
        assertThat(events(id)).hasSize(1);
    }

    protected String createAttempt() {
        return new TransactionTemplate(transactions).execute(status ->
                new AttemptFixture(context).createAttempt(UUID.randomUUID().toString()).getId());
    }

    protected void closeWithoutOutbox(String id) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var attempt = attempts.findByIdForUpdate(id).orElseThrow();
            attempt.recordSubmission("a".repeat(40));
            attempts.saveAndFlush(attempt);
        });
    }

    protected List<LlmOutboxEventEntity> events(String id) {
        return outbox.findAll().stream().filter(event -> event.getAggregateId().equals(id)).toList();
    }

    private void reserve(AttemptEntity attempt, String content, Instant createdAt) {
        var request = new TutorInteractionRequest(attempt.getId(), attempt.getStudentId(), content,
                UUID.randomUUID(), null, null);
        var command = new TutorMessageCommand(attempt.getId(), attempt.getPracticalChallenge().getId(),
                attempt.getCourseCohortId(), attempt.getStudentId(), ChallengeType.CODE_COMPLETION,
                TutorRiskLevel.HIGH, content, null, null);
        var interaction = new TutorInteractionEntity(request, command);
        ReflectionTestUtils.setField(interaction, "createdAt", createdAt);
        interactions.saveAndFlush(interaction);
    }
}
