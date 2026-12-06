package ar.edu.utn.frc.tup.p4.outbox;

import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Verifies transactional closure outbox persistence and contracts. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class AttemptClosureOutboxTest {

    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CHALLENGE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID VERSION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID COURSE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");

    @Mock
    private OutboxEventRepository outboxEvents;
    @Mock
    private ChallengeVersionRepository versions;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private StudentStreakClaimRepository streakClaims;

    private AttemptClosureEventAssembler assembler;
    private ObjectMapper mapper;
    private AttemptClosureOutbox outbox;

    @BeforeEach
    void setUp() {
        // A successful atomic closure insert reports one row; zero means an active closure already exists.
        lenient().when(outboxEvents.insertClosureIfAbsent(any())).thenReturn(1);
        assembler = new AttemptClosureEventAssembler(new AttemptRewardRules(), Clock.systemUTC());
        mapper = new ObjectMapper();
        outbox = new AttemptClosureOutbox(outboxEvents, assembler, mapper, versions, challenges,
                Clock.systemUTC(), new AttemptReversalEventAssembler(mapper, Clock.systemUTC()));
        outbox.setStreakClaims(streakClaims);
    }

    @Test
    void saveCompletedClosureSerializesAndPersistsPendingOutboxEvent() throws Exception {
        AttemptEntity attempt = buildAttempt();
        ChallengeVersionEntity version = buildVersion();
        ChallengeEntity challenge = buildChallenge();
        AttemptResultEntity result = buildResult();

        outbox.saveCompletedClosure(attempt, version, challenge, result);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT);
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_COMPLETED);
        assertThat(entity.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(entity.getAttemptCount()).isZero();
        assertThat(entity.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(entity.getCreatedAt()).isNotNull();

        Event<?> deserialized = mapper.readValue(entity.getPayload(), Event.class);
        assertThat(deserialized.eventId()).isEqualTo(entity.getId());
        assertThat(deserialized.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_COMPLETED);
    }

    @Test
    void completedClosureKeepsTheLifeDebitRequestWithTheAttempt() {
        AttemptEntity failed = buildAttempt();
        failed.setLifeHoldId(ATTEMPT_ID.toString());
        AttemptEntity shielded = buildAttempt();
        shielded.setLifeHoldId(ATTEMPT_ID.toString());
        shielded.setItemEffects("ABSORB_FAILURE");
        AttemptResultEntity failedResult = AttemptResultEntity.builder()
                .status(AcademicResultStatus.FAILED).score(new BigDecimal("20.00")).build();

        outbox.saveCompletedClosure(failed, buildVersion(), buildChallenge(), failedResult);
        outbox.saveCompletedClosure(shielded, buildVersion(), buildChallenge(), failedResult);

        assertThat(failed.getLifeDebitRequested()).isTrue();
        assertThat(shielded.getLifeDebitRequested()).isFalse();
    }

    @Test
    void abortedClosureRecordsThatNoLifeDebitWasRequested() {
        AttemptEntity attempt = buildAttempt();
        attempt.setLifeHoldId(ATTEMPT_ID.toString());

        outbox.saveAbortedClosure(attempt, ClosureReason.ABANDONED.name());

        assertThat(attempt.getLifeDebitRequested()).isFalse();
    }

    @Test
    void saveReversalKeepsItsOwnAggregateTypeSoTheClosureRowStaysLive() {
        AttemptEntity attempt = buildAttempt();
        UUID professorId = UUID.randomUUID();
        OutboxEventEntity originalClosure = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT)
                .aggregateId(ATTEMPT_ID)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .payload(originalCompletedEnvelope())
                .status(OutboxEventStatus.PENDING)
                .build();

        UUID eventId = outbox.saveReversal(
                attempt, originalClosure, "Grade duplicated after a regrade",
                ClosurePerformer.staff(professorId, false));

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getId()).isEqualTo(eventId);
        assertThat(entity.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_REVERSAL);
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_REVERSED);
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(entity.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(entity.getPayload())
                .contains("\"id_user\":\"" + STUDENT_ID + "\"")
                .contains("\"reason\":\"Grade duplicated after a regrade\"")
                .contains("\"requested_by\":\"" + professorId + "\"")
                .contains("\"requested_by_role\":\"PROFESSOR\"");
    }

    @Test
    void saveAbortedClosureWithAbandonedReasonDefaultsToStudentPerformer() {
        AttemptEntity attempt = buildAttempt();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(buildVersion()));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(buildChallenge()));

        outbox.saveAbortedClosure(attempt, ClosureReason.ABANDONED.name());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(entity.getPayload()).contains("\"performed_by_role\":\"STUDENT\"");
        assertThat(entity.getPayload()).contains(STUDENT_ID.toString());
    }

    @Test
    void saveAbortedClosureWithExpiredReasonDefaultsToSystemPerformer() {
        AttemptEntity attempt = buildAttempt();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(buildVersion()));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(buildChallenge()));

        outbox.saveAbortedClosure(attempt, ClosureReason.EXPIRED.name());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(entity.getPayload()).contains("\"performed_by_role\":\"SYSTEM\"");
    }

    @Test
    void saveAbortedClosureWithExplicitPerformerAndDetail() {
        AttemptEntity attempt = buildAttempt();
        UUID professorId = UUID.randomUUID();
        ClosurePerformer performer = ClosurePerformer.staff(professorId, false);
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(buildVersion()));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(buildChallenge()));

        outbox.saveAbortedClosure(attempt, ClosureReason.CANCELLED.name(), performer, "Cancelled by professor");

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getPayload()).contains("\"performed_by_role\":\"PROFESSOR\"");
        assertThat(entity.getPayload()).contains(professorId.toString());
        assertThat(entity.getPayload()).contains("Cancelled by professor");
    }

    @Test
    void saveAbortedClosureWithNullVersionAndChallengeIdsDoesNotQueryRepositories() {
        AttemptEntity attempt = buildAttempt();
        attempt.setChallengeVersionId(null);
        attempt.setChallengeId(null);

        outbox.saveAbortedClosure(attempt, ClosureReason.EXPIRED.name());

        verify(versions, never()).findById(any());
        verify(challenges, never()).findById(any());
        verify(outboxEvents).insertClosureIfAbsent(any(OutboxEventEntity.class));
    }

    @Test
    void saveAbortedClosureHandlesMissingEntitiesInRepositories() {
        AttemptEntity attempt = buildAttempt();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        outbox.saveAbortedClosure(attempt, ClosureReason.EXPIRED.name());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(OutboxEventStatus.PENDING);
    }

    @Test
    void saveClosureWithNullStudentIdFallsBackToSystemUserIdAndNullMessageKey() {
        AttemptEntity attempt = buildAttempt();
        attempt.setStudentId(null);

        outbox.saveCompletedClosure(attempt, buildVersion(), buildChallenge(), buildResult());

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getMessageKey()).isNull();
        assertThat(entity.getCreatedBy()).isEqualTo(AttemptClosureOutbox.SYSTEM_USER_ID);
    }

    @Test
    void saveToOutboxRejectsAnActiveDuplicateClosure() {
        AttemptEntity attempt = buildAttempt();
        when(outboxEvents.insertClosureIfAbsent(any())).thenReturn(0);

        assertThatThrownBy(() -> outbox.saveCompletedClosure(attempt, buildVersion(), buildChallenge(), buildResult()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_outbox_event_attempt_active");

        verify(outboxEvents).insertClosureIfAbsent(any(OutboxEventEntity.class));
    }

    @Test
    void serializeThrowsIllegalStateExceptionWhenMapperFails() throws Exception {
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any()))
                .thenThrow(mock(JacksonException.class));

        AttemptClosureOutbox brokenOutbox = new AttemptClosureOutbox(
                outboxEvents, assembler, failingMapper, versions, challenges, Clock.systemUTC(),
                new AttemptReversalEventAssembler(mapper, Clock.systemUTC()));

        AttemptEntity attempt = buildAttempt();
        assertThatThrownBy(() -> brokenOutbox.saveCompletedClosure(
                attempt, buildVersion(), buildChallenge(), buildResult()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to serialize outbox event to JSON");
    }

    @Test
    void scheduleAttemptExpirationPersistsPendingTimeoutWithStudentIdentity() throws Exception {
        AttemptEntity attempt = buildAttempt();
        attempt.setExpiresAt(LocalDateTime.of(2026, 10, 1, 11, 0));
        LocalDateTime publishAt = LocalDateTime.of(2026, 10, 1, 11, 1);

        outbox.scheduleAttemptExpiration(attempt, ChallengeType.PRACTICAL, publishAt, TimeLimitAction.SUBMIT);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());
        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT);
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_EXPIRED);
        assertThat(entity.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(entity.getPublishAt()).isEqualTo(publishAt);
        assertThat(entity.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(entity.getAttemptCount()).isZero();
        Event<?> event = mapper.readValue(entity.getPayload(), Event.class);
        assertThat(event.eventId()).isEqualTo(entity.getId());
        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_EXPIRED);
        assertThat(entity.getPayload()).contains("\"on_time_limit\":\"SUBMIT\"");
    }

    @Test
    void scheduleAttemptExpirationUsesSystemActorWhenAttemptHasNoStudent() {
        AttemptEntity attempt = buildAttempt();
        attempt.setStudentId(null);
        attempt.setExpiresAt(LocalDateTime.of(2026, 10, 1, 11, 0));

        outbox.scheduleAttemptExpiration(attempt, ChallengeType.THEORETICAL,
                LocalDateTime.of(2026, 10, 1, 11, 1), TimeLimitAction.CLOSE);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());
        assertThat(captor.getValue().getMessageKey()).isNull();
        assertThat(captor.getValue().getCreatedBy()).isEqualTo(AttemptClosureOutbox.SYSTEM_USER_ID);
    }

    @Test
    void recordStatusChangePersistsPendingStatusRowWithStudentIdentity() throws Exception {
        AttemptEntity attempt = buildAttempt();
        attempt.setStatus(AttemptStatus.SUBMITTED);

        outbox.recordStatusChange(attempt, ChallengeType.PRACTICAL);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());
        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType()).isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_STATUS);
        assertThat(entity.getAggregateType()).isEqualTo("AttemptStatus");
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getOrganizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
        assertThat(entity.getMessageKey()).isEqualTo(STUDENT_ID.toString());
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_STATUS_CHANGED);
        assertThat(entity.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(entity.getPublishAt()).isNull();
        assertThat(entity.getCreatedBy()).isEqualTo(STUDENT_ID);
        assertThat(entity.getCreatedAt()).isNotNull();
        assertThat(entity.getAttemptCount()).isZero();

        assertThat(entity.getPayload())
                .contains("\"event_type\":\"ATTEMPT_STATUS_CHANGED\"")
                .contains("\"event_version\":1")
                .contains("\"producer\":\"tema-03-challenges-service\"")
                .contains("\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION + "\"")
                .contains("\"id_attempt\":\"" + ATTEMPT_ID + "\"")
                .contains("\"id_user\":\"" + STUDENT_ID + "\"")
                .contains("\"id_course\":\"" + COURSE_ID + "\"")
                .contains("\"challenge_id\":\"" + CHALLENGE_ID + "\"")
                .contains("\"content_type\":\"PRACTICAL\"")
                .contains("\"status\":\"SUBMITTED\"")
                .contains("\"occurred_at\":");

        Event<?> event = mapper.readValue(entity.getPayload(), Event.class);
        assertThat(event.eventId()).isEqualTo(entity.getId());
        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.ATTEMPT_STATUS_CHANGED);
        assertThat(event.eventVersion()).isEqualTo(Event.CURRENT_VERSION);
        assertThat(event.producer()).isEqualTo(Event.DEFAULT_PRODUCER);
        assertThat(event.timestamp()).isNotNull();
        assertThat(event.organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);

        JsonNode root = mapper.readTree(entity.getPayload());
        JsonNode payload = root.get("payload");
        assertThat(payload.properties().stream().map(Map.Entry::getKey).toList()).containsExactly(
                "id_attempt", "id_user", "id_course", "challenge_id", "content_type", "status", "occurred_at");
        assertThat(payload.get("occurred_at").asText()).isEqualTo(root.get("timestamp").asText());
    }

    @Test
    void recordStatusChangeWithoutStudentUsesSystemIdentity() {
        AttemptEntity attempt = buildAttempt();
        attempt.setStudentId(null);
        attempt.setStatus(AttemptStatus.STARTED);

        outbox.recordStatusChange(attempt, ChallengeType.THEORETICAL);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());
        assertThat(captor.getValue().getMessageKey()).isNull();
        assertThat(captor.getValue().getCreatedBy()).isEqualTo(AttemptClosureOutbox.SYSTEM_USER_ID);
    }

    @Test
    void statusChangeRowDoesNotUseClosureIndex() {
        AttemptEntity attempt = buildAttempt();
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);

        outbox.recordStatusChange(attempt, ChallengeType.PRACTICAL);

        verify(outboxEvents, never()).insertClosureIfAbsent(any());
        verify(outboxEvents).save(any(OutboxEventEntity.class));
    }

    @Test
    void cancelScheduledExpirationReturnsRepositoryCountForBothOutcomes() {
        when(outboxEvents.cancelPendingByAggregateIdAndType(eq(ATTEMPT_ID), eq(ChallengeEventTypes.ATTEMPT_EXPIRED),
                eq(OutboxEventStatus.PENDING), eq(OutboxEventStatus.CANCELLED), any(LocalDateTime.class)))
                .thenReturn(1, 0);

        assertThat(outbox.cancelScheduledExpiration(ATTEMPT_ID)).isEqualTo(1);
        assertThat(outbox.cancelScheduledExpiration(ATTEMPT_ID)).isZero();

        verify(outboxEvents, times(2)).cancelPendingByAggregateIdAndType(eq(ATTEMPT_ID),
                eq(ChallengeEventTypes.ATTEMPT_EXPIRED), eq(OutboxEventStatus.PENDING),
                eq(OutboxEventStatus.CANCELLED), any(LocalDateTime.class));
    }

    private String originalCompletedEnvelope() {
        return """
                {"event_id": "11111111-1111-1111-1111-111111111111",
                 "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                 "timestamp": "2026-10-01T10:30:00Z",
                 "producer": "tema-03-challenges-service",
                 "payload": {"id_user": "%s", "id_attempt": "%s",
                   "resources": {"coins": 10.00, "xp": 50, "add_live": false,
                     "subtract_live": false, "active_item": []}}}
                """.formatted(STUDENT_ID, ATTEMPT_ID);
    }

    private AttemptEntity buildAttempt() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(3)
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .isLate(false)
                .isMandatory(true)
                .coins(new BigDecimal("10.00"))
                .experience(50)
                .startedAt(LocalDateTime.of(2026, 10, 1, 10, 0))
                .completedAt(LocalDateTime.of(2026, 10, 1, 10, 30))
                .resolutionDurationSeconds(1800L)
                .build();
    }

    private ChallengeVersionEntity buildVersion() {
        return ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .versionNumber(1)
                .approvalThreshold(60)
                .retries(3)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true)
                .build();
    }

    private ChallengeEntity buildChallenge() {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .type(ChallengeType.THEORETICAL)
                .build();
    }

    private AttemptResultEntity buildResult() {
        return AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("80.00"))
                .build();
    }
    @Test
    @DisplayName("saveAbortedClosure with ClosureCause: persists aborted outbox event with cause")
    void saveAbortedClosureWithCausePersistsEntity() {
        AttemptEntity attempt = buildAttempt();
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(buildVersion()));
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(buildChallenge()));

        outbox.saveAbortedClosure(attempt, "CANCELLED", ClosureCause.CORRECTION_DEADLINE);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(captor.getValue().getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(captor.getValue().getPayload()).contains("CORRECTION_DEADLINE");
    }

    @Test
    @DisplayName("expediteScheduledExpiration: updates pending expiration alarms to immediate time")
    void expediteScheduledExpirationCallsRepository() {
        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        when(outboxEvents.expeditePendingByAggregateIdAndType(
                attemptId, ChallengeEventTypes.ATTEMPT_EXPIRED, OutboxEventStatus.PENDING, now))
                .thenReturn(1);

        int expedited = outbox.expediteScheduledExpiration(attemptId, now);

        assertThat(expedited).isEqualTo(1);
        verify(outboxEvents).expeditePendingByAggregateIdAndType(
                attemptId, ChallengeEventTypes.ATTEMPT_EXPIRED, OutboxEventStatus.PENDING, now);
    }
}
