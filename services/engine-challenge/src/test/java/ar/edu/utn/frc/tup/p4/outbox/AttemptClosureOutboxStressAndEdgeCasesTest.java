package ar.edu.utn.frc.tup.p4.outbox;

import org.springframework.dao.DataIntegrityViolationException;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.events.AttemptExpiredPayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosurePayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Stress, boundary condition, and exception-path tests
 * for {@link AttemptClosureOutbox}.
 */
@ExtendWith(MockitoExtension.class)
class AttemptClosureOutboxStressAndEdgeCasesTest {

    private static final Instant FROZEN_NOW = Instant.parse("2026-10-27T08:00:00Z");
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();

    @Mock
    private OutboxEventRepository outboxEvents;

    @Mock
    private AttemptClosureEventAssembler assembler;

    @Mock
    private ObjectMapper mapper;

    @Mock
    private ChallengeVersionRepository versions;

    @Mock
    private ChallengeRepository challenges;

    @Mock
    private AttemptReversalEventAssembler reversals;

    private Clock clock;
    private AttemptClosureOutbox outbox;

    @BeforeEach
    void setUp() {
        // A successful atomic closure insert reports one row; zero means an active closure already exists.
        lenient().when(outboxEvents.insertClosureIfAbsent(any())).thenReturn(1);
        clock = Clock.fixed(FROZEN_NOW, ZoneOffset.UTC);
        outbox = new AttemptClosureOutbox(
                outboxEvents, assembler, mapper, versions,
                challenges, clock, reversals);
    }

    @Test
    @DisplayName("saveCompletedClosure wraps JacksonException into IllegalStateException")
    void saveCompletedClosureWrapsSerializationException() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().build();
        ChallengeEntity challenge = ChallengeEntity.builder().build();
        AttemptResultEntity result = AttemptResultEntity.builder().build();

