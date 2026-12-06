package ar.edu.utn.frc.tup.p4.attempts.service;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import org.mockito.InOrder;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

/** Unit tests for AttemptCompletionService verifying reward calculation with item effects and LLM complexity. */
class AttemptCompletionServiceTest {

    private AttemptRepository attemptRepository;
    private AttemptResultRepository resultRepository;
    private ChallengeVersionRepository versionRepository;
    private ChallengeRepository challengeRepository;
    private AttemptClosureOutbox closureOutbox;
    private ProgressProjectionService progressService;
    private RewardSnapshotReader snapshotReader;
    private AttemptRewardFinalizer aiFinalizer;
    private PracticalAttemptEventReceiptRepository receiptRepository;
    private AttemptExperienceBreakdownStore experienceBreakdowns;
    private StreakService streakService;
    private AttemptCompletionService completionService;

    private static final String IDEMPOTENCY_KEY = "idem-key-123";
    private static final AttemptRewardParametersSnapshot SNAPSHOT = new AttemptRewardParametersSnapshot(
            Map.of("easy", 100, "medium", 250, "hard", 500),
            Map.of("low", 10, "medium", 20, "high", 30),
            15, 20,
            Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1,
                    "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
            Map.of("mandatory", 100, "optional", 50),
            3, 0L, null, null);

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptRepository.class);
        resultRepository = mock(AttemptResultRepository.class);
        versionRepository = mock(ChallengeVersionRepository.class);
        challengeRepository = mock(ChallengeRepository.class);
        closureOutbox = mock(AttemptClosureOutbox.class);
        progressService = mock(ProgressProjectionService.class);
        snapshotReader = mock(RewardSnapshotReader.class);
        aiFinalizer = mock(AttemptRewardFinalizer.class);
        streakService = mock(StreakService.class);
        when(streakService.evaluateAndClaim(any(), any())).thenReturn(StreakRewards.none());
        receiptRepository = mock(PracticalAttemptEventReceiptRepository.class);
        experienceBreakdowns = mock(AttemptExperienceBreakdownStore.class);

        when(snapshotReader.decode(any())).thenReturn(SNAPSHOT);
        when(resultRepository.findFirstByAttemptId(any())).thenReturn(Optional.empty());
        // Default AI resolution: no announcement, so each test keeps using its callback score.
        when(aiFinalizer.resolveAiInput(any(), any())).thenAnswer(invocation -> new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.UNANNOUNCED, invocation.getArgument(1)));

        completionService = new AttemptCompletionService(
                attemptRepository,
                resultRepository,
                versionRepository,
                challengeRepository,
                closureOutbox,
                progressService,
                new AttemptOutcomeCalculator(new AttemptRewardRules()),
                snapshotReader,
                aiFinalizer,
                receiptRepository,
                experienceBreakdowns,
                Clock.systemUTC(),
                streakService,
                new AttemptAiWaitProperties()
        ,
                new AttemptRewardEligibility(attemptRepository, mock(StreakScopeLock.class)));
    }

    @Test
    void completesNormalAttemptApplyingItemEffectsToCoinsAndExperience() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects("BOOST_COINS,BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_COINS,BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(250)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        // Base coins 50 doubled -> 100.00
        assertThat(attempt.getCoins()).isEqualByComparingTo("100.00");
        // The XP item cannot reach the 250 maximum without a perfect grade.
        assertThat(attempt.getExperience()).isEqualTo(249);

        verify(attemptRepository).save(attempt);
        verify(resultRepository).saveAndFlush(any(AttemptResultEntity.class));
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        verify(closureOutbox, never()).recordStatusChange(any(), any());
    }

    @Test
    void recordsTheExperienceBreakdownWithTheAwardedTotal() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        when(experienceBreakdowns.sharesOf(attemptId)).thenReturn(List.of(
                new ExperienceBreakdown.CriterionShare("correctness", new BigDecimal("60")),
                new ExperienceBreakdown.CriterionShare("style", new BigDecimal("40"))));

        completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        ArgumentCaptor<ExperienceBreakdown> captor = ArgumentCaptor.forClass(ExperienceBreakdown.class);
        verify(experienceBreakdowns).replace(eq(attemptId), captor.capture());
        ExperienceBreakdown breakdown = captor.getValue();
        // Golden: 250 * 80% = 200 XP, split 60/40 over the rubric and never boosted by the coin default.
        assertThat(attempt.getExperience()).isEqualTo(200);
        assertThat(breakdown.total()).isEqualTo(200);
        assertThat(breakdown.rows()).extracting(ExperienceBreakdown.Row::rowId)
                .containsExactly("criterion-correctness", "criterion-style");
        assertThat(breakdown.rows()).extracting(ExperienceBreakdown.Row::xpAwarded)
                .containsExactly(new BigDecimal("120.00"), new BigDecimal("80.00"));
        assertThat(breakdown.modifiers()).isEmpty();
        BigDecimal rows = breakdown.rows().stream()
                .map(ExperienceBreakdown.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(rows).isEqualByComparingTo(BigDecimal.valueOf(breakdown.total()));
    }

    @Test
    void completesLlmAttemptApplyingComplexityAndItemEffects() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.LLM)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects("BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.BASIC)
                .mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now(),
                null,
                null,
                null,
                "high"
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        // High complexity = 30 XP maximum, 80% grade -> 24, then BOOST_XP (1.50) -> 36 XP
        assertThat(attempt.getExperience()).isEqualTo(29);
        assertThat(attempt.getCorrectionComplexity()).isEqualTo("high");
        // LLM grants XP only, never coins
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
    }

    @Test
    void completesAttemptWithAiAndCapWithoutQualityOrTimeDeltas() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .resolutionDurationSeconds(700L)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true)
                .xp(250)
                .timeLimitMinutes(20)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        // 250 * 95% * 1.20 exceeds the non-perfect cap of 249; time adds no adjustment.
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"),
                new BigDecimal("100"),
                IDEMPOTENCY_KEY,
                OffsetDateTime.now(),
                null,
                null,
                null,
                null
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(249);
        assertThat(attempt.getCorrectionAiUsageScore()).isEqualByComparingTo("100");
        AttemptOutcomeCalculator.Outcome reconstructed = new AttemptOutcomeCalculator(
                new AttemptRewardRules()).calculate(attempt, version, AcademicVersions.definition(version).settings(),
                SNAPSHOT, new AttemptOutcomeCalculator.RevisionInput(
                        request.score(), attempt.getCorrectionAiUsageScore(), 50, List.of()));
        assertThat(reconstructed.experience()).isEqualTo(attempt.getExperience());
    }

    @Test
    void completesLlmAttemptWithInferredComplexityWhenRequestHasNoComplexity() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.LLM)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects(null)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        // Difficulty ADVANCED -> infers HIGH complexity (30 XP)
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.ADVANCED)
                .mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        // 85% of the inferred HIGH maximum (30) -> 26 XP
        assertThat(attempt.getExperience()).isEqualTo(26);
    }

    @Test
    void failedAttemptProducesZeroCoinsAndZeroExperienceRegardlessOfItems() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects("BOOST_COINS,BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_COINS,BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        // Score 40 is below threshold 60 -> FAILED
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("40.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isZero();
    }

    @Test
    void reducesScoreWhenSubmittedPastDueDateUnderPenaltyPolicy() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 9, 10, 0);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .submittedAt(dueDate.plusHours(2))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .dueDate(dueDate)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY)
                .latePenaltyPercent(25)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        // Score 100 penalized by 25% -> 75, still above threshold 60 -> PASSED
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("100.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        assertThat(completionService.process(attemptId, request)).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        ArgumentCaptor<AttemptResultEntity> saved = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getScore()).isEqualByComparingTo("75");
        assertThat(saved.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        AttemptOutcomeCalculator.Outcome reconstructed = new AttemptOutcomeCalculator(
                new AttemptRewardRules()).calculate(attempt, version, AcademicVersions.definition(version).settings(),
                SNAPSHOT, new AttemptOutcomeCalculator.RevisionInput(new BigDecimal("100.00"), null, 50, List.of()));
        assertThat(reconstructed.effectiveScore()).isEqualByComparingTo(saved.getValue().getScore());
        assertThat(reconstructed.verdict()).isEqualTo(saved.getValue().getStatus());
        assertThat(reconstructed.coins()).isEqualByComparingTo(attempt.getCoins());
        assertThat(reconstructed.experience()).isEqualTo(attempt.getExperience());
    }

    @Test
    void keepsScoreWhenLateButPolicyAcceptsWithoutPenalty() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 9, 10, 0);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .submittedAt(dueDate.plusHours(2))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .dueDate(dueDate)
                .latePolicy(LatePolicy.ACCEPT)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        assertThat(completionService.process(attemptId, request)).isTrue();
        ArgumentCaptor<AttemptResultEntity> saved = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getScore()).isEqualByComparingTo("80");
    }

    @Test
    void keepsScoreWhenOnTimeUnderPenaltyPolicy() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 9, 10, 0);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .submittedAt(dueDate.minusHours(1))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .dueDate(dueDate)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY)
                .latePenaltyPercent(25)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        assertThat(completionService.process(attemptId, request)).isTrue();
        ArgumentCaptor<AttemptResultEntity> saved = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getScore()).isEqualByComparingTo("80");
    }

    @Test
    void duplicateCallbackWithSameIdempotencyKeyReturnsFalseWithoutReapplyingEffects() {
        UUID attemptId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId))
                .thenReturn(Optional.of(AttemptResultEntity.builder()
                        .attemptId(attemptId)
                        .idempotencyKey(IDEMPOTENCY_KEY)
                        .build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isFalse();
        verify(attemptRepository, never()).save(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(closureOutbox, never()).recordStatusChange(any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void callbackForAnAttemptAlreadyGradedUnderAnotherKeyIsAConflict() {
        UUID attemptId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId))
                .thenReturn(Optional.of(AttemptResultEntity.builder()
                        .attemptId(attemptId)
                        .idempotencyKey("manual-grade-" + attemptId)
                        .build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        assertThatThrownBy(() -> completionService.process(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("already has a registered result");
        verify(attemptRepository, never()).save(any());
        verify(resultRepository, never()).save(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void recoveryAttemptWithItemsYieldsZeroCoinsZeroExperienceAndCompletes() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.RECOVERY)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects("BOOST_COINS,BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_COINS,BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.BASIC)
                .mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"),
                null,
                IDEMPOTENCY_KEY,
                OffsetDateTime.now()
        );

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isZero();
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    // G09-HU40 tests

    @Test
    void unconfiguredVersionBehavesLikeAutomaticGradingWithDefaultOptions() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        // No gradingMode, scoreRounding, or thresholdInclusive set â†’ all nulls â†’ defaults
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    /** An IDE tutorial attempt whose callback says FAILED, on a challenge that would otherwise wait for a person and for AI. */
    private AttemptEntity tutorialAttempt(UUID attemptId, UUID challengeId, UUID versionId, boolean suppressed) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .rewardsSuppressed(suppressed).tutorEnabled(true).build();
    }

    @Test
    void aFailedCallbackOfTheIdeTutorialStillClosesPassedWithoutManualGradingNorAiWait() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        // Not suppressed on purpose: the closing must not depend on how the attempt was opened.
        AttemptEntity attempt = tutorialAttempt(attemptId, challengeId, versionId, false);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(false).gradingMode(GradingMode.MANUAL).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL)
                .ideTutorial(true).build()));
        // an announced AI evaluation that has not finished: any other challenge would wait for it
        when(aiFinalizer.resolveAiInput(any(), any())).thenReturn(
                new AttemptRewardFinalizer.AiInput(AttemptRewardFinalizer.AiInputState.PENDING, null));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("0.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        assertThat(applied).isTrue();
        ArgumentCaptor<AttemptResultEntity> stored = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(stored.capture());
        assertThat(stored.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        // closed, not waiting for a manual grade and not deferred by the AI wait
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        // and with nothing to collect
        assertThat(attempt.isRewardsSuppressed()).isTrue();
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isZero();
    }

    @Test
    void aPassedCallbackOfTheIdeTutorialAlsoEarnsNothing() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = tutorialAttempt(attemptId, challengeId, versionId, false);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId).approvalThreshold(0)
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(false).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL)
                .ideTutorial(true).build()));

        completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("100.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(attempt.getExperience()).isZero();
    }

    @Test
    void manualGradingModeSetsPendingManualAndSkipsClosure() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .gradingMode(GradingMode.MANUAL).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("75.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
        verify(progressService, never()).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    void mixedGradingModeSetsPendingManualAndSkipsClosure() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .gradingMode(GradingMode.MIXED).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        verify(resultRepository).saveAndFlush(any(AttemptResultEntity.class));
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void scoreRoundingDownAppliedBeforeVerdict() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .scoreRounding(ScoreRounding.DOWN).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("60.99"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        completionService.process(attemptId, request);

        verify(resultRepository).saveAndFlush(
                org.mockito.ArgumentMatchers.argThat(r ->
                        new BigDecimal("60").compareTo(r.getScore()) == 0
                                && r.getStatus() == AcademicResultStatus.PASSED));
    }

    @Test
    void exactThresholdPassesEvenWhenThePinnedVersionStoredFalse() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .thresholdInclusive(false).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("60.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        completionService.process(attemptId, request);

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("50.00");
    }

    // G09-HU42 tests

    @Test
    void completesAttemptWithConfiguredCoinsInVersion() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .coins(200)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("200.00");
    }

    @Test
    void completesAttemptWithZeroCoinsConfiguredInVersion() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .coins(0)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getCoins()).isEqualByComparingTo("0.00");
    }

    @Test
    void flatAttemptUsesDifficultyInsteadOfConfiguredXp() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(375)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(200);
    }

    @Test
    void completesAttemptApplyingXpAndItemEffects() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .itemEffects("BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        // FLAT uses the difficulty maximum, even with configured XP and an XP item.
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(375)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(249);
    }

    /**
     * Verifies that a theoretical challenge with MANUAL grading mode skips PENDING_MANUAL
     * and completes the attempt, calculating rewards and triggering the closure event.
     */
    @Test
    void theoreticalChallengeWithManualGradingModeCompletesAndTriggersClosure() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .gradingMode(GradingMode.MANUAL).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.THEORETICAL).build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("75.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(resultRepository).saveAndFlush(any(AttemptResultEntity.class));
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        verify(progressService).updateOnAttemptClosed(any(), any(), any(), any());
    }

    /**
     * Verifies that a theoretical challenge with MIXED grading mode skips PENDING_MANUAL
     * and completes the attempt, calculating rewards and triggering the closure event.
     */
    @Test
    void theoreticalChallengeWithMixedGradingModeCompletesAndTriggersClosure() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .gradingMode(GradingMode.MIXED).build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.THEORETICAL).build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        verify(resultRepository).saveAndFlush(any(AttemptResultEntity.class));
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
        verify(progressService).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    void completesAttemptWithQualityVariationDisabledInVersionSettings() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(250)
                .timeLimitMinutes(20)
                .qualityVariationEnabled(false)
                .aiAdjustmentEnabled(true)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"), new BigDecimal("100"), IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(249);
    }

    @Test
    void completesAttemptWithAiAdjustmentDisabledInVersionSettings() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(250)
                .timeLimitMinutes(20)
                .qualityVariationEnabled(true)
                .aiAdjustmentEnabled(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"), new BigDecimal("100"), IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(238);
    }

    @Test
    void completesAttemptWithBothVariationsDisabledInVersionSettings() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .timeLimitMinutes(20)
                .xp(375)
                .qualityVariationEnabled(false)
                .aiAdjustmentEnabled(false)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"), new BigDecimal("100"), IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(238);
    }

    @Test
    void completesAttemptWithNullSwitchesDefaultingToEnabled() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .resolutionDurationSeconds(700L)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(250)
                .timeLimitMinutes(20)
                .qualityVariationEnabled(null)
                .aiAdjustmentEnabled(null)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("95.00"), new BigDecimal("100"), IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(249);
    }

    @Test
    void defersRewardWhileAiEvaluationIsAnnouncedButPending() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .build();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(aiFinalizer.resolveAiInput(attemptId, null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(resultRepository).saveAndFlush(any(AttemptResultEntity.class));
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void maxProportionalPracticalWaitsForAnnouncedAi() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(100)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(aiFinalizer.resolveAiInput(attemptId, null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getAiEvaluationPending()).isTrue();
        assertThat(attempt.getExperience()).isNull();
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void maxProportionalPracticalMapsRubricPercentageToChallengeScaleBeforeVerdictAndPersistence() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(600)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(1000)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(challengeId).type(ChallengeType.PRACTICAL).build()));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(result.capture());
        assertThat(applied).isTrue();
        assertThat(result.getValue().getScore()).isEqualByComparingTo("800.00");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getExperience()).isEqualTo(160);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), eq(result.getValue()));
    }

    @Test
    void maxProportionalPracticalPersistsAndRewardsTheLatePenalizedChallengeScore() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime dueDate = LocalDateTime.of(2026, 10, 20, 12, 0);
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .submittedAt(dueDate.plusHours(2))
                .rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(600)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(1000)
                .dueDate(dueDate)
                .latePolicy(LatePolicy.ACCEPT_WITH_PENALTY)
                .latePenaltyPercent(25)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(challengeId).type(ChallengeType.PRACTICAL).build()));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("100.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(result.capture());
        assertThat(applied).isTrue();
        assertThat(result.getValue().getScore()).isEqualByComparingTo("750");
        assertThat(result.getValue().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(attempt.getExperience()).isEqualTo(150);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), eq(result.getValue()));
    }

    @ParameterizedTest
    @CsvSource({"THEORETICAL", "PRACTICAL"})
    void flatClosureRejectsAFalsePositiveOnASmallChallengeScale(ChallengeType type) {
        Closed closed = closeFlatAttempt(type, 10, 6, "50.00");

        assertThat(closed.result().getScore()).isEqualByComparingTo("5");
        assertThat(closed.result().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(closed.attempt().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.attempt().getCoins()).isEqualByComparingTo("0");
        assertThat(closed.attempt().getExperience()).isZero();
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), eq(closed.result()));
    }

    @ParameterizedTest
    @CsvSource({"THEORETICAL", "PRACTICAL"})
    void flatClosureNormalizesALargeChallengeScaleBeforeTheVerdict(ChallengeType type) {
        Closed closed = closeFlatAttempt(type, 200, 60, "40.00");

        assertThat(closed.result().getScore()).isEqualByComparingTo("80");
        assertThat(closed.result().getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(closed.attempt().getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(closed.attempt().getCoins()).isEqualByComparingTo("50");
        assertThat(closed.attempt().getExperience()).isPositive();
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), eq(closed.result()));
    }

    private Closed closeFlatAttempt(ChallengeType type, int maxScore, int approvalThreshold, String sourceScore) {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(approvalThreshold)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200)
                .maxScore(maxScore)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(challengeId).type(type).build()));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal(sourceScore), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        ArgumentCaptor<AttemptResultEntity> result = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(result.capture());
        assertThat(applied).isTrue();
        return new Closed(attempt, result.getValue());
    }

    private record Closed(AttemptEntity attempt, AttemptResultEntity result) {
    }

    @Test
    void maxProportionalPracticalUsesTheRoundedEffectiveScore() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xp(200)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(100)
                .scoreRounding(ScoreRounding.DOWN)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.90"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getExperience()).isEqualTo(160);
    }

    @Test
    void maxProportionalInvalidConfigurationFailsBeforeCompletionAndOutbox() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .maxScore(100)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        assertThatThrownBy(() -> completionService.process(attemptId, request))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("MAX_PROPORTIONAL requires a non-negative configured xp");

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getExperience()).isNull();
        verify(attemptRepository, never()).save(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
        verify(progressService, never()).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    void usesTerminalAiScoreWhenAlreadyStored() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .xp(250)
                .build();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .type(ChallengeType.PRACTICAL)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(aiFinalizer.resolveAiInput(attemptId, null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.TERMINAL_SCORE, new BigDecimal("100")));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(attempt.getAiEvaluationPending()).isFalse();
        // 250 * 80% * 1.20 = 240.
        assertThat(attempt.getExperience()).isEqualTo(240);
        verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void aMissingPinnedVersionRefusesToApplyTheCorrection() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.empty());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        assertThatThrownBy(() -> completionService.process(attemptId, request))
                .isInstanceOf(ChallengeVersionUnavailableException.class);

        verify(attemptRepository, never()).save(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void aMissingChallengeRefusesToBuildTheClosurePayload() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED)
                .category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(60)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(false)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.empty());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        assertThatThrownBy(() -> completionService.process(attemptId, request))
                .isInstanceOf(ChallengeNotFoundException.class);

        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void deferIfAwaitingFinalizationSavesReceiptWhenAttemptIsStarted() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(java.util.List.of());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        org.assertj.core.api.Assertions.assertThat(deferred).isTrue();
        ArgumentCaptor<PracticalAttemptEventReceiptEntity> captor =
                ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
        verify(receiptRepository).save(captor.capture());
        PracticalAttemptEventReceiptEntity receipt = captor.getValue();
        org.assertj.core.api.Assertions.assertThat(receipt.getAttemptId()).isEqualTo(attemptId);
        org.assertj.core.api.Assertions.assertThat(receipt.getEventType()).isEqualTo("CORRECTED");
        org.assertj.core.api.Assertions.assertThat(receipt.isProcessed()).isFalse();
        org.assertj.core.api.Assertions.assertThat(receipt.getCorrectionStatus()).isEqualTo("COMPLETED");
        org.assertj.core.api.Assertions.assertThat(receipt.getQuality()).isEqualTo(new BigDecimal("85.00"));
    }

    @Test
    void deferIfAwaitingFinalizationSavesReceiptWhenAttemptIsProvisioning() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.PROVISIONING)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(java.util.List.of());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("90.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        org.assertj.core.api.Assertions.assertThat(deferred).isTrue();
        verify(receiptRepository).save(any(PracticalAttemptEventReceiptEntity.class));
    }

    @Test
    void deferIfAwaitingFinalizationReturnsTrueOnIdempotentDuplicateReceipt() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        PracticalAttemptEventReceiptEntity existing = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, "CORRECTED", false, "COMPLETED", new BigDecimal("85.00"));

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(java.util.List.of(existing));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        org.assertj.core.api.Assertions.assertThat(deferred).isTrue();
        verify(receiptRepository, never()).save(any());
    }

    @Test
    void deferIfAwaitingFinalizationThrowsWhenPendingReceiptHasDifferentScore() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        PracticalAttemptEventReceiptEntity existing = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, "CORRECTED", false, "COMPLETED", new BigDecimal("85.00"));

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(java.util.List.of(existing));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("70.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        assertThatThrownBy(() -> completionService.deferIfAwaitingFinalization(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class)
                .hasMessageContaining("cannot supersede");
    }

    @Test
    void deferIfAwaitingFinalizationReturnsFalseWhenChallengeIsTheoretical() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.THEORETICAL).build()));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        org.assertj.core.api.Assertions.assertThat(deferred).isFalse();
        verify(receiptRepository, never()).save(any());
    }

    @Test
    void deferIfAwaitingFinalizationReturnsFalseWhenAttemptIsSubmitted() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        org.assertj.core.api.Assertions.assertThat(deferred).isFalse();
        verify(receiptRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeType.class, names = {"PRACTICAL", "THEORETICAL"})
    void deferIfAwaitingFinalizationDefersSubmittedPendingAttemptForEitherChallengeType(ChallengeType type) {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.SUBMITTED)
                .finalizationPending(true)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(type).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(List.of());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        assertThat(deferred).isTrue();
        ArgumentCaptor<PracticalAttemptEventReceiptEntity> captor =
                ArgumentCaptor.forClass(PracticalAttemptEventReceiptEntity.class);
        verify(receiptRepository).save(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo(AttemptCompletionService.CALLBACK_CORRECTED);
        assertThat(captor.getValue().isProcessed()).isFalse();
        assertThat(captor.getValue().getQuality()).isEqualByComparingTo("85.00");
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(resultRepository, never()).saveAndFlush(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @Test
    void deferIfAwaitingFinalizationRetainsComplexityAndAiUsageForTheDurableCompletion() {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.SUBMITTED)
                .finalizationPending(true)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(List.of());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"),
                new BigDecimal("72.50"),
                IDEMPOTENCY_KEY,
                OffsetDateTime.now(),
                null,
                null,
                null,
                "high");

        boolean deferred = completionService.deferIfAwaitingFinalization(attemptId, request);

        assertThat(deferred).isTrue();
        assertThat(attempt.getCorrectionComplexity()).isEqualTo("high");
        assertThat(attempt.getCorrectionAiUsageScore()).isEqualByComparingTo("72.50");
        verify(attemptRepository).save(attempt);
        verify(resultRepository, never()).saveAndFlush(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeType.class, names = {"PRACTICAL", "THEORETICAL"})
    void processDefersSubmittedPendingAttemptSoTheControllerRaceCannotCloseIt(ChallengeType type) {
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.SUBMITTED)
                .finalizationPending(true)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById(challengeId)).thenReturn(
                Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(type).build()));
        when(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).thenReturn(List.of());

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now());

        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getFinalizationPending()).isTrue();
        verify(receiptRepository).save(any(PracticalAttemptEventReceiptEntity.class));
        verify(resultRepository, never()).saveAndFlush(any());
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
        verify(streakService, never()).evaluateAndClaim(any(), any());
        verify(progressService, never()).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    void deferIfAwaitingFinalizationThrowsOnKeyMismatch() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, "other-key", OffsetDateTime.now());

        assertThatThrownBy(() -> completionService.deferIfAwaitingFinalization(attemptId, request))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException.class);
    }

    @Test
    void recordPartialResultForClosedAttemptSavesResultWhenNoneExists() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(courseId)
                .status(AttemptStatus.FAILED)
                .closureReason("EXPIRED")
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.empty());
        when(versionRepository.findById(versionId)).thenReturn(Optional.empty());

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("65.40"));

        org.assertj.core.api.Assertions.assertThat(recorded).isTrue();
        ArgumentCaptor<AttemptResultEntity> captor = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(captor.capture());
        AttemptResultEntity result = captor.getValue();
        org.assertj.core.api.Assertions.assertThat(result.getAttemptId()).isEqualTo(attemptId);
        org.assertj.core.api.Assertions.assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        org.assertj.core.api.Assertions.assertThat(result.getScore()).isEqualTo(new BigDecimal("65"));
        org.assertj.core.api.Assertions.assertThat(result.getIdempotencyKey()).isEqualTo(IDEMPOTENCY_KEY);
        verify(progressService).updateOnAttemptClosed(eq(studentId), eq(challengeId), eq(courseId), eq(studentId));
    }

    @Test
    void recordPartialResultForClosedAttemptStoresTheGradeOnThePinnedChallengeScale() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId)
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(courseId)
                .status(AttemptStatus.FAILED)
                .closureReason("EXPIRED")
                .coins(new BigDecimal("0.00"))
                .experience(0)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .approvalThreshold(120)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .maxScore(200)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.empty());
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("65.00"));

        ArgumentCaptor<AttemptResultEntity> captor = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(captor.capture());
        assertThat(recorded).isTrue();
        assertThat(captor.getValue().getScore()).isEqualByComparingTo("130");
        assertThat(captor.getValue().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");
        assertThat(attempt.getCoins()).isEqualByComparingTo("0");
        assertThat(attempt.getExperience()).isZero();
    }

    @Test
    void recordPartialResultForClosedAttemptReturnsFalseWhenResultAlreadyExists() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.FAILED)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();

        AttemptResultEntity existing = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .score(new BigDecimal("50.00"))
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(existing));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("70.00"));

        org.assertj.core.api.Assertions.assertThat(recorded).isFalse();
        verify(resultRepository, never()).saveAndFlush(any());
        verify(progressService, never()).updateOnAttemptClosed(any(), any(), any(), any());
    }

    @Test
    void recordPartialResultForClosedAttemptReturnsFalseWhenScoreIsNull() {
        UUID attemptId = UUID.randomUUID();
        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, null);

        org.assertj.core.api.Assertions.assertThat(recorded).isFalse();
        verifyNoInteractions(attemptRepository);
    }

    @Test
    void recordPartialResultForClosedAttemptThrowsWhenAttemptNotFound() {
        UUID attemptId = UUID.randomUUID();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("80.00")))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void recordPartialResultForClosedAttemptGeneratesKeyWhenAttemptHasNullKey() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .courseId(courseId)
                .status(AttemptStatus.FAILED)
                .closureReason("EXPIRED")
                .correctionIdempotencyKey(null)
                .build();

        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.empty());
        when(versionRepository.findById(versionId)).thenReturn(Optional.empty());

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("75.00"));

        org.assertj.core.api.Assertions.assertThat(recorded).isTrue();
        ArgumentCaptor<AttemptResultEntity> captor = ArgumentCaptor.forClass(AttemptResultEntity.class);
        verify(resultRepository).saveAndFlush(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().getIdempotencyKey()).isNotNull();
    }

    @Test
    void deferIfAwaitingFinalizationThrowsWhenAttemptNotFound() {
        UUID attemptId = UUID.randomUUID();
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("90.00"), null, IDEMPOTENCY_KEY, null);
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                completionService.deferIfAwaitingFinalization(attemptId, request))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void deferIfAwaitingFinalizationThrowsWhenIdempotencyKeyDiffers() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .correctionIdempotencyKey("stored-key")
                .build();
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("90.00"), null, "different-key", null);
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                completionService.deferIfAwaitingFinalization(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    @Test
    void deferIfAwaitingFinalizationThrowsWhenExistingResultHasDifferentKey() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        AttemptResultEntity existingResult = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .idempotencyKey("earlier-different-key")
                .build();
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("90.00"), null, IDEMPOTENCY_KEY, null);
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.of(existingResult));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                completionService.deferIfAwaitingFinalization(attemptId, request))
                .isInstanceOf(AttemptResultConflictException.class);
    }

    private AttemptEntity passingAttemptReadyToClose() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).itemEffects("BOOST_COINS,BOOST_XP")
                .reservedItemSnapshot(sampleItems("BOOST_COINS,BOOST_XP"))
                .rewardParametersSnapshot("mock-snapshot").build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(mock(ChallengeEntity.class)));
        return attempt;
    }

    private boolean closeWithPassingGrade(AttemptEntity attempt) {
        return completionService.process(attempt.getId(), new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));
    }

    @Test
    void paysTheStreakBonusBeforeRecordingTheClosureEvent() {
        AttemptEntity attempt = passingAttemptReadyToClose();

        assertThat(closeWithPassingGrade(attempt)).isTrue();

        InOrder order = inOrder(streakService, closureOutbox);
        order.verify(streakService).evaluateAndClaim(eq(attempt), any());
        order.verify(closureOutbox).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void closureEventSeesTheTotalsWithTheStreakBonus() {
        AttemptEntity attempt = passingAttemptReadyToClose();
        StreakRewards rewards = new StreakRewards(
                new StreakCounters(1, 3, 5, 10, 5),
                List.of(
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 1, 10, 5),
                        new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 3, 30, 10),
                        new StreakRewards.Claim(StreakRewards.TYPE_CHALLENGE_STREAK, 5, 15, 5)
                )
        );
        when(streakService.evaluateAndClaim(eq(attempt), any())).thenReturn(rewards);
        BigDecimal[] coinsAtEvent = new BigDecimal[1];
        int[] experienceAtEvent = new int[1];
        doAnswer(call -> {
            coinsAtEvent[0] = attempt.getCoins();
            experienceAtEvent[0] = attempt.getExperience();
            return null;
        }).when(closureOutbox).saveCompletedClosure(any(), any(), any(), any());

        closeWithPassingGrade(attempt);

        assertThat(coinsAtEvent[0]).isEqualByComparingTo("120.00");
        assertThat(experienceAtEvent[0]).isEqualTo(341);
        assertThat(attempt.getCoins()).isEqualByComparingTo("120.00");
        assertThat(attempt.getExperience()).isEqualTo(341);
    }

    @Test
    void withoutAStreakBonusTheRewardsStayAsCalculated() {
        AttemptEntity attempt = passingAttemptReadyToClose();
        when(streakService.evaluateAndClaim(eq(attempt), any())).thenReturn(StreakRewards.none());

        closeWithPassingGrade(attempt);

        assertThat(attempt.getCoins()).isEqualByComparingTo("100.00");
        assertThat(attempt.getExperience()).isEqualTo(249);
        verify(streakService).evaluateAndClaim(eq(attempt), any());
    }

    @Test
    void streakIsClaimedOnlyAfterTheAttemptIsCompleted() {
        AttemptEntity attempt = passingAttemptReadyToClose();
        AttemptStatus[] statusAtClaim = new AttemptStatus[1];
        doAnswer(call -> {
            statusAtClaim[0] = attempt.getStatus();
            return StreakRewards.none();
        }).when(streakService).evaluateAndClaim(eq(attempt), any());

        closeWithPassingGrade(attempt);

        assertThat(statusAtClaim[0]).isEqualTo(AttemptStatus.COMPLETED);
    }

    @Test
    void pendingManualRecordsStatusChange() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .gradingMode(GradingMode.MANUAL).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).build()));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("75.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        assertThat(applied).isTrue();
        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closureOutbox).recordStatusChange(captor.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.PENDING_MANUAL);
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void aiPendingDeferralRecordsStatusChange() {
        UUID attemptId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).challengeId(challengeId).challengeVersionId(versionId)
                .studentId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(AttemptStatus.SUBMITTED).category(ChallengeCategory.NORMAL)
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).rewardParametersSnapshot("mock-snapshot")
                .build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId).challengeId(challengeId)
                .approvalThreshold(60).difficulty(ChallengeDifficulty.MEDIUM).mandatory(false)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).build()));
        when(aiFinalizer.resolveAiInput(attemptId, null)).thenReturn(new AttemptRewardFinalizer.AiInput(
                AttemptRewardFinalizer.AiInputState.PENDING, null));

        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, IDEMPOTENCY_KEY, OffsetDateTime.now()));

        assertThat(applied).isTrue();
        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closureOutbox).recordStatusChange(captor.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(captor.getValue().getAiEvaluationPending()).isTrue();
        verify(closureOutbox, never()).saveCompletedClosure(any(), any(), any(), any());
    }

    @Test
    void partialResultForExpiredAttemptRecordsStatusChange() {
        UUID attemptId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(studentId).challengeId(challengeId)
                .challengeVersionId(versionId).courseId(courseId)
                .status(AttemptStatus.FAILED).closureReason("EXPIRED")
                .correctionIdempotencyKey(IDEMPOTENCY_KEY).build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(resultRepository.findFirstByAttemptId(attemptId)).thenReturn(Optional.empty());
        when(versionRepository.findById(versionId)).thenReturn(Optional.empty());
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.THEORETICAL).build()));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("65.00"));

        assertThat(recorded).isTrue();
        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closureOutbox).recordStatusChange(captor.capture(), eq(ChallengeType.THEORETICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.FAILED);
    }

    @Test
    void partialResultSkippedWhenNotExpiredRecordsNothing() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.FAILED)
                .closureReason("CANCELLED")
                .correctionIdempotencyKey(IDEMPOTENCY_KEY)
                .build();
        when(attemptRepository.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        boolean recorded = completionService.recordPartialResultForClosedAttempt(attemptId, new BigDecimal("65.00"));

        assertThat(recorded).isFalse();
        verify(closureOutbox, never()).recordStatusChange(any(), any());
    }
}
