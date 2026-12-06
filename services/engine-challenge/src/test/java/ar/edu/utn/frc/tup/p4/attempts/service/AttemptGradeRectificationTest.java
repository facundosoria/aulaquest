package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/**
 * Isolated unit test suite for {@link AttemptGradeRectification}.
 * Covers happy paths, boundary validations, fault detection, and conflicts.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount", "PMD.GodClass"})
class AttemptGradeRectificationTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-26T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private AttemptRepository attempts;
    private AttemptResultRepository results;
    private ChallengeVersionRepository versions;
    private ChallengeRepository challenges;
    private PracticalAttemptEventReceiptRepository receipts;
    private AttemptGradeRevisionRepository revisions;
    private RewardSnapshotReader snapshots;
    private AttemptOutcomeCalculator calculator;
    private ProgressProjectionService progress;
    private AttemptGradeRevisionConflictRepository conflicts;
    private AttemptResultPropagationRecorder propagation;
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    private MeterRegistry meters;
    private Counter counter;
    private LegacyDailyStreakClaims legacyDailyStreaks;
    private StreakService streaks;
    private List<AttemptGradeRevisionEntity> storedRevisions;

    private AttemptGradeRectification service;

    @BeforeEach
    void setUp() {
        storedRevisions = new ArrayList<>();
        attempts = mock(AttemptRepository.class);
        results = mock(AttemptResultRepository.class);
        versions = mock(ChallengeVersionRepository.class);
        challenges = mock(ChallengeRepository.class);
        receipts = mock(PracticalAttemptEventReceiptRepository.class);
        revisions = mock(AttemptGradeRevisionRepository.class);
        snapshots = mock(RewardSnapshotReader.class);
        calculator = mock(AttemptOutcomeCalculator.class);
        progress = mock(ProgressProjectionService.class);
        conflicts = mock(AttemptGradeRevisionConflictRepository.class);
        propagation = mock(AttemptResultPropagationRecorder.class);
        experienceBreakdowns = mock(AttemptExperienceBreakdownStore.class);
        meters = mock(MeterRegistry.class);
        counter = mock(Counter.class);
        legacyDailyStreaks = mock(LegacyDailyStreakClaims.class);
        streaks = mock(StreakService.class);

        when(meters.counter(any(), any(), any())).thenReturn(counter);
        when(meters.counter(any(String.class))).thenReturn(counter);
        when(legacyDailyStreaks.mergeInto(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(calculator.applyStreaks(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(streaks.storedRewardsOf(any())).thenReturn(Optional.empty());
        when(streaks.recomputeAndReplace(any(), any())).thenReturn(StreakRewards.none());
        when(revisions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(revisions.saveAndFlush(any())).thenAnswer(invocation -> {
            AttemptGradeRevisionEntity entity = invocation.getArgument(0);
            storedRevisions.add(entity);
            return entity;
        });
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(any()))
                .thenAnswer(invocation -> new ArrayList<>(storedRevisions));

        service = new AttemptGradeRectification(
                attempts, results, versions, challenges, receipts, revisions,
                snapshots, calculator, progress, conflicts, propagation,
                experienceBreakdowns, meters, FIXED_CLOCK, legacyDailyStreaks, streaks,
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
    }

    @Test
    @DisplayName("Throws when attemptId is null in fact")
    void throwsWhenAttemptIdIsNull() {
        GradeRectificationFact fact = new GradeRectificationFact(
                null, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Grade rectification needs an attempt");
    }

    @Test
    @DisplayName("Throws when grade revision is less than two")
    void throwsWhenGradeRevisionIsLessThanTwo() {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 1, new BigDecimal("70.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("revision of two or more");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01", "-10.00", "150.00"})
    @DisplayName("Throws when previousQuality is out of allowed range [0, 100]")
    void throwsWhenPreviousQualityIsOutOfRange(String invalidQuality) {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal(invalidQuality), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 0 and 100");
    }

    @Test
    @DisplayName("Throws when previousQuality has more than two decimal places")
    void throwsWhenPreviousQualityExceedsTwoDecimals() {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.125"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("with two decimals");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01"})
    @DisplayName("Throws when target quality is out of range")
    void throwsWhenQualityIsOutOfRange(String invalidQuality) {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal(invalidQuality),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be between 0 and 100");
    }

    @Test
    @DisplayName("Throws when quality has more than two decimal places")
    void throwsWhenQualityExceedsTwoDecimals() {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.999"),
                UUID.randomUUID().toString(), "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("with two decimals");
    }

    @Test
    @DisplayName("Throws when auditId is null")
    void throwsWhenAuditIdIsBlank() {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                null, "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs its audit, reason, actor and date");
    }

    @Test
    @DisplayName("Throws when auditId is not a valid UUID string")
    void throwsWhenAuditIdIsNotValidUuid() {
        GradeRectificationFact fact = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                "not-a-uuid", "Correction", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Throws when reason or actor is blank or rectifiedAt is null")
    void throwsWhenMetadataFieldsAreBlank() {
        UUID validAudit = UUID.randomUUID();
        GradeRectificationFact blankReason = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                validAudit.toString(), "", "user-1", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), blankReason, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);

        GradeRectificationFact blankActor = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                validAudit.toString(), "Reason", "  ", FIXED_INSTANT, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), blankActor, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);

        GradeRectificationFact nullDate = new GradeRectificationFact(
                UUID.randomUUID(), 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                validAudit.toString(), "Reason", "user-1", null, false,
                null, null, null);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), nullDate, ChallengeType.THEORETICAL))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Throws AttemptNotFoundException when locking unknown attempt")
    void throwsWhenAttemptNotFound() {
        UUID attemptId = UUID.randomUUID();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Throws IllegalArgumentException when challenge authority mismatches")
    void throwsWhenChallengeAuthorityMismatches() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(false);

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Grade rectification attempt is not PRACTICAL");
    }

    @Test
    @DisplayName("Returns existing status when duplicate event arrives with identical content")
    void returnsStoredStatusOnSameEventDuplicate() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        AttemptGradeRevisionEntity stored = AttemptGradeRevisionEntity.builder()
                .attemptId(attemptId)
                .source("THEORETICAL")
                .sourceRevision(2)
                .sourceEventId(eventId)
                .previousQuality(new BigDecimal("70.00"))
                .quality(new BigDecimal("85.00"))
                .sourceAuditId(fact.auditId())
                .reason(fact.reason())
                .performedByUserId(fact.performedByUserId())
                .rectifiedAt(fact.rectifiedAt())
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.APPLIED);
        verify(conflicts, never()).save(any());
    }

    @Test
    @DisplayName("Records conflict when same event arrives with altered content")
    void recordsConflictWhenSameEventReusedWithDifferentContent() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "90.00");

        AttemptGradeRevisionEntity stored = AttemptGradeRevisionEntity.builder()
                .attemptId(attemptId)
                .source("THEORETICAL")
                .sourceRevision(2)
                .sourceEventId(eventId)
                .previousQuality(new BigDecimal("70.00"))
                .quality(new BigDecimal("85.00"))
                .sourceAuditId(fact.auditId())
                .reason("Different reason")
                .performedByUserId(fact.performedByUserId())
                .rectifiedAt(fact.rectifiedAt())
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));
        when(conflicts.existsByAttemptIdAndSourceEventIdAndReason(eq(attemptId), eq(eventId), eq("event-id-reused")))
                .thenReturn(false);

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any(AttemptGradeRevisionConflictEntity.class));
        verify(counter).increment();
    }

    @Test
    @DisplayName("Returns stored status when revision already exists with identical content")
    void returnsStoredStatusOnSameRevisionDuplicate() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        AttemptGradeRevisionEntity stored = AttemptGradeRevisionEntity.builder()
                .attemptId(attemptId)
                .source("THEORETICAL")
                .sourceRevision(2)
                .previousQuality(new BigDecimal("70.00"))
                .quality(new BigDecimal("85.00"))
                .sourceAuditId(fact.auditId())
                .reason(fact.reason())
                .performedByUserId(fact.performedByUserId())
                .rectifiedAt(fact.rectifiedAt())
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 2))
                .thenReturn(Optional.of(stored));

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.APPLIED);
    }

    @Test
    @DisplayName("Records conflict when revision number reused with different quality")
    void recordsConflictWhenRevisionReusedWithDifferentQuality() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "95.00");

        AttemptGradeRevisionEntity stored = AttemptGradeRevisionEntity.builder()
                .attemptId(attemptId)
                .source("THEORETICAL")
                .sourceRevision(2)
                .previousQuality(new BigDecimal("70.00"))
                .quality(new BigDecimal("80.00"))
                .sourceAuditId(fact.auditId())
                .reason(fact.reason())
                .performedByUserId(fact.performedByUserId())
                .rectifiedAt(fact.rectifiedAt())
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 2))
                .thenReturn(Optional.of(stored));

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any());
    }

    @Test
    @DisplayName("Records conflict when auditId is reused in another revision")
    void recordsConflictWhenAuditIdReused() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).build();
        GradeRectificationFact fact = validFact(attemptId, 3, "80.00", "90.00");

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 3))
                .thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(attemptId, "THEORETICAL", fact.auditId()))
                .thenReturn(Optional.of(AttemptGradeRevisionEntity.builder().build()));

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any());
    }

    @Test
    @DisplayName("Marks SUPERSEDED when incoming revision is older or equal to applied revision")
    void marksSupersededWhenRevisionIsOlderThanCurrent() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.COMPLETED).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "80.00");

        AttemptGradeRevisionEntity appliedRev = AttemptGradeRevisionEntity.builder()
                .sourceRevision(3)
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 2))
                .thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(attemptId, "THEORETICAL", fact.auditId()))
                .thenReturn(Optional.empty());
        storedRevisions.add(appliedRev);

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.SUPERSEDED);
    }

    @ParameterizedTest
    @DisplayName("Keeps PENDING when attempt is still awaiting first grade")
    @ValueSource(strings = {"PROVISIONING", "STARTED", "SUBMITTED"})
    void keepsPendingWhenAttemptAwaitingFirstGrade(String statusName) {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.valueOf(statusName))
                .build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "80.00");

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 2))
                .thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(attemptId, "THEORETICAL", fact.auditId()))
                .thenReturn(Optional.empty());

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.PENDING);
    }

    @Test
    @DisplayName("Marks conflict when attempt is not completed and not awaiting first grade")
    void marksConflictWhenAttemptNotCompleted() {
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.FAILED).build();
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "80.00");

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "THEORETICAL", 2))
                .thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(attemptId, "THEORETICAL", fact.auditId()))
                .thenReturn(Optional.empty());

        when(results.findByAttemptId(attemptId)).thenReturn(Optional.empty());

        String result = service.apply(eventId, fact, ChallengeType.THEORETICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
    }

    @Test
    @DisplayName("Throws ChallengeVersionUnavailableException when challenge version is missing")
    void throwsWhenChallengeVersionNotFound() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL))
                .isInstanceOf(ChallengeVersionUnavailableException.class);
    }

    @Test
    @DisplayName("Marks conflict when practical challenge has manual grading mode")
    void marksConflictWhenPracticalChallengeHasManualGradingMode() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.MANUAL)
                .build();

        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));

        String result = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
    }

    @Test
    @DisplayName("Marks conflict when historical inputs do not reproduce the stored result")
    void marksConflictWhenHistoricalInputsDoNotReproduceStoredResult() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .build();

        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));

        AttemptRewardParametersSnapshot params = sampleSnapshot();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(snapshots.decode(any())).thenReturn(params);
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(Collections.emptyList());

        // Previous outcome has a mismatch with stored result (different score)
        AttemptOutcomeCalculator.Outcome previousOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("60.00"), AcademicResultStatus.PASSED, new BigDecimal("10.00"), 100, null);
        when(calculator.calculate(any(), any(), any(), any(), any())).thenReturn(previousOutcome);

        String result = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.CONFLICT);
    }

    @Test
    @DisplayName("Happy path: applies revision successfully and records telemetry and propagation")
    void appliesRevisionSuccessfully() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");

        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .build();

        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));

        AttemptRewardParametersSnapshot params = sampleSnapshot();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(snapshots.decode(any())).thenReturn(params);
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(Collections.emptyList());

        // Outcome reproduces historical result
        AttemptOutcomeCalculator.Outcome historicalOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("70.00"), AcademicResultStatus.PASSED, new BigDecimal("10.00"), 100, null);
        // Proposed outcome for 85.00 quality
        AttemptOutcomeCalculator.Outcome proposedOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("85.00"), AcademicResultStatus.PASSED, new BigDecimal("15.00"), 150, null);

        when(calculator.calculate(any(), any(), any(), any(), any()))
                .thenReturn(historicalOutcome)
                .thenReturn(proposedOutcome);

        String result = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(resultEntity.getScore()).isEqualByComparingTo("85.00");
        assertThat(attempt.getCoins()).isEqualByComparingTo("15.00");
        assertThat(attempt.getExperience()).isEqualTo(150);
        verify(results).saveAndFlush(resultEntity);
        verify(attempts).saveAndFlush(attempt);
        verify(progress).updateOnAttemptClosed(any(), any(), any(), any());
        verify(propagation).record(eq(attempt), any());
    }

    @Test
    @DisplayName("Rectification reproduces stored streaks and applies recomputed ones")
    void appliesStoredAndRecomputedStreaks() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "85.00");
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .build();
        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));
        AttemptRewardParametersSnapshot params = sampleSnapshot();
        AttemptOutcomeCalculator.Outcome historicalOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("70.00"), AcademicResultStatus.PASSED, new BigDecimal("10.00"), 100, null);
        AttemptOutcomeCalculator.Outcome proposedOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("85.00"), AcademicResultStatus.PASSED, new BigDecimal("15.00"), 150, null);
        StreakRewards storedStreaks = new StreakRewards(new StreakCounters(3, 4, 5, 10, 5),
                List.of(
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 3, 50, 100),
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 4, 30, 10)));
        StreakRewards proposedStreaks = new StreakRewards(new StreakCounters(3, 4, 6, 10, 6),
                List.of(
                        new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 6, 5, 10),
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 4, 30, 10)));

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(snapshots.decode(any())).thenReturn(params);
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(Collections.emptyList());
        when(streaks.storedRewardsOf(attemptId)).thenReturn(Optional.of(storedStreaks));
        when(streaks.recomputeAndReplace(attempt, AcademicResultStatus.PASSED)).thenReturn(proposedStreaks);
        when(calculator.calculate(any(), any(), any(), any(), any()))
                .thenReturn(historicalOutcome)
                .thenReturn(proposedOutcome);

        String result = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.APPLIED);
        verify(streaks).storedRewardsOf(attemptId);
        verify(legacyDailyStreaks).mergeInto(attemptId, storedStreaks);
        verify(streaks).recomputeAndReplace(attempt, AcademicResultStatus.PASSED);
        verify(calculator).applyStreaks(any(), eq(storedStreaks));
        verify(calculator).applyStreaks(any(), eq(proposedStreaks));
    }

    @ParameterizedTest
    @CsvSource({"70.00, PASSED, 50.00, 175", "60.00, FAILED, 0.00, 0"})
    void rectifiesAnExistingApprovalOrLegacyBoundaryFailure(
            String previousQuality, AcademicResultStatus previousVerdict, String previousCoins, int previousXp) {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setCoins(new BigDecimal(previousCoins));
        attempt.setExperience(previousXp);
        AttemptResultEntity resultEntity = completedResult(attemptId);
        BigDecimal previousScore = new BigDecimal(previousQuality);
        resultEntity.setScore(previousScore);
        resultEntity.setStatus(previousVerdict);
        GradeRectificationFact fact = validFact(attemptId, 2, previousQuality, "85.00");
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .thresholdInclusive(false)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, previousScore);

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(Collections.emptyList());

        String status = rectificationWithRealCalculator().apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(resultEntity.getScore()).isEqualByComparingTo("85");
        assertThat(resultEntity.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        // Golden: 250 * 85% = 212.5, rounded HALF_UP to 213 XP and the same optional 50 coins.
        assertThat(attempt.getExperience()).isEqualTo(213);
        assertThat(attempt.getCoins()).isEqualByComparingTo("50.00");
        ArgumentCaptor<ExperienceBreakdown> captor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), captor.capture());
        assertThat(captor.getValue().total()).isEqualTo(213);
        assertThat(captor.getValue().rows()).containsExactly(
                new ExperienceBreakdown.Row(ExperienceBreakdown.BASE_ROW, new BigDecimal("213.00")));
        assertThat(captor.getValue().modifiers()).isEmpty();
    }

    private AttemptGradeRectification rectificationWithRealCalculator() {
        return new AttemptGradeRectification(
                attempts, results, versions, challenges, receipts, revisions,
                snapshots, new AttemptOutcomeCalculator(new AttemptRewardRules()), progress, conflicts, propagation,
                experienceBreakdowns, meters, FIXED_CLOCK, legacyDailyStreaks, streaks,
                new AttemptRewardEligibility(attempts, mock(StreakScopeLock.class)));
    }

    @Test
    @DisplayName("applyPending does nothing when history has no PENDING rows or has APPLIED rows")
    void applyPendingReturnsEarlyWhenNoPendingOrAlreadyApplied() {
        UUID attemptId = UUID.randomUUID();
        AttemptGradeRevisionEntity applied = AttemptGradeRevisionEntity.builder()
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId))
                .thenReturn(List.of(applied));

        service.applyPending(attemptId);

        verify(attempts, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("firstGrade uses ZERO when practical receipt is NO_COMPILE without quality")
    void firstGradeUsesZeroOnCompilationFailure() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setCoins(BigDecimal.ZERO);
        attempt.setExperience(0);

        AttemptResultEntity resultEntity = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(BigDecimal.ZERO)
                .status(AcademicResultStatus.FAILED)
                .build();

        GradeRectificationFact fact = validFact(attemptId, 2, "0.00", "80.00");

        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .build();

        PracticalAttemptEventReceiptEntity receipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, AttemptFactTransitions.NO_COMPILE, null);

        AttemptRewardParametersSnapshot params = sampleSnapshot();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(resultEntity));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(receipt));
        when(snapshots.decode(any())).thenReturn(params);
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(Collections.emptyList());

        AttemptOutcomeCalculator.Outcome zeroOutcome = new AttemptOutcomeCalculator.Outcome(
                BigDecimal.ZERO, AcademicResultStatus.FAILED, BigDecimal.ZERO, 0, null);
        AttemptOutcomeCalculator.Outcome proposedOutcome = new AttemptOutcomeCalculator.Outcome(
                new BigDecimal("80.00"), AcademicResultStatus.PASSED, new BigDecimal("10.00"), 100, null);

        when(calculator.calculate(any(), any(), any(), any(), any()))
                .thenReturn(zeroOutcome)
                .thenReturn(proposedOutcome);

        String result = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(result).isEqualTo(AttemptGradeRectification.APPLIED);
    }

    @Test
    @DisplayName("An expired attempt that holds a partial result moves its score and awards nothing")
    void movesThePartialScoreOfAnExpiredAttemptWithoutAwardingAnything() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = expiredAttempt(attemptId, challengeId, versionId, ClosureReason.EXPIRED);
        AttemptResultEntity partial = partialResult(attemptId, "35.00");
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "90.00");
        stubPracticalRectification(attempt, partial, versionId, challengeId);
        when(calculator.challengeScoreFromRubricPercentage(any(), any())).thenAnswer(call -> {
            BigDecimal quality = call.getArgument(0);
            return quality.divide(BigDecimal.valueOf(2));
        });
        when(calculator.roundedPartialScore(any(), any())).thenAnswer(call -> call.getArgument(0));

        String status = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(partial.getScore()).isEqualByComparingTo("45.00");
        assertThat(partial.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(attempt.getCoins()).isNull();
        assertThat(attempt.getExperience()).isNull();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        verify(results).saveAndFlush(partial);
        verify(progress).updateOnAttemptClosed(any(), any(), any(), any());
        verify(propagation).record(eq(attempt), any());
        verify(attempts, never()).saveAndFlush(attempt);
        verify(calculator, never()).calculate(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A partial score that the first grade does not reproduce is a conflict, not a guess")
    void leavesAPartialScoreThatTheFirstGradeDoesNotReproduceAsAConflict() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = expiredAttempt(attemptId, challengeId, versionId, ClosureReason.EXPIRED);
        AttemptResultEntity partial = partialResult(attemptId, "12.00");
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "90.00");
        stubPracticalRectification(attempt, partial, versionId, challengeId);
        when(calculator.challengeScoreFromRubricPercentage(any(), any())).thenAnswer(call -> {
            BigDecimal quality = call.getArgument(0);
            return quality.divide(BigDecimal.valueOf(2));
        });
        when(calculator.roundedPartialScore(any(), any())).thenAnswer(call -> call.getArgument(0));

        String status = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(partial.getScore()).isEqualByComparingTo("12.00");
        verify(results, never()).saveAndFlush(partial);
        verify(progress, never()).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    @DisplayName("An attempt closed by a professor or abandoned still cannot be rectified")
    void keepsAnAttemptClosedForAnotherReasonAsAConflict() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = expiredAttempt(attemptId, challengeId, versionId, ClosureReason.CANCELLED);
        AttemptResultEntity partial = partialResult(attemptId, "35.00");
        GradeRectificationFact fact = validFact(attemptId, 2, "70.00", "90.00");
        stubPracticalRectification(attempt, partial, versionId, challengeId);

        String status = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(partial.getScore()).isEqualByComparingTo("35.00");
        verify(results, never()).saveAndFlush(partial);
    }

    @Test
    @DisplayName("Practical rectification persists criteria rows and requiredMinimumsMet with revision")
    void practicalRectificationPersistsCriteriaAndRequiredMinimumsMet() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.SUBMITTED).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Correctness",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("85.00"),
                        new BigDecimal("51.00"), new BigDecimal("50"), true, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Style",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("0.00"),
                        new BigDecimal("0"), new BigDecimal("0"), true, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("51.00"),
                UUID.randomUUID().toString(), "Rubric adjustment", "prof-1", FIXED_INSTANT, false,
                criteria, Boolean.TRUE, null);

        String status = service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(storedRevisions).hasSize(1);
        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.getRequiredMinimumsMet()).isTrue();
        assertThat(stored.getCriteria()).hasSize(2);
        AttemptGradeRevisionCriterionEntity first = stored.getCriteria().get(0);
        assertThat(first.getRevisionId()).isEqualTo(stored.getId());
        assertThat(first.getCriterionId()).isEqualTo("c1");
        assertThat(first.getKind()).isEqualTo("CRITERION");
        assertThat(first.getCapped()).isNull();
        AttemptGradeRevisionCriterionEntity second = stored.getCriteria().get(1);
        assertThat(second.getKind()).isEqualTo("CRITERION");
        assertThat(second.getCriterionId()).isEqualTo("c2");

        List<RectifiedCriterion> dimensions = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("70.00"),
                        new BigDecimal("0"), null, null, false, true, CriterionSource.DETERMINISTIC));
        GradeRectificationFact dimFact = new GradeRectificationFact(
                attemptId, 3, new BigDecimal("51.00"), new BigDecimal("0.00"),
                UUID.randomUUID().toString(), "Dimension adjustment", "prof-1", FIXED_INSTANT, false,
                dimensions, null, null);
        assertThat(service.apply(UUID.randomUUID(), dimFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.PENDING);
        AttemptGradeRevisionCriterionEntity storedDim = storedRevisions.get(1).getCriteria().get(0);
        assertThat(storedDim.getKind()).isEqualTo("DIMENSION");
        assertThat(storedDim.getCapped()).isTrue();
    }

    @Test
    @DisplayName("Practical rectification with invalid criteria stores durable CONFLICT and blocks replay")
    void practicalRectificationWithInvalidCriteriaStoresDurableConflict() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String auditId = UUID.randomUUID().toString();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.COMPLETED).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        GradeRectificationFact invalidFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                auditId, "Bad payload", "prof-1", FIXED_INSTANT, false,
                null, null, "score out of range: 120");

        String firstStatus = service.apply(eventId, invalidFact, ChallengeType.PRACTICAL);

        assertThat(firstStatus).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(storedRevisions).hasSize(1);
        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.getApplicationStatus()).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(stored.getConflictReason()).isEqualTo("invalid-criteria: score out of range: 120");
        verify(results, never()).saveAndFlush(any());

        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));
        String replayedSameEvent = service.apply(eventId, invalidFact, ChallengeType.PRACTICAL);
        assertThat(replayedSameEvent).isEqualTo(AttemptGradeRectification.CONFLICT);

        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "PRACTICAL", 2))
                .thenReturn(Optional.of(stored));
        GradeRectificationFact validSameRevision = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                auditId, "Bad payload", "prof-1", FIXED_INSTANT, false,
                null, null, null);
        String replayedValidRevision = service.apply(UUID.randomUUID(), validSameRevision, ChallengeType.PRACTICAL);
        assertThat(replayedValidRevision).isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any(AttemptGradeRevisionConflictEntity.class));
    }

    @Test
    @DisplayName("Theoretical rectification ignores new fields even if invalid")
    void theoreticalRectificationIgnoresNewFields() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.SUBMITTED).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("60.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Theoretical regrade", "prof-1", FIXED_INSTANT, false,
                List.of(), Boolean.TRUE, "invalid shape");

        String status = service.apply(UUID.randomUUID(), fact, ChallengeType.THEORETICAL);

        assertThat(status).isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(storedRevisions).hasSize(1);
        assertThat(storedRevisions.get(0).getRequiredMinimumsMet()).isNull();
        assertThat(storedRevisions.get(0).getCriteria()).isEmpty();
    }

    @Test
    @DisplayName("sameContent ignores criterion order and decimal scale but flags metadata differences")
    void sameContentComparesCriteriaOrderInsensitivelyAndFlagsDifferences() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String auditId = UUID.randomUUID().toString();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).status(AttemptStatus.SUBMITTED).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);

        AttemptGradeRevisionEntity stored = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .source("PRACTICAL")
                .sourceRevision(2)
                .sourceAuditId(auditId)
                .sourceEventId(eventId)
                .previousQuality(new BigDecimal("60.00"))
                .quality(new BigDecimal("80.00"))
                .reason("Rubric adjustment")
                .performedByUserId("prof-1")
                .rectifiedAt(FIXED_INSTANT)
                .minimumsWaived(false)
                .requiredMinimumsMet(null)
                .applicationStatus(AttemptGradeRectification.PENDING)
                .build();
        stored.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                .criterionId("CORRECTNESS").kind("DIMENSION").label("Correctness").weight(new BigDecimal("50.00"))
                .score(new BigDecimal("80.0")).contribution(new BigDecimal("40.00"))
                .notApplicable(false).capped(Boolean.FALSE).source("DETERMINISTIC").build());
        stored.addCriterion(AttemptGradeRevisionCriterionEntity.builder()
                .criterionId("STYLE").kind("DIMENSION").label("Style").weight(new BigDecimal("50.00"))
                .score(new BigDecimal("80.00")).contribution(new BigDecimal("40.0"))
                .notApplicable(false).capped(Boolean.FALSE).source("DETERMINISTIC").build());

        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));

        List<RectifiedCriterion> reorderedDifferentScale = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("50"), null, new BigDecimal("80.0"), new BigDecimal("40"),
                        null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("50.0"), null, new BigDecimal("80.00"), new BigDecimal("40.0"),
                        null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC));
        GradeRectificationFact duplicateFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("60.0"), new BigDecimal("80.0"),
                auditId, "Rubric adjustment", "prof-1", FIXED_INSTANT, false,
                reorderedDifferentScale, null, null);

        assertThat(service.apply(eventId, duplicateFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.PENDING);
        verify(conflicts, never()).save(any());

        List<RectifiedCriterion> changedCapped = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("50"), null, new BigDecimal("80.0"), new BigDecimal("40"),
                        null, null, false, Boolean.TRUE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("50.0"), null, new BigDecimal("80.00"), new BigDecimal("40.0"),
                        null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC));
        GradeRectificationFact alteredFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("60.0"), new BigDecimal("80.0"),
                auditId, "Rubric adjustment", "prof-1", FIXED_INSTANT, false,
                changedCapped, null, null);

        assertThat(service.apply(eventId, alteredFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any(AttemptGradeRevisionConflictEntity.class));
    }

    @Test
    @DisplayName("Applies Motor calculation on source mismatch, records source values once, and replays as duplicate")
    void appliesMotorCalculationOnMismatchOnceAndReplaysAsDuplicate() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("80.00"),
                        new BigDecimal("48.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("80.00"),
                        new BigDecimal("32.00"), new BigDecimal("50"), Boolean.FALSE, false, null,
                        CriterionSource.DETERMINISTIC));
        UUID rev2EventId = UUID.randomUUID();
        String rev2AuditId = UUID.randomUUID().toString();
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("85.00"),
                rev2AuditId, "Rubric fix", "prof-1", FIXED_INSTANT, false,
                rev2Criteria, Boolean.FALSE, null);

        AttemptGradeRectification realService = rectificationWithRealCalculator();
        assertThat(realService.apply(rev2EventId, rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);

        AttemptGradeRevisionEntity storedRev2 = storedRevisions.get(0);
        assertThat(storedRev2.getQuality()).isEqualByComparingTo("80.00");
        assertThat(storedRev2.getRequiredMinimumsMet()).isTrue();
        assertThat(storedRev2.isSourceMismatch()).isTrue();
        assertThat(storedRev2.getSourceQuality()).isEqualByComparingTo("85.00");
        assertThat(storedRev2.getSourceMinimumsMet()).isFalse();
        assertThat(result.getScore()).isEqualByComparingTo("80");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getRequiredMinimumsMet()).isFalse();
        assertThat(attempt.getExperience()).isEqualTo(200);
        verify(mismatchCounter).increment();

        ArgumentCaptor<ExperienceBreakdown> breakdownCaptor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), breakdownCaptor.capture());
        assertThat(breakdownCaptor.getValue().rows()).containsExactly(
                new ExperienceBreakdown.Row("criterion-c1", new BigDecimal("120.00")),
                new ExperienceBreakdown.Row("criterion-c2", new BigDecimal("80.00")));

        when(revisions.findBySourceEventId(rev2EventId)).thenReturn(Optional.of(storedRev2));
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "PRACTICAL", 2))
                .thenReturn(Optional.of(storedRev2));
        assertThat(realService.apply(rev2EventId, rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(realService.apply(UUID.randomUUID(), rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        verify(conflicts, never()).save(any());

        List<RectifiedCriterion> alteredCriteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("90.00"),
                        new BigDecimal("54.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("80.00"),
                        new BigDecimal("32.00"), new BigDecimal("50"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact alteredSameAudit = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("85.00"),
                rev2AuditId, "Rubric fix", "prof-1", FIXED_INSTANT, false,
                alteredCriteria, Boolean.FALSE, null);
        assertThat(realService.apply(UUID.randomUUID(), alteredSameAudit, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(conflicts).save(any(AttemptGradeRevisionConflictEntity.class));

        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(attemptId, "PRACTICAL", 3))
                .thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(eq(attemptId), eq("PRACTICAL"), any()))
                .thenReturn(Optional.empty());
        GradeRectificationFact rev3Global = new GradeRectificationFact(
                attemptId, 3, new BigDecimal("85.00"), new BigDecimal("90.00"),
                UUID.randomUUID().toString(), "Global bump", "prof-1", FIXED_INSTANT, true,
                null, null, null);
        assertThat(realService.apply(UUID.randomUUID(), rev3Global, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(result.getScore()).isEqualByComparingTo("90");
        verify(mismatchCounter).increment();
    }

    @Test
    @DisplayName("Out-of-order dimension and global revisions apply in chain with dimension XP prefixes")
    void outOfOrderDimensionsAndGlobalRevisionsApplyWithDimensionPrefix() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        AttemptGradeRectification realService = rectificationWithRealCalculator();

        GradeRectificationFact rev3Global = new GradeRectificationFact(
                attemptId, 3, new BigDecimal("65.00"), new BigDecimal("70.00"),
                UUID.randomUUID().toString(), "Global adjustment", "prof-1", FIXED_INSTANT, false,
                null, null, null);
        assertThat(realService.apply(UUID.randomUUID(), rev3Global, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.PENDING);

        List<RectifiedCriterion> rev2Dimensions = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("80"), new BigDecimal("80"), new BigDecimal("65.00"),
                        new BigDecimal("52.00"), null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("20"), new BigDecimal("20"), new BigDecimal("65.00"),
                        new BigDecimal("13.00"), null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "PERFORMANCE", "Performance",
                        new BigDecimal("0"), new BigDecimal("0"), new BigDecimal("0.00"),
                        new BigDecimal("0.00"), null, null, true, null, CriterionSource.DETERMINISTIC));
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("65.00"),
                UUID.randomUUID().toString(), "Dimension edit", "prof-1", FIXED_INSTANT, false,
                rev2Dimensions, null, null);

        assertThat(realService.apply(UUID.randomUUID(), rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(storedRevisions).extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                .containsExactly(AttemptGradeRectification.APPLIED, AttemptGradeRectification.APPLIED);
        assertThat(result.getScore()).isEqualByComparingTo("70");

        ArgumentCaptor<ExperienceBreakdown> breakdownCaptor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns, times(2)).replace(eq(attemptId), breakdownCaptor.capture());
        List<ExperienceBreakdown> captured = breakdownCaptor.getAllValues();
        assertThat(captured.get(0).rows()).containsExactly(
                new ExperienceBreakdown.Row("dimension-CORRECTNESS", new BigDecimal("130.40")),
                new ExperienceBreakdown.Row("dimension-STYLE", new BigDecimal("32.60")),
                new ExperienceBreakdown.Row("dimension-PERFORMANCE", new BigDecimal("0.00")));
        assertThat(captured.get(1).rows()).containsExactly(
                new ExperienceBreakdown.Row("dimension-CORRECTNESS", new BigDecimal("140.00")),
                new ExperienceBreakdown.Row("dimension-STYLE", new BigDecimal("35.00")),
                new ExperienceBreakdown.Row("dimension-PERFORMANCE", new BigDecimal("0.00")));
    }

    @Test
    @DisplayName("Records source mismatch when only required_minimums_met differs and emits WARN with differences")
    void recordsMismatchWhenOnlyMinimumsDifferAndLogsWarn() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("80.00"),
                        new BigDecimal("48.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("80.00"),
                        new BigDecimal("32.00"), new BigDecimal("50"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Minimums mismatch only", "prof-1", FIXED_INSTANT, false,
                criteria, Boolean.FALSE, null);

        Logger logger = (Logger) LoggerFactory.getLogger(AttemptGradeRectification.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(rectificationWithRealCalculator().apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
        } finally {
            logger.detachAppender(appender);
        }

        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.isSourceMismatch()).isTrue();
        assertThat(stored.getSourceQuality()).isNull();
        assertThat(stored.getQuality()).isEqualByComparingTo("80.00");
        assertThat(stored.getSourceMinimumsMet()).isFalse();
        assertThat(stored.getRequiredMinimumsMet()).isTrue();
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        verify(mismatchCounter).increment();

        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("GRADE_RECTIFICATION_SOURCE_MISMATCH")
                    .contains("attemptId=" + attemptId)
                    .contains("revision=2")
                    .contains("sourceMinimumsMet=false")
                    .contains("calculatedMinimumsMet=true");
        });
    }

    @Test
    @DisplayName("Applies dimension mismatch with WARN/metric and ignores non-null minimums on dimension revision")
    void appliesDimensionMismatchAndIgnoresDimensionMinimumsFlag() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.TRUE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("30.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(35)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("30.00"));
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> dimensions = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("80"), new BigDecimal("80"), new BigDecimal("49.00"),
                        new BigDecimal("39.20"), null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "STYLE", "Style",
                        new BigDecimal("20"), new BigDecimal("20"), new BigDecimal("100.00"),
                        new BigDecimal("0.00"), null, null, false, Boolean.TRUE, CriterionSource.DETERMINISTIC));
        UUID eventId = UUID.randomUUID();
        // Source claims 59.20 (uncapped) and required_minimums_met=false, but dimensions have no minimums veto.
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("30.00"), new BigDecimal("59.20"),
                UUID.randomUUID().toString(), "Dimension mismatch", "prof-1", FIXED_INSTANT, false,
                dimensions, Boolean.FALSE, null);

        Logger logger = (Logger) LoggerFactory.getLogger(AttemptGradeRectification.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        AttemptGradeRectification realService = rectificationWithRealCalculator();
        try {
            assertThat(realService.apply(eventId, fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
        } finally {
            logger.detachAppender(appender);
        }

        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.isSourceMismatch()).isTrue();
        assertThat(stored.getSourceQuality()).isEqualByComparingTo("59.20");
        assertThat(stored.getQuality()).isEqualByComparingTo("39.20");
        assertThat(stored.getRequiredMinimumsMet()).isNull();
        assertThat(result.getScore()).isEqualByComparingTo("39");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        verify(mismatchCounter).increment();
        assertThat(appender.list).anySatisfy(event ->
                assertThat(event.getLevel()).isEqualTo(Level.WARN)
                        .satisfies(e -> assertThat(event.getFormattedMessage())
                                .contains("GRADE_RECTIFICATION_DIMENSION_MINIMUMS_IGNORED")));
        assertThat(appender.list).anySatisfy(event ->
                assertThat(event.getLevel()).isEqualTo(Level.WARN)
                        .satisfies(e -> assertThat(event.getFormattedMessage())
                                .contains("GRADE_RECTIFICATION_SOURCE_MISMATCH")
                                .contains("sourceQuality=59.20")
                                .contains("calculatedQuality=39.20")));

        // Replay of the same event with required_minimums_met=false normalizes consistently and stays APPLIED.
        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));
        assertThat(realService.apply(eventId, fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        verify(conflicts, never()).save(any());
    }

    @Test
    @DisplayName("Waiver allows passing when a criterion fails its minimum in the revision")
    void waiverAllowsPassingWhenCriterionFailsMinimum() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("100.00"),
                        new BigDecimal("60.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("40.00"),
                        new BigDecimal("16.00"), new BigDecimal("60"), Boolean.FALSE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact waivedFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("76.00"),
                UUID.randomUUID().toString(), "Waived minimum", "prof-1", FIXED_INSTANT, true,
                criteria, Boolean.FALSE, null);

        assertThat(rectificationWithRealCalculator().apply(UUID.randomUUID(), waivedFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(storedRevisions.get(0).getRequiredMinimumsMet()).isFalse();
        assertThat(storedRevisions.get(0).isMinimumsWaived()).isTrue();
        assertThat(result.getScore()).isEqualByComparingTo("76");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("50.00");
        assertThat(attempt.getExperience()).isEqualTo(190);
    }

    @Test
    @DisplayName("Out-of-order rev3 with criteria changing minimums and shares applies after rev2 with different criteria")
    void outOfOrderCriteriaRevisionsWithDifferentMinimumsAndSharesApplyInChain() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .status(AcademicResultStatus.FAILED)
                .build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        AttemptGradeRectification realService = rectificationWithRealCalculator();

        // Revision 3 arrives first: passes minimums, quality 80.00, shares 45/35.
        List<RectifiedCriterion> rev3Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("90.00"),
                        new BigDecimal("45.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("70.00"),
                        new BigDecimal("35.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact rev3Fact = new GradeRectificationFact(
                attemptId, 3, new BigDecimal("65.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Rev 3 criteria", "prof-1", FIXED_INSTANT, false,
                rev3Criteria, Boolean.TRUE, null);
        assertThat(realService.apply(UUID.randomUUID(), rev3Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.PENDING);

        // Revision 2 arrives: fails minimum on c1 (50 < 60), quality 65.00, shares 25/40.
        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("50.00"),
                        new BigDecimal("25.00"), new BigDecimal("60"), Boolean.FALSE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("50"), new BigDecimal("50"), new BigDecimal("80.00"),
                        new BigDecimal("40.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        GradeRectificationFact rev2Fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("65.00"),
                UUID.randomUUID().toString(), "Rev 2 criteria", "prof-1", FIXED_INSTANT, false,
                rev2Criteria, Boolean.FALSE, null);

        assertThat(realService.apply(UUID.randomUUID(), rev2Fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(storedRevisions).extracting(AttemptGradeRevisionEntity::getApplicationStatus)
                .containsExactly(AttemptGradeRectification.APPLIED, AttemptGradeRectification.APPLIED);
        assertThat(result.getScore()).isEqualByComparingTo("80");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getExperience()).isEqualTo(200);

        ArgumentCaptor<ExperienceBreakdown> breakdownCaptor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns, times(2)).replace(eq(attemptId), breakdownCaptor.capture());
        assertThat(breakdownCaptor.getAllValues().get(1).rows()).containsExactly(
                new ExperienceBreakdown.Row("criterion-c1", new BigDecimal("112.50")),
                new ExperienceBreakdown.Row("criterion-c2", new BigDecimal("87.50")));
    }

    @Test
    @DisplayName("Empty criteria list from non-Kafka caller stores durable CONFLICT and never applies as global")
    void emptyCriteriaListInNonKafkaCallerStoresDurableConflictWithoutApplyingAsGlobal() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity result = completedResult(attemptId);
        stubPracticalRectification(attempt, result, versionId, challengeId);

        GradeRectificationFact emptyCriteria = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("85.00"),
                UUID.randomUUID().toString(), "Empty list", "prof-1", FIXED_INSTANT, false,
                List.of(), null, null);

        assertThat(service.apply(UUID.randomUUID(), emptyCriteria, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(storedRevisions).singleElement().satisfies(saved -> {
            assertThat(saved.getApplicationStatus()).isEqualTo(AttemptGradeRectification.CONFLICT);
            assertThat(saved.getConflictReason()).isEqualTo("invalid-criteria: criteria must not be empty");
        });
        verify(calculator, never()).calculate(any(), any(), any(), any(), any());
        verify(results, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Mixed CRITERION and DIMENSION kinds from non-Kafka caller store durable CONFLICT")
    void mixedKindsInNonKafkaCallerStoresDurableConflict() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity result = completedResult(attemptId);
        stubPracticalRectification(attempt, result, versionId, challengeId);

        List<RectifiedCriterion> mixed = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("50"), null, new BigDecimal("80"), new BigDecimal("40"),
                        null, null, false, null, CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.DIMENSION, "CORRECTNESS", "Correctness",
                        new BigDecimal("50"), null, new BigDecimal("80"), new BigDecimal("40"),
                        null, null, false, Boolean.FALSE, CriterionSource.DETERMINISTIC));
        GradeRectificationFact mixedFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Mixed kinds", "prof-1", FIXED_INSTANT, false,
                mixed, null, null);

        assertThat(service.apply(UUID.randomUUID(), mixedFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(storedRevisions).singleElement().satisfies(saved ->
                assertThat(saved.getConflictReason()).isEqualTo("invalid-criteria: mixed kinds"));
    }

    @Test
    @DisplayName("required_minimums_met without criteria is ignored with WARN and preserves replay")
    void minimumsFlagWithoutCriteriaIsIgnoredWithWarn() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("50.00")).status(AcademicResultStatus.FAILED).build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC).approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        UUID eventId = UUID.randomUUID();
        GradeRectificationFact globalWithFlag = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Global with stray flag", "prof-1", FIXED_INSTANT, false,
                null, Boolean.TRUE, null);

        Logger logger = (Logger) LoggerFactory.getLogger(AttemptGradeRectification.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        AttemptGradeRectification realService = rectificationWithRealCalculator();
        try {
            assertThat(realService.apply(eventId, globalWithFlag, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.APPLIED);
        } finally {
            logger.detachAppender(appender);
        }

        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.getRequiredMinimumsMet()).isNull();
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("GRADE_RECTIFICATION_MINIMUMS_WITHOUT_CRITERIA_IGNORED");
        });

        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));
        assertThat(realService.apply(eventId, globalWithFlag, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        verify(conflicts, never()).save(any());
    }

    @Test
    @DisplayName("Criteria with absent required_minimums_met overrides verdict without mismatch and replays cleanly")
    void criteriaWithNullMinimumsFlagOverridesVerdictWithoutMismatchAndReplaysIdempotently() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.FALSE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("50.00")).status(AcademicResultStatus.FAILED).build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC).approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("60"), new BigDecimal("60"), new BigDecimal("80.00"),
                        new BigDecimal("48.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC),
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c2", "Tests",
                        new BigDecimal("40"), new BigDecimal("40"), new BigDecimal("80.00"),
                        new BigDecimal("32.00"), new BigDecimal("50"), Boolean.TRUE, false, null,
                        CriterionSource.DETERMINISTIC));
        UUID eventId = UUID.randomUUID();
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Missing minimums flag", "prof-1", FIXED_INSTANT, false,
                criteria, null, null);

        AttemptGradeRectification realService = rectificationWithRealCalculator();
        assertThat(realService.apply(eventId, fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);

        AttemptGradeRevisionEntity stored = storedRevisions.get(0);
        assertThat(stored.isSourceMismatch()).isFalse();
        assertThat(stored.getRequiredMinimumsMet()).isNull();
        assertThat(stored.getSourceMinimumsMet()).isNull();
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        verify(mismatchCounter, never()).increment();

        when(revisions.findBySourceEventId(eventId)).thenReturn(Optional.of(stored));
        assertThat(realService.apply(eventId, fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        verify(conflicts, never()).save(any());
    }

    @Test
    @DisplayName("Criteria without minimums inherits prior minimums override and never inherits waiver")
    void criteriaWithoutMinimumsInheritsPriorOverrideAndWaiverIsNeverInherited() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setRequiredMinimumsMet(Boolean.TRUE);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("50.00")).status(AcademicResultStatus.FAILED).build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC).approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        AttemptGradeRectification realService = rectificationWithRealCalculator();

        // Rev 2: criteria with minimums failing, but waived=true -> PASSED.
        List<RectifiedCriterion> rev2Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("70.00"),
                        new BigDecimal("70.00"), new BigDecimal("80"), Boolean.FALSE, false, null,
                        CriterionSource.NON_DETERMINISTIC));
        GradeRectificationFact rev2 = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("70.00"),
                UUID.randomUUID().toString(), "Waived rev2", "prof-1", FIXED_INSTANT, true,
                rev2Criteria, Boolean.FALSE, null);
        assertThat(realService.apply(UUID.randomUUID(), rev2, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);

        // Rev 3: criteria WITHOUT minimums and waived=false -> inherits rev2's FALSE override, not waiver -> FAILED.
        List<RectifiedCriterion> rev3Criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("75.00"),
                        new BigDecimal("75.00"), null, null, false, null, CriterionSource.NON_DETERMINISTIC));
        GradeRectificationFact rev3 = new GradeRectificationFact(
                attemptId, 3, new BigDecimal("70.00"), new BigDecimal("75.00"),
                UUID.randomUUID().toString(), "No minimums rev3", "prof-1", FIXED_INSTANT, false,
                rev3Criteria, null, null);
        assertThat(realService.apply(UUID.randomUUID(), rev3, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
    }

    @Test
    @DisplayName("Mismatched revision that fails reproduces as CONFLICT does not emit mismatch metric or WARN")
    void mismatchedConflictDoesNotEmitSourceMismatchMetricOrWarn() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        attempt.setIsMandatory(Boolean.FALSE);
        attempt.setCategory(ChallengeCategory.NORMAL);
        attempt.setCoins(BigDecimal.ZERO.setScale(2));
        attempt.setExperience(0);
        attempt.setRewardParametersSnapshot("{\"coins\": 50}");
        // Stored score 99.00 will not reproduce firstGrade 50.00.
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId)
                .score(new BigDecimal("99.00")).status(AcademicResultStatus.PASSED).build();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC).approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("50.00"));
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
        when(snapshots.decode(any())).thenReturn(sampleSnapshot());
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of());
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("80.00"),
                        new BigDecimal("80.00"), new BigDecimal("60"), Boolean.TRUE, false, null,
                        CriterionSource.NON_DETERMINISTIC));
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("50.00"), new BigDecimal("90.00"),
                UUID.randomUUID().toString(), "Mismatched conflict", "prof-1", FIXED_INSTANT, false,
                criteria, Boolean.FALSE, null);

        Logger logger = (Logger) LoggerFactory.getLogger(AttemptGradeRectification.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(rectificationWithRealCalculator().apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL))
                    .isEqualTo(AttemptGradeRectification.CONFLICT);
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(storedRevisions.get(0).getConflictReason()).isEqualTo("historical-inputs-do-not-reproduce-result");
        verify(mismatchCounter, never()).increment();
        assertThat(appender.list).noneMatch(e -> e.getFormattedMessage().contains("GRADE_RECTIFICATION_SOURCE_MISMATCH"));
        assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                && e.getFormattedMessage().contains("GRADE_RECTIFICATION_CONFLICT"));
    }

    @Test
    @DisplayName("Expired partial revision emits source_mismatch telemetry only when APPLIED, not when CONFLICT")
    void partialExpiredRevisionEmitsSourceMismatchOnlyWhenApplied() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = expiredAttempt(attemptId, challengeId, versionId, ClosureReason.EXPIRED);
        AttemptResultEntity result = partialResult(attemptId, "70.00");
        Counter mismatchCounter = mock(Counter.class);
        when(meters.counter(AttemptGradeRectification.SOURCE_MISMATCH_METRIC)).thenReturn(mismatchCounter);
        stubPracticalRectification(attempt, result, versionId, challengeId);

        List<RectifiedCriterion> criteria = List.of(
                new RectifiedCriterion(RectifiedCriterion.Kind.CRITERION, "c1", "Logic",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("80.00"),
                        new BigDecimal("80.00"), null, null, false, null, CriterionSource.NON_DETERMINISTIC));
        GradeRectificationFact appliedFact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("85.00"),
                UUID.randomUUID().toString(), "Partial mismatch", "prof-1", FIXED_INSTANT, false,
                criteria, null, null);

        assertThat(rectificationWithRealCalculator().apply(UUID.randomUUID(), appliedFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.APPLIED);
        assertThat(result.getScore()).isEqualByComparingTo("80.00");
        verify(mismatchCounter, times(1)).increment();

        // Now a second partial attempt whose stored partial score does not reproduce firstGrade -> CONFLICT, no metric.
        storedRevisions.clear();
        UUID conflictAttemptId = UUID.randomUUID();
        AttemptEntity conflictAttempt = expiredAttempt(conflictAttemptId, challengeId, versionId, ClosureReason.EXPIRED);
        AttemptResultEntity conflictResult = partialResult(conflictAttemptId, "55.00");
        stubPracticalRectification(conflictAttempt, conflictResult, versionId, challengeId);
        GradeRectificationFact conflictFact = new GradeRectificationFact(
                conflictAttemptId, 2, new BigDecimal("70.00"), new BigDecimal("85.00"),
                UUID.randomUUID().toString(), "Partial conflict", "prof-1", FIXED_INSTANT, false,
                criteria, null, null);

        assertThat(rectificationWithRealCalculator().apply(UUID.randomUUID(), conflictFact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        verify(mismatchCounter, times(1)).increment();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "null", value = {
            "negative weight, -1, null, 80, 0, null, weight out of range",
            "weight above 100, 101, null, 80, 0, null, weight out of range",
            "negative effective_weight, 50, -0.01, 80, 0, null, effective_weight out of range",
            "effective_weight above 100, 50, 100.01, 80, 0, null, effective_weight out of range",
            "negative contribution, 50, null, 80, -0.5, null, contribution must be non-negative",
            "negative minimum, 50, null, 80, 40, -1, minimum out of range",
            "minimum above 100, 50, null, 80, 40, 101, minimum out of range"
    })
    @DisplayName("Out-of-range criterion numbers from non-Kafka caller store durable CONFLICT")
    void outOfRangeCriteriaFromNonKafkaCallerStoresDurableConflict(String label, String weight,
            String effectiveWeight, String score, String contribution, String minimum, String expectedReason) {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        AttemptEntity attempt = completedAttempt(attemptId, challengeId, versionId);
        AttemptResultEntity result = completedResult(attemptId);
        stubPracticalRectification(attempt, result, versionId, challengeId);

        RectifiedCriterion invalidCriterion = new RectifiedCriterion(
                RectifiedCriterion.Kind.CRITERION, "c1", label,
                new BigDecimal(weight),
                effectiveWeight == null ? null : new BigDecimal(effectiveWeight),
                new BigDecimal(score),
                new BigDecimal(contribution),
                minimum == null ? null : new BigDecimal(minimum),
                null, false, null, CriterionSource.NON_DETERMINISTIC);
        GradeRectificationFact fact = new GradeRectificationFact(
                attemptId, 2, new BigDecimal("70.00"), new BigDecimal("80.00"),
                UUID.randomUUID().toString(), "Out of range", "prof-1", FIXED_INSTANT, false,
                List.of(invalidCriterion), null, null);

        assertThat(service.apply(UUID.randomUUID(), fact, ChallengeType.PRACTICAL))
                .isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(storedRevisions).singleElement().satisfies(saved -> {
            assertThat(saved.getApplicationStatus()).isEqualTo(AttemptGradeRectification.CONFLICT);
            assertThat(saved.getConflictReason()).startsWith("invalid-criteria: ").contains(expectedReason);
        });
        verify(results, never()).saveAndFlush(any());
    }

    private void stubPracticalRectification(
            AttemptEntity attempt, AttemptResultEntity result, UUID versionId, UUID challengeId) {
        UUID attemptId = attempt.getId();
        ChallengeVersionEntity versionEntity = ChallengeVersionEntity.builder()
                .gradingMode(GradingMode.AUTOMATIC)
                .build();
        PracticalAttemptEventReceiptEntity firstGrade = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, AttemptFactTransitions.CORRECTED,
                true, null, new BigDecimal("70.00"));
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.PRACTICAL)).thenReturn(true);
        when(revisions.findBySourceEventId(any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceRevision(any(), any(), any())).thenReturn(Optional.empty());
        when(revisions.findByAttemptIdAndSourceAndSourceAuditId(any(), any(), any())).thenReturn(Optional.empty());
        when(results.findByAttemptId(attemptId)).thenReturn(Optional.of(result));
        when(versions.findById(versionId)).thenReturn(Optional.of(versionEntity));
        when(receipts.findByAttemptIdAndProcessed(attemptId, true)).thenReturn(List.of(firstGrade));
    }

    private static AttemptEntity expiredAttempt(
            UUID attemptId, UUID challengeId, UUID versionId, ClosureReason reason) {
        return AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .status(AttemptStatus.FAILED)
                .closureReason(reason.name())
                .build();
    }

    private static AttemptResultEntity partialResult(UUID attemptId, String score) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal(score))
                .status(AcademicResultStatus.FAILED)
                .build();
    }

    private static GradeRectificationFact validFact(
            UUID attemptId, int revision, String prevQuality, String quality) {
        return new GradeRectificationFact(
                attemptId, revision, new BigDecimal(prevQuality), new BigDecimal(quality),
                UUID.randomUUID().toString(), "Legitimate test reason", "actor-test", FIXED_INSTANT, false,
                null, null, null);
    }

    private static AttemptEntity completedAttempt(UUID attemptId, UUID challengeId, UUID versionId) {
        return AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .status(AttemptStatus.COMPLETED)
                .coins(new BigDecimal("10.00"))
                .experience(100)
                .rewardParametersSnapshot("{\"coins\": 10}")
                .build();
    }

    private static AttemptResultEntity completedResult(UUID attemptId) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("70.00"))
                .status(AcademicResultStatus.PASSED)
                .build();
    }

    private static AttemptRewardParametersSnapshot sampleSnapshot() {
        return new AttemptRewardParametersSnapshot(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15, 20,
                Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
                Map.of("mandatory", 100, "optional", 50),
                3, 0L, null, null);
    }
}