        Event<ChallengeClosurePayload> fakeEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_COMPLETED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                closurePayload());

        when(assembler.completed(attempt, version, challenge, result, List.of()))
                .thenReturn(fakeEvent);
        when(mapper.writeValueAsString(any()))
                .thenThrow(mock(JacksonException.class));

        assertThatThrownBy(() -> outbox.saveCompletedClosure(
                attempt, version, challenge, result))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to serialize outbox event to JSON");
    }

    @Test
    @DisplayName("saveToOutbox ignores only the expected duplicate atomically")
    void saveToOutboxIgnoresAnAtomicDuplicate() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .build();
        Event<ChallengeClosurePayload> fakeEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_COMPLETED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                closurePayload());

        when(assembler.completed(any(), any(), any(), any(), any()))
                .thenReturn(fakeEvent);
        when(mapper.writeValueAsString(any())).thenReturn("{\"payload\":\"test\"}");
        when(outboxEvents.insertClosureIfAbsent(any())).thenReturn(0);

        assertThatThrownBy(() -> outbox.saveCompletedClosure(
                attempt,
                ChallengeVersionEntity.builder().build(),
                ChallengeEntity.builder().build(),
                AttemptResultEntity.builder().build()))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(outboxEvents).insertClosureIfAbsent(any(OutboxEventEntity.class));
    }

    @Test
    @DisplayName("buildEntity falls back to SYSTEM_USER_ID when studentId is null")
    void buildEntityFallsBackToSystemUserId() {
        AttemptEntity attemptWithoutStudent = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(null)
                .build();
        Event<ChallengeClosurePayload> fakeEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_COMPLETED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                closurePayload());

        when(assembler.completed(any(), any(), any(), any(), any()))
                .thenReturn(fakeEvent);
        when(mapper.writeValueAsString(any())).thenReturn("{}");

        outbox.saveCompletedClosure(
                attemptWithoutStudent, null, null, null);

        ArgumentCaptor<OutboxEventEntity> captor =
                ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getMessageKey()).isNull();
        assertThat(entity.getCreatedBy())
                .isEqualTo(AttemptClosureOutbox.SYSTEM_USER_ID);
    }

    @Test
    @DisplayName("scheduleAttemptExpiration handles null studentId safely")
    void scheduleAttemptExpirationHandlesNullStudentId() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(null)
                .build();
        Event<AttemptExpiredPayload> fakeEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.ATTEMPT_EXPIRED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                mock(AttemptExpiredPayload.class));

        when(assembler.expired(eq(attempt), eq(ChallengeType.PRACTICAL), eq(TimeLimitAction.CLOSE)))
                .thenReturn(fakeEvent);
        when(mapper.writeValueAsString(any())).thenReturn("{}");

        LocalDateTime publishAt = LocalDateTime.now(clock).plusMinutes(15);
        outbox.scheduleAttemptExpiration(
                attempt, ChallengeType.PRACTICAL, publishAt, TimeLimitAction.CLOSE);

        ArgumentCaptor<OutboxEventEntity> captor =
                ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType())
                .isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_TIMEOUT);
        assertThat(entity.getAggregateId()).isEqualTo(ATTEMPT_ID);
        assertThat(entity.getMessageKey()).isNull();
        assertThat(entity.getCreatedBy())
                .isEqualTo(AttemptClosureOutbox.SYSTEM_USER_ID);
        assertThat(entity.getPublishAt()).isEqualTo(publishAt);
    }

    @Test
    @DisplayName("saveAbortedClosure resolves missing version and challenge to null")
    void saveAbortedClosureResolvesMissingVersionAndChallenge() {
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .challengeVersionId(versionId)
                .challengeId(challengeId)
                .build();

        when(versions.findById(versionId)).thenReturn(Optional.empty());
        when(challenges.findById(challengeId)).thenReturn(Optional.empty());

        Event<ChallengeClosurePayload> fakeEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_ABORTED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                closurePayload());

        when(assembler.aborted(
                eq(attempt), eq(null), eq(null),
                eq(ClosureReason.EXPIRED.name()),
                any(ClosurePerformer.class), eq("timeout"), eq(ClosureCause.TIME_LIMIT_CLOSE)))
                .thenReturn(fakeEvent);
        when(mapper.writeValueAsString(any())).thenReturn("{}");

        outbox.saveAbortedClosure(
                attempt, ClosureReason.EXPIRED.name(),
                ClosurePerformer.system(), "timeout", ClosureCause.TIME_LIMIT_CLOSE);

        verify(outboxEvents).insertClosureIfAbsent(any(OutboxEventEntity.class));
    }

    @Test
    @DisplayName("cancelScheduledExpiration returns count and logs when positive")
    void cancelScheduledExpirationReturnsCount() {
        LocalDateTime expectedNow = LocalDateTime.now(clock);
        when(outboxEvents.cancelPendingByAggregateIdAndType(
                ATTEMPT_ID, ChallengeEventTypes.ATTEMPT_EXPIRED,
                OutboxEventStatus.PENDING, OutboxEventStatus.CANCELLED, expectedNow))
                .thenReturn(2);

        int count = outbox.cancelScheduledExpiration(ATTEMPT_ID);

        assertThat(count).isEqualTo(2);
    }

    @Test
    @DisplayName("cancelScheduledExpiration returns zero when no pending alarm found")
    void cancelScheduledExpirationReturnsZero() {
        LocalDateTime expectedNow = LocalDateTime.now(clock);
        when(outboxEvents.cancelPendingByAggregateIdAndType(
                ATTEMPT_ID, ChallengeEventTypes.ATTEMPT_EXPIRED,
                OutboxEventStatus.PENDING, OutboxEventStatus.CANCELLED, expectedNow))
                .thenReturn(0);

        int count = outbox.cancelScheduledExpiration(ATTEMPT_ID);

        assertThat(count).isZero();
    }

    @Test
    @DisplayName("expediteScheduledExpiration delegates to repository and returns count")
    void expediteScheduledExpirationDelegatesCorrectly() {
        LocalDateTime publishAt = LocalDateTime.now(clock);
        when(outboxEvents.expeditePendingByAggregateIdAndType(
                ATTEMPT_ID, ChallengeEventTypes.ATTEMPT_EXPIRED,
                OutboxEventStatus.PENDING, publishAt))
                .thenReturn(1);

        int count = outbox.expediteScheduledExpiration(ATTEMPT_ID, publishAt);

        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("saveReversal persists reversal entity with AGGREGATE_TYPE_ATTEMPT_REVERSAL")
    void saveReversalPersistsCorrectAggregateType() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .studentId(STUDENT_ID)
                .build();
        OutboxEventEntity originalClosure = OutboxEventEntity.builder()
                .id(UUID.randomUUID())
                .payload("{\"test\":true}")
                .build();

        Event<JsonNode> reversalEvent = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_REVERSED,
                FROZEN_NOW,
                TestOrganizations.TEST_ORGANIZATION,
                mock(JsonNode.class));

        ClosurePerformer performer = ClosurePerformer.system();
        when(reversals.reversed(originalClosure, "manual reset", performer))
                .thenReturn(reversalEvent);
        when(mapper.writeValueAsString(any())).thenReturn("{\"reversed\":true}");

        UUID reversalId = outbox.saveReversal(
                attempt, originalClosure, "manual reset", performer);

        assertThat(reversalId).isEqualTo(reversalEvent.eventId());

        ArgumentCaptor<OutboxEventEntity> captor =
                ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType())
                .isEqualTo(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT_REVERSAL);
        assertThat(entity.getEventType())
                .isEqualTo(ChallengeEventTypes.CHALLENGE_REVERSED);
    }

    // The outbox keeps the life debit request with the attempt, so the payload needs its resources.
    private static ChallengeClosurePayload closurePayload() {
        ChallengeClosurePayload payload = mock(ChallengeClosurePayload.class);
        when(payload.resources()).thenReturn(new ChallengeClosureResources(BigDecimal.ZERO, 0, false, false, List.of()));
        return payload;
    }
}
