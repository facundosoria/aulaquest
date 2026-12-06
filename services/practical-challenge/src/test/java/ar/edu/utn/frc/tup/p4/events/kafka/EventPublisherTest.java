package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EventPublisherTest {

    private static final Instant SUBMITTED_AT = Instant.parse("2026-10-11T12:34:56.789Z");

    private final PlatformEventBusProperties properties = new PlatformEventBusProperties();

    private final PlatformEventOutboxService outbox = mock(PlatformEventOutboxService.class);

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final EventPublisher publisher = new EventPublisher(properties, outbox, challenges, attempts);

    private static final UUID ORGANIZATION_ID = UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");

    @Test
    void recordsPracticalContentPersistedInTheOutboxKeyedByTheChallenge() {
        PracticalContentPersistedPayload payload = new PracticalContentPersistedPayload("challenge-1", "sha-1");
        when(challenges.findById("challenge-1")).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id("challenge-1").organizationId(ORGANIZATION_ID).build()));

        publisher.publishPracticalContentPersisted(payload);

        verify(outbox).enqueue(properties.getPracticalContentPersistedEventType(), "challenge-1",
                PlatformEventAggregateType.CHALLENGE, ORGANIZATION_ID, payload);
    }

    @Test
    void tellsWhetherTheContentOfAChallengeWasAlreadyAnnounced() {
        when(outbox.hasEvent(properties.getPracticalContentPersistedEventType(), "challenge-1")).thenReturn(true);

        assertThat(publisher.practicalContentAnnounced("challenge-1")).isTrue();
        assertThat(publisher.practicalContentAnnounced("challenge-2")).isFalse();
    }

    @Test
    void recordsAttemptFinalizedInTheOutboxKeyedByTheAttempt() {
        AttemptFinalizedPayload payload = new AttemptFinalizedPayload("attempt-1", SUBMITTED_AT);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1").organizationId(ORGANIZATION_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().organizationId(ORGANIZATION_ID).build())
                .build()));

        publisher.publishAttemptFinalized(payload);

        verify(outbox).enqueue(properties.getAttemptFinalizedEventType(), "attempt-1",
                PlatformEventAggregateType.ATTEMPT, ORGANIZATION_ID, payload);
    }

    @Test
    void recordsChallengeCorrectedInTheOutboxKeyedByTheAttempt() {
        ChallengeCorrectedPayload payload = new ChallengeCorrectedPayload("attempt-1", BigDecimal.TEN, "COMPLETED");
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1").organizationId(ORGANIZATION_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().organizationId(ORGANIZATION_ID).build())
                .build()));

        publisher.publishChallengeCorrected(payload);

        verify(outbox).enqueue(properties.getChallengeCorrectedEventType(), "attempt-1",
                PlatformEventAggregateType.ATTEMPT, ORGANIZATION_ID, payload);
    }

    @Test
    void recordsGradeRectifiedInTheOutboxKeyedByTheAttempt() {
        GradeRectifiedPayload payload = new GradeRectifiedPayload("attempt-1", 2, new BigDecimal("70.00"),
                new BigDecimal("80.50"), java.util.UUID.randomUUID(), "Missing semicolon.", "teacher-1", SUBMITTED_AT, null);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1").organizationId(ORGANIZATION_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().organizationId(ORGANIZATION_ID).build())
                .build()));

        publisher.publishGradeRectified(payload);

        verify(outbox).enqueue("CHALLENGE_GRADE_RECTIFIED", "attempt-1", PlatformEventAggregateType.ATTEMPT,
                ORGANIZATION_ID, payload);
    }
}
