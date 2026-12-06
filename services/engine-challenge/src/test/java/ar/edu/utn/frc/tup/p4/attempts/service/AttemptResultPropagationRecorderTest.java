package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

/**
 * Isolated unit test suite for {@link AttemptResultPropagationRecorder}.
 * Covers snapshot freezing, payload serialization, and verdict conversions.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptResultPropagationRecorderTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-26T15:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private AttemptResultPropagationRepository propagations;
    private AttemptGradeRevisionRepository revisions;
    private OutboxEventRepository outbox;
    private ObjectMapper mapper;

    private AttemptResultPropagationRecorder recorder;

    @BeforeEach
    void setUp() {
        propagations = mock(AttemptResultPropagationRepository.class);
        revisions = mock(AttemptGradeRevisionRepository.class);
        outbox = mock(OutboxEventRepository.class);
        mapper = new ObjectMapper();

        recorder = new AttemptResultPropagationRecorder(
                mock(AttemptClosureOutbox.class), propagations, revisions, outbox, mapper, FIXED_CLOCK);
    }

    @Test
    @DisplayName("Freezes snapshot with approved verdict and rounds score properly")
    void recordsApprovedSnapshotWithRoundedScore() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID closureId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .courseId(courseId)
                .challengeId(challengeId)
                .requiredMinimumsMet(true)
                .build();

        AttemptGradeRevisionEntity revision = AttemptGradeRevisionEntity.builder()
                .id(revisionId)
                .source("PRACTICAL")
                .sourceRevision(2)
                .sourceAuditId(UUID.randomUUID().toString())
                .reason("Re-evaluated test suite")
                .performedByUserId("teacher-42")
                .rectifiedAt(FIXED_INSTANT)
                .previousQuality(new BigDecimal("60.00"))
                .quality(new BigDecimal("85.60"))
                .previousScore(new BigDecimal("60.00"))
                .proposedScore(new BigDecimal("85.60"))
                .previousVerdict(AcademicResultStatus.FAILED)
                .proposedVerdict(AcademicResultStatus.PASSED)
                .previousCoins(new BigDecimal("10.00"))
                .proposedCoins(new BigDecimal("25.00"))
                .previousExperience(100)
                .proposedExperience(250)
                .build();

        when(revisions.countByAttemptIdAndApplicationStatus(
                attemptId, AttemptGradeRectification.APPLIED)).thenReturn(1L);

        OutboxEventEntity closureEvent = OutboxEventEntity.builder()
                .id(closureId)
                .aggregateId(attemptId)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .build();
        when(outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED))
                .thenReturn(Optional.of(closureEvent));

        recorder.record(attempt, revision);

        ArgumentCaptor<AttemptResultPropagationEntity> captor =
                ArgumentCaptor.forClass(AttemptResultPropagationEntity.class);
        verify(propagations).save(captor.capture());

        AttemptResultPropagationEntity entity = captor.getValue();
        assertThat(entity.getAttemptId()).isEqualTo(attemptId);
        assertThat(entity.getGradeRevisionId()).isEqualTo(revisionId);
        assertThat(entity.getResultRevision()).isEqualTo(2);
        assertThat(entity.getClosureEventId()).isEqualTo(closureId);
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED);
        assertThat(entity.getStatus()).isEqualTo(AttemptResultPropagationEntity.RELEASED);
        assertThat(entity.getCreatedAt()).isEqualTo(FIXED_INSTANT);
        assertThat(entity.getPayload()).contains(AttemptClosureEventAssembler.STATUS_APPROVED);
        assertThat(entity.getPayload()).contains("\"score\":86");
    }

    @Test
    @DisplayName("Freezes snapshot when closure event is absent and verdict is failed")
    void recordsDisapprovedSnapshotWhenClosureAbsent() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .build();

        AttemptGradeRevisionEntity revision = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID())
                .source("THEORETICAL")
                .sourceRevision(3)
                .sourceAuditId(UUID.randomUUID().toString())
                .reason("Plagiarism detected")
                .performedByUserId("admin-1")
                .rectifiedAt(FIXED_INSTANT)
                .previousQuality(new BigDecimal("80.00"))
                .quality(new BigDecimal("0.00"))
                .previousScore(new BigDecimal("80.00"))
                .proposedScore(new BigDecimal("0.00"))
                .previousVerdict(AcademicResultStatus.PASSED)
                .proposedVerdict(AcademicResultStatus.FAILED)
                .previousCoins(new BigDecimal("50.00"))
                .proposedCoins(BigDecimal.ZERO)
                .previousExperience(500)
                .proposedExperience(0)
                .build();

        when(revisions.countByAttemptIdAndApplicationStatus(
                attemptId, AttemptGradeRectification.APPLIED)).thenReturn(2L);
        when(outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
                attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED))
                .thenReturn(Optional.empty());

        recorder.record(attempt, revision);

        ArgumentCaptor<AttemptResultPropagationEntity> captor =
                ArgumentCaptor.forClass(AttemptResultPropagationEntity.class);
        verify(propagations).save(captor.capture());

        AttemptResultPropagationEntity entity = captor.getValue();
        assertThat(entity.getClosureEventId()).isNull();
        assertThat(entity.getResultRevision()).isEqualTo(3);
        assertThat(entity.getPayload()).contains(AttemptClosureEventAssembler.STATUS_DISAPPROVE);
        assertThat(entity.getPayload()).contains("\"score\":0");
    }

    @Test
    @DisplayName("Handles null scores and null verdicts safely")
    void handlesNullScoresAndVerdicts() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .build();

        AttemptGradeRevisionEntity revision = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID())
                .source("THEORETICAL")
                .sourceRevision(2)
                .sourceAuditId(UUID.randomUUID().toString())
                .reason("Adjustment")
                .performedByUserId("admin-1")
                .rectifiedAt(FIXED_INSTANT)
                .previousQuality(new BigDecimal("50.00"))
                .quality(new BigDecimal("50.00"))
                .previousScore(null)
                .proposedScore(null)
                .previousVerdict(null)
                .proposedVerdict(null)
                .build();

        when(revisions.countByAttemptIdAndApplicationStatus(any(), any())).thenReturn(0L);
        when(outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(any(), any()))
                .thenReturn(Optional.empty());

        recorder.record(attempt, revision);

        ArgumentCaptor<AttemptResultPropagationEntity> captor =
                ArgumentCaptor.forClass(AttemptResultPropagationEntity.class);
        verify(propagations).save(captor.capture());

        AttemptResultPropagationEntity entity = captor.getValue();
        assertThat(entity.getPayload()).contains("\"score\":null");
        assertThat(entity.getPayload()).contains("\"status\":null");
    }
}
