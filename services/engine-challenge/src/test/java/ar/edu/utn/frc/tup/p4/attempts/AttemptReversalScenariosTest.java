package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingLifeLedgerHandler;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReversal;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyReversedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotSettledException;
import ar.edu.utn.frc.tup.p4.shared.error.ReversalNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * PostgreSQL scenarios for reversing an already settled attempt (issue #303).
 *
 * <p>A staff reversal repeats the original CHALLENGE_COMPLETED payload as a
 * CHALLENGE_REVERSED outbox event, records one pending attempt_reversal row,
 * leaves the academic state untouched, refuses a second open request for the
 * same attempt, and records the APPLIED or REJECTED Accounting outcome.
 */
@SpringBootTest(classes = {AttemptReversalScenariosTest.Persistence.class,
        AttemptReversalScenariosTest.Services.class},
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptReversalScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final UUID PROFESSOR_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    static final String REASON = "Duplicated evaluation after a regrade";
    static final String HOLD_REJECTION = "REVERSAL_BLOCKED_BY_PENDING_HOLDS";
    static final String TECHNICAL_FAILURE = "TECHNICAL_FAILURE";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptReversalScenariosTest.class);

    @Autowired AttemptReversal reversal;
    @Autowired AccountingReversalRecorder recorder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired ChallengeProgressRepository projections;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptReversalRepository reversalRequests;
    @Autowired AttemptLiquidationConfirmationRepository liquidations;
    @Autowired ObjectMapper mapper;
    @MockitoBean CourseAccessClient courseAccessClient;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        when(courseAccessClient.isEditorOf(any(), any(), any())).thenReturn(true);
        when(courseAccessClient.belongsToProfessor(any(), any(), any())).thenReturn(true);
        jdbc.execute("TRUNCATE attempt_liquidation_confirmation, attempt_reversal, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    @DisplayName("Reversing a settled attempt stores a pending request and the repeated payload")
    void reversingSettledAttemptStoresPendingRequestAndReversedEvent() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(challengeId, attemptId);
        String originalBytes = outbox.findById(closureId).orElseThrow().getPayload();
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);

        AttemptReversalEntity recorded =
                reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);

        assertThat(reversalRequests.findAll()).hasSize(1);
        assertThat(reversalRequests.findById(recorded.getEventId())).hasValueSatisfying(row -> {
            assertThat(row.getClosureEventId()).isEqualTo(closureId);
            assertThat(row.getAttemptId()).isEqualTo(attemptId);
            assertThat(row.getReason()).isEqualTo(REASON);
            assertThat(row.getRequestedBy()).isEqualTo(PROFESSOR_ID);
            assertThat(row.getRequestedByRole()).isEqualTo(ClosurePerformer.ROLE_PROFESSOR);
            assertThat(row.getRequestedAt()).isNotNull();
            assertThat(row.getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
            assertThat(row.getRejectionReason()).isNull();
            assertThat(row.getResponseEventId()).isNull();
            assertThat(row.getResolvedAt()).isNull();
        });

        List<OutboxEventEntity> attemptEvents = outbox.findByAggregateId(attemptId);
        assertThat(attemptEvents).hasSize(2);
        OutboxEventEntity reversed = attemptEvents.stream()
                .filter(event -> "CHALLENGE_REVERSED".equals(event.getEventType()))
                .findFirst()
                .orElseThrow();
        assertThat(reversed.getId()).isEqualTo(recorded.getEventId());
        assertThat(reversed.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(reversed.getAggregateType())
                .isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_REVERSAL);
        assertThat(reversed.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(reversed.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(outbox.findById(closureId)).hasValueSatisfying(closure ->
                assertThat(closure.getPayload()).isEqualTo(originalBytes));

        JsonNode originalEnvelope = mapper.readTree(originalBytes);
        JsonNode reversedEnvelope = mapper.readTree(reversed.getPayload());
        assertThat(originalEnvelope.path("event_type").asText())
                .isEqualTo("CHALLENGE_COMPLETED");
        assertThat(reversedEnvelope.path("event_type").asText())
                .isEqualTo("CHALLENGE_REVERSED");
        assertThat(reversedEnvelope.path("event_id").asText())
                .isEqualTo(reversed.getId().toString());
        JsonNode originalPayload = originalEnvelope.path("payload");
        JsonNode reversedPayload = reversedEnvelope.path("payload");
        assertThat(reversedPayload.path("resources"))
                .isEqualTo(originalPayload.path("resources"));
        assertThat(reversedPayload.path("id_user"))
                .isEqualTo(originalPayload.path("id_user"));
        assertThat(reversedPayload.path("result"))
                .isEqualTo(originalPayload.path("result"));
        ObjectNode expectedPayload = (ObjectNode) originalPayload.deepCopy();
        expectedPayload.put("reason", REASON);
        expectedPayload.put("requested_by", PROFESSOR_ID.toString());
        expectedPayload.put("requested_by_role", ClosurePerformer.ROLE_PROFESSOR);
        assertThat(reversedPayload).isEqualTo(expectedPayload);
    }

    @Test
    @DisplayName("A reversal leaves the attempt status, rewards and result unchanged")
    void reversalLeavesAcademicStateUntouched() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);

        reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);

        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("100.00");
        assertThat(attempt.getExperience()).isEqualTo(250);
        AttemptResultEntity result = results.findByAttemptId(attemptId).orElseThrow();
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(result.getScore()).isEqualByComparingTo("86");
        assertThat(outbox.findById(closureId)).hasValueSatisfying(closure ->
                assertThat(closure.getStatus()).isEqualTo(OutboxEventStatus.PENDING));
        assertThat(projections.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT_ID, attempt.getChallengeId(), COURSE_ID)).isEmpty();
    }

    @Test
    @DisplayName("A second reversal request while one is pending answers attempt-already-reversed")
    void secondReversalWhilePendingAnswersAlreadyReversed() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);
        reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);

        assertThatThrownBy(() -> reversal.reverse(
                challengeId, attemptId, "Second request reason", professor, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptAlreadyReversedException.class);

        assertThat(reversalRequests.findAll()).hasSize(1);
        assertThat(outbox.findByAggregateId(attemptId)).hasSize(2);
    }

    @Test
    @DisplayName("The open reversal index blocks a second row but allows a rejected one")
    void openReversalIndexBlocksSecondRowButAllowsRejectedOne() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(challengeId, attemptId);
        insertReversalRow(closureId, attemptId, "PENDING");

        assertThatThrownBy(() -> insertReversalRow(closureId, attemptId, "PENDING"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_attempt_reversal_open");

        jdbc.execute("UPDATE attempt_reversal SET status = 'REJECTED' WHERE attempt_id = '"
                + attemptId + "'");
        insertReversalRow(closureId, attemptId, "PENDING");

        assertThat(reversalRequests.findAll()).hasSize(2);
    }

    @Test
    @DisplayName("An applied outcome resolves the request and later outcomes are ignored")
    void appliedOutcomeResolvesRequestAndLaterOutcomesAreIgnored() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);
        AttemptReversalEntity recorded =
                reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);
        UUID appliedEventId = UUID.randomUUID();

        recorder.recordApplied(appliedEventId, recorded.getEventId(),
                attemptId, STUDENT_ID, COURSE_ID);

        AttemptReversalEntity applied =
                reversalRequests.findById(recorded.getEventId()).orElseThrow();
        assertThat(applied.getStatus()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(applied.getResponseEventId()).isEqualTo(appliedEventId);
        assertThat(applied.getResolvedAt()).isNotNull();
        assertThat(applied.getRejectionReason()).isNull();

        recorder.recordRejected(UUID.randomUUID(), recorded.getEventId(),
                attemptId, STUDENT_ID, COURSE_ID, "REVERSAL_DATA_MISMATCH");

        AttemptReversalEntity afterIgnored =
                reversalRequests.findById(recorded.getEventId()).orElseThrow();
        assertThat(afterIgnored.getStatus()).isEqualTo(AttemptReversalStatus.APPLIED);
        assertThat(afterIgnored.getResponseEventId()).isEqualTo(appliedEventId);
        assertThat(afterIgnored.getRejectionReason()).isNull();
        assertThat(afterIgnored.getResolvedAt()).isEqualTo(applied.getResolvedAt());
    }

    @Test
    @DisplayName("A rejected outcome lets the same attempt request a new reversal")
    void rejectedOutcomeAllowsANewReversalRequest() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);
        AttemptReversalEntity first =
                reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);

        recorder.recordRejected(UUID.randomUUID(), first.getEventId(),
                attemptId, STUDENT_ID, COURSE_ID, HOLD_REJECTION);

        assertThat(reversalRequests.findById(first.getEventId())).hasValueSatisfying(rejected -> {
            assertThat(rejected.getStatus()).isEqualTo(AttemptReversalStatus.REJECTED);
            assertThat(rejected.getRejectionReason()).isEqualTo(HOLD_REJECTION);
            assertThat(rejected.getResponseEventId()).isNotNull();
            assertThat(rejected.getResolvedAt()).isNotNull();
        });

        AttemptReversalEntity second = reversal.reverse(
                challengeId, attemptId, "Second request after the holds cleared", professor, TestOrganizations.TEST_ORGANIZATION);

        assertThat(second.getEventId()).isNotEqualTo(first.getEventId());
        assertThat(reversalRequests.findAll()).hasSize(2);
        assertThat(reversalRequests.findById(second.getEventId())).hasValueSatisfying(row -> {
            assertThat(row.getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
            assertThat(row.getClosureEventId()).isEqualTo(first.getClosureEventId());
            assertThat(row.getAttemptId()).isEqualTo(attemptId);
        });
        assertThat(reversalRequests.findById(first.getEventId())).hasValueSatisfying(rejected ->
                assertThat(rejected.getStatus()).isEqualTo(AttemptReversalStatus.REJECTED));
    }

    @Test
    @DisplayName("Accounting's TECHNICAL_FAILURE rejection, as it is published, frees the attempt for a new "
            + "reversal (#472)")
    void technicalFailureRejectionFromAccountingAllowsANewReversal() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);
        AttemptReversalEntity first =
                reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);
        UUID responseId = UUID.randomUUID();

        accountingListener().onMessage(reversalRejection(responseId, first.getEventId(), attemptId,
                TECHNICAL_FAILURE));

        assertThat(reversalRequests.findById(first.getEventId())).hasValueSatisfying(rejected -> {
            assertThat(rejected.getStatus()).isEqualTo(AttemptReversalStatus.REJECTED);
            assertThat(rejected.getRejectionReason()).isEqualTo(TECHNICAL_FAILURE);
            assertThat(rejected.getResponseEventId()).isEqualTo(responseId);
        });
        AttemptReversalEntity second = reversal.reverse(challengeId, attemptId,
                "Second request after Accounting recovered", professor, TestOrganizations.TEST_ORGANIZATION);
        assertThat(second.getEventId()).isNotEqualTo(first.getEventId());
        assertThat(reversalRequests.findById(second.getEventId())).hasValueSatisfying(row ->
                assertThat(row.getStatus()).isEqualTo(AttemptReversalStatus.PENDING));
    }

    // Only the reversal outcome and the organization check are real: nothing else is dispatched here.
    private AccountingRejectionListener accountingListener() {
        return new AccountingRejectionListener(mapper, mock(AccountingRejectionRecorder.class),
                mock(AccountingSettlementRecorder.class), recorder, mock(RectificationPublication.class),
                new EventOrganizationGuard(challenges, attempts), mock(AccountingLifeLedgerHandler.class));
    }

    // The envelope Accounting publishes on accounting.events for a declined reversal.
    private static String reversalRejection(UUID eventId, UUID correlationId, UUID attemptId, String reason) {
        return "{\"event_id\":\"" + eventId + "\",\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID
                + "\",\"producer\":\"" + AccountingRejectionListener.ACCOUNTING_PRODUCER + "\","
                + "\"event_type\":\"" + AccountingRejectionListener.LIQUIDATION_REVERSAL_REJECTED + "\","
                + "\"event_version\":1,\"timestamp\":\"2026-11-02T15:20:03Z\",\"payload\":{"
                + "\"correlation_id\":\"" + correlationId + "\",\"attempt_id\":\"" + attemptId
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"reason\":\"" + reason + "\"}}";
    }

    @Test
    @DisplayName("A closure Accounting never applied cannot be reversed")
    void closureWithoutLiquidationConfirmationIsNotReversible() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID closureId = closedAttempt(challengeId, attemptId, false);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);

        assertThatThrownBy(() -> reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotSettledException.class)
                .hasMessageContaining("Accounting has not applied its closure yet");

        assertThat(reversalRequests.findAll()).isEmpty();
        assertThat(outbox.findById(closureId)).isPresent();
        assertThat(outbox.findByAggregateId(attemptId)).hasSize(1);
        assertThat(attempts.findById(attemptId)).isPresent();
    }

    @Test
    @DisplayName("Queries latest reversal returning the recorded pending entity")
    void queriesLatestReversalReturningRecordedPendingEntity() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);

        AttemptReversalEntity recorded = reversal.reverse(challengeId, attemptId, REASON, professor, TestOrganizations.TEST_ORGANIZATION);

        AttemptReversalEntity fetched = reversal.getLatestReversal(challengeId, attemptId, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
        assertThat(fetched).isNotNull();
        assertThat(fetched.getEventId()).isEqualTo(recorded.getEventId());
        assertThat(fetched.getAttemptId()).isEqualTo(attemptId);
        assertThat(fetched.getReason()).isEqualTo(REASON);
        assertThat(fetched.getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
    }

    @Test
    @DisplayName("Queries latest reversal throwing ReversalNotFoundException when never reversed")
    void queriesLatestReversalThrowingWhenNeverReversed() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);

        assertThatThrownBy(() -> reversal.getLatestReversal(challengeId, attemptId, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ReversalNotFoundException.class)
                .hasMessageContaining("No reversal found for attempt " + attemptId);
    }

    @Test
    @DisplayName("Queries latest reversal throwing AttemptNotFoundException when challenge does not match")
    void queriesLatestReversalThrowingWhenChallengeMismatches() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        UUID differentChallengeId = UUID.randomUUID();

        assertThatThrownBy(() -> reversal.getLatestReversal(differentChallengeId, attemptId, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Queries latest reversal returning the newest record after a previous rejection")
    void queriesLatestReversalReturningNewestAfterPreviousRejection() {
        UUID challengeId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        closedAttempt(challengeId, attemptId);
        ClosurePerformer professor = ClosurePerformer.staff(PROFESSOR_ID, false);

        AttemptReversalEntity first = reversal.reverse(challengeId, attemptId, "First attempt", professor, TestOrganizations.TEST_ORGANIZATION);
        recorder.recordRejected(UUID.randomUUID(), first.getEventId(),
                attemptId, STUDENT_ID, COURSE_ID, HOLD_REJECTION);

        AttemptReversalEntity second = reversal.reverse(challengeId, attemptId, "Second attempt", professor, TestOrganizations.TEST_ORGANIZATION);

        AttemptReversalEntity latest = reversal.getLatestReversal(challengeId, attemptId, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
        assertThat(latest).isNotNull();
        assertThat(latest.getEventId()).isEqualTo(second.getEventId());
        assertThat(latest.getReason()).isEqualTo("Second attempt");
        assertThat(latest.getStatus()).isEqualTo(AttemptReversalStatus.PENDING);
    }

    private void insertReversalRow(UUID closureId, UUID attemptId, String status) {
        jdbc.execute("INSERT INTO attempt_reversal (event_id, closure_event_id, attempt_id, "
                + "reason, requested_by, requested_by_role, requested_at, status) VALUES ('"
                + UUID.randomUUID() + "', '" + closureId + "', '" + attemptId
                + "', 'Fixture reversal row', '" + PROFESSOR_ID + "', 'PROFESSOR', NOW(), '"
                + status + "')");
    }

    private UUID closedAttempt(UUID challengeId, UUID attemptId) {
        return closedAttempt(challengeId, attemptId, true);
    }

    /**
     * Seeds an attempt Motor closed; only a liquidated one carries its confirmation.
     * @param challengeId challenged owning the attempt
     * @param attemptId attempt to seed
     * @param liquidated whether Accounting applied the closure
     * @return the closure event identity
     */
    private UUID closedAttempt(UUID challengeId, UUID attemptId, boolean liquidated) {
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build());
        UUID versionId = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Reversal scenario")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .retries(2)
                .approvalThreshold(60)
                .mandatory(true)
                .createdBy(AUTHOR_ID)
                .createdAt(BASE_TIME.minusDays(1))
                .build()).getId();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(STUDENT_ID)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .effectiveRetries(2)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.COMPLETED)
                .authorizationRef("authorization-" + attemptId)
                .correctionIdempotencyKey(attemptId.toString())
                .coins(new BigDecimal("100.00"))
                .experience(250)
                .startedAt(BASE_TIME.minusHours(2))
                .submittedAt(BASE_TIME.minusHours(1))
                .completedAt(BASE_TIME.minusHours(1))
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(2))
                .build());
        results.saveAndFlush(AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("86"))
                .idempotencyKey(attemptId.toString())
                .createdBy(STUDENT_ID)
                .evaluatedAt(BASE_TIME.minusHours(1))
                .build());
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId)
                .aggregateType("Attempt")
                .aggregateId(attemptId)
                .messageKey(STUDENT_ID.toString())
                .eventType("CHALLENGE_COMPLETED")
                .payload(completedClosurePayload(closureId, attemptId))
                .status(OutboxEventStatus.PENDING)
                .createdBy(STUDENT_ID)
                .createdAt(BASE_TIME.minusHours(1))
                .attemptCount(0)
                .build());
        if (liquidated) {
            liquidations.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                    UUID.randomUUID(), closureId, attemptId, Instant.parse("2026-10-04T11:05:00Z")));
        }
        return closureId;
    }

    // The sibling fixtures store a minimal payload without a payload member,
    // and the reversal assembler refuses an envelope that has no payload
    // object, so this fixture carries the full closure envelope instead.
    private String completedClosurePayload(UUID closureId, UUID attemptId) {
        return "{\"event_id\":\"" + closureId + "\","
                + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-04T11:00:00Z\","
                + "\"producer\":\"tema-03-challenges-service\","
                + "\"payload\":{\"resources\":{\"coins\":100.00,\"xp\":250,"
                + "\"add_live\":false,\"subtract_live\":true,\"active_item\":[]},"
                + "\"id_user\":\"" + STUDENT_ID + "\","
                + "\"id_course\":\"" + COURSE_ID + "\","
                + "\"id_attempt\":\"" + attemptId + "\","
                + "\"challenge_type\":\"PRACTICAL\","
                + "\"performed_by_user_id\":\"" + STUDENT_ID + "\","
                + "\"performed_by_role\":\"STUDENT\","
                + "\"result\":{\"status\":\"APPROVED\",\"score\":86,"
                + "\"closure_reason\":null}}}";
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(AttemptClosureConfiguration.class)
    static class Services {
        @Bean
        Clock reversalClock() {
            return Clock.systemUTC();
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}
