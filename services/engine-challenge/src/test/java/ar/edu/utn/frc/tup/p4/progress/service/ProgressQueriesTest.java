package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptResultEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.builder.ChallengeTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService.AttemptHistory;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseProgressPageResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessiveImports")
class ProgressQueriesTest {

    @Mock private ChallengeRepository challengeRepository;
    @Mock private ChallengeVersionRepository challengeVersionRepository;
    @Mock private AttemptRepository attemptRepository;
    @Mock private AttemptResultRepository attemptResultRepository;
    @Mock private ProgressAccessPolicy accessPolicy;
    @Mock private ProgressProjectionService projectionService;
    @Mock private AttemptLiquidationRejectionRepository rejectionRepository;
    @Mock private AttemptLiquidationConfirmationRepository confirmationRepository;
    @Mock private AttemptReversalRepository reversalRepository;
    @Mock private AttemptGradeRevisionRepository revisionRepository;
    @Mock private CourseParametersProvider courseParameters;
    @Mock private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ProgressQueries queries;

    private final UUID studentId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID versionId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ProgressResultVisibility resultVisibility = new ProgressResultVisibility(challengeVersionRepository, Clock.systemUTC());
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        lenient().when(courseParameters.forCourse(any(), any()))
                .thenReturn(ProgressParametersFixtures.cohort(10));
        queries = new ProgressQueries(
                challengeRepository,
                challengeVersionRepository,
                attemptRepository,
                attemptResultRepository,
                accessPolicy,
                new ChallengeScoreResolver(resultVisibility),
                projectionService,
                new AttemptOutcomeViews(rejectionRepository, confirmationRepository,
                        reversalRepository, revisionRepository, objectMapper),
                resultVisibility,
                courseParameters,
                new ProgressTransactions(transactionManager));
    }

    @Test
    void examEmbargoAlsoAppliesToAttemptHistory() {
        AttemptEntity exam = AttemptEntity.builder().id(UUID.randomUUID()).challengeVersionId(versionId)
                .status(AttemptStatus.COMPLETED).isExam(true).expiresAt(LocalDateTime.now().plusDays(1)).build();
        when(challengeVersionRepository.findAllById(any())).thenReturn(List.of(
                ChallengeVersionEntity.builder().id(versionId).build()));
        when(attemptResultRepository.findByAttemptIdIn(any())).thenReturn(List.of(
                AttemptResultEntity.builder().attemptId(exam.getId()).score(BigDecimal.TEN)
                        .status(AcademicResultStatus.PASSED).build()));
        var history = queries.historyDetails(List.of(exam), List.of("ROLE_STUDENT"), ignored -> false);
        assertThat(history).singleElement().satisfies(item -> {
            assertThat(item.score()).isNull();
            assertThat(item.verdict()).isNull();
        });
    }

    @Test
    void progressPaginationUsesTheStableCreationOrder() {
        Pageable requested = PageRequest.of(1, 10);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
                eq(TestOrganizations.TEST_ORGANIZATION), eq(ChallengeStatus.PUBLISHED), any()))
                .thenReturn(Page.empty(requested));
        queries.getCourseProgress(studentId, List.of("ROLE_STUDENT"),
                TestOrganizations.TEST_ORGANIZATION, courseId, null, requested);
        var ordered = ArgumentCaptor.forClass(Pageable.class);
        verify(challengeRepository).findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
                eq(TestOrganizations.TEST_ORGANIZATION), eq(ChallengeStatus.PUBLISHED), ordered.capture());
        assertThat(ordered.getValue()).isEqualTo(requested);
    }

    @Test
    void ownAttemptsUsePinnedTitlesAndKeepManualGradesHidden() {
        Pageable pageable = PageRequest.of(0, 12);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID())
                .studentId(studentId).challengeId(challengeId).challengeVersionId(versionId)
                .courseId(courseId).status(AttemptStatus.PENDING_MANUAL).attemptNumber(2).build();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId)
                .type(ChallengeType.THEORETICAL).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId)
                .title("Historical title").build();
        AttemptResultEntity result = AttemptResultEntity.builder().attemptId(attempt.getId())
                .score(new BigDecimal("80")).status(AcademicResultStatus.PASSED).build();
        when(attemptRepository.findOwnHistory(eq(studentId), any(), eq(null), eq(null), eq("arrays!%"),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(attempt), pageable, 25));
        when(challengeRepository.findAllById(List.of(challengeId))).thenReturn(List.of(challenge));
        when(challengeVersionRepository.findAllById(List.of(versionId))).thenReturn(List.of(version));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attempt.getId()))).thenReturn(List.of(result));
        when(revisionRepository.findWithCriteriaByAttemptIdIn(List.of(attempt.getId()))).thenReturn(List.of(
                AttemptGradeRevisionEntity.builder().attemptId(attempt.getId()).source("THEORETICAL")
                        .sourceRevision(2).quality(new BigDecimal("90")).applicationStatus("APPLIED")
                        .criteria(List.of(AttemptGradeRevisionCriterionEntity.builder()
                                .criterionId("c1").kind("CRITERION").label("C1")
                                .weight(new BigDecimal("100")).effectiveWeight(new BigDecimal("100"))
                                .score(new BigDecimal("90")).contribution(new BigDecimal("90.00"))
                                .notApplicable(false).build()))
                        .build()));

        OwnAttemptQueries ownAttempts = new OwnAttemptQueries(
                attemptRepository, challengeRepository, challengeVersionRepository, queries);

        var response = ownAttempts.getOwnAttempts(studentId, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, null, null, "Arrays%", pageable);

        assertThat(response.totalElements()).isEqualTo(25);
        assertThat(response.totalPages()).isEqualTo(3);
        assertThat(response.content().getFirst().title()).isEqualTo("Historical title");
        assertThat(response.content().getFirst().courseId()).isEqualTo(courseId);
        assertThat(response.content().getFirst().detail().score()).isNull();
        assertThat(response.content().getFirst().detail().effectiveScore()).isNull();
        assertThat(response.content().getFirst().detail().verdict()).isNull();
        assertThat(response.content().getFirst().detail().rectification()).isNull();
    }

    @Test
    @DisplayName("getCourseProgress calcula countedScore segun CountedAttempt y penalizacion configurada")
    void getCourseProgressCalculatesCountedScore() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withCurrentVersion(1)
                .buildChallenge();
        ChallengeVersionEntity version = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withTitle("Algoritmos I")
                .withCountedAttempt(CountedAttempt.BEST)
                .buildVersion();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(2)
                .attemptsLeft(1)
                .build();

        AttemptEntity a1 = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(1)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2).build();
        AttemptEntity a2 = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(2)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2).build();

        AttemptResultEntity r1 = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(a1.getId()).withScore("50.00").build();
        AttemptResultEntity r2 = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(a2.getId()).withScore("90.00").build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(version));
        AttemptHistory history = new AttemptHistory(List.of(a1, a2), List.of(r1, r2));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);

        when(challengeVersionRepository.findAllById(List.of(version.getId()))).thenReturn(List.of(version));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).title()).isEqualTo("Algoritmos I");
        // Best score nominal es 90.00
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("90.00");
        // BEST keeps the retry: 90.00 beats the 50.00 of the first attempt.
        assertThat(response.content().get(0).countedScore()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("getCourseProgress calcula los puntajes con el historial leido bajo el lock")
    void getCourseProgressScoresUseTheLockedHistory() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withCurrentVersion(1)
                .buildChallenge();
        ChallengeVersionEntity version = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withCountedAttempt(CountedAttempt.BEST)
                .buildVersion();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder()
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(1)
                .attemptsLeft(1)
                .build();
        AttemptEntity attempt = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(1)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2).build();
        AttemptResultEntity result = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).withScore("70.00").build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
                eq(TestOrganizations.TEST_ORGANIZATION), eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(version));
        // The unlocked read predates the attempt that closed before the lock was taken.
        AttemptHistory stale = new AttemptHistory(List.of(), List.of());
        AttemptHistory locked = new AttemptHistory(List.of(attempt), List.of(result));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, stale));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, locked));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(locked), any(), any()))
                .thenReturn(projection);

        when(challengeVersionRepository.findAllById(List.of(version.getId()))).thenReturn(List.of(version));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content().get(0).attemptsUsed()).isEqualTo(1);
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("70.00");
        assertThat(response.content().get(0).countedScore()).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("getCourseProgress maneja desafio sin version actual ni intentos")
    void getCourseProgressWithoutVersionOrAttempts() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(null)
                .build();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.NOT_STARTED)
                .attemptsUsed(0)
                .attemptsLeft(1)
                .build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        AttemptHistory history = new AttemptHistory(List.of(), List.of());
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).title()).isEqualTo("Challenge " + challengeId);
        verify(challengeVersionRepository, never()).findCurrentVersionsOf(any());
        assertThat(response.content().get(0).bestScore()).isNull();
    }

    @Test
    @DisplayName("getCourseProgress maneja una version actual sin opciones de puntaje sin lanzar NPE")
    void getCourseProgressHandlesAVersionWithoutScoreOptions() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity versionNullPenalty = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Algoritmos")
                .countedAttempt(CountedAttempt.BEST)
                .build();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(1)
                .attemptsLeft(1)
                .build();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).attemptNumber(1)
                .challengeVersionId(versionId).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        AttemptResultEntity r1 = AttemptResultEntity.builder().attemptId(a1.getId()).score(new BigDecimal("70.00")).build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(versionNullPenalty));
        AttemptHistory history = new AttemptHistory(List.of(a1), List.of(r1));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);

        when(challengeVersionRepository.findAllById(List.of(versionNullPenalty.getId()))).thenReturn(List.of(versionNullPenalty));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("getChallengeAttemptHistory incluye score original y effectiveScore con penalizacion (G09-HU41)")
    void getChallengeAttemptHistoryIncludesOriginalAndEffectiveScore() {
        LocalDateTime now = LocalDateTime.now();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .build();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(1)
                .challengeVersionId(versionId)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusHours(2))
                .completedAt(now.minusHours(1))
                .submittedAt(now.minusHours(1))
                .resolutionDurationSeconds(3600L)
                .isLate(false)
                .build();

        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(2)
                .challengeVersionId(versionId)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusMinutes(40))
                .completedAt(now.minusMinutes(10))
                .submittedAt(now.minusMinutes(10))
                .resolutionDurationSeconds(1800L)
                .isLate(true)
                .build();

        AttemptEntity a3Timeout = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(3)
                .challengeVersionId(versionId)
                .status(AttemptStatus.FAILED)
                .closureReason("TIMEOUT")
                .startedAt(now.minusMinutes(5))
                .completedAt(now)
                .build();

        AttemptResultEntity r1 = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(a1.getId())
                .score(new BigDecimal("90.00"))
                .status(AcademicResultStatus.PASSED)
                .build();

        AttemptResultEntity r2 = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(a2.getId())
                .score(new BigDecimal("90.00"))
                .status(AcademicResultStatus.PASSED)
                .build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).build()));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(List.of(a1, a2, a3Timeout));
        when(attemptResultRepository.findByAttemptIdIn(List.of(a1.getId(), a2.getId(), a3Timeout.getId())))
                .thenReturn(List.of(r1, r2));
        when(rejectionRepository.findByAttemptIdIn(any())).thenReturn(List.of());

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(3);

        // a1: attempt 1 -> score 90.00, effective 90.00
        assertThat(history.get(0).score()).isEqualByComparingTo("90.00");
        assertThat(history.get(0).effectiveScore()).isEqualByComparingTo("90.00");
        assertThat(history.get(0).verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(history.get(0).late()).isFalse();
        assertThat(history.get(0).durationMinutes()).isEqualTo(60L);

        // a2: attempt 2 -> score 90.00, effective 90.00 (no retry discount)
        assertThat(history.get(1).score()).isEqualByComparingTo("90.00");
        assertThat(history.get(1).effectiveScore()).isEqualByComparingTo("90.00");
        assertThat(history.get(1).verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(history.get(1).late()).isTrue();

        // a3Timeout: cierre excepcional por TIMEOUT -> score null, effectiveScore null, closureReason "TIMEOUT"
        assertThat(history.get(2).score()).isNull();
        assertThat(history.get(2).effectiveScore()).isNull();
        assertThat(history.get(2).verdict()).isNull();
        assertThat(history.get(2).closureReason()).isEqualTo("TIMEOUT");
    }

    @Test
    @DisplayName("getChallengeAttemptHistory maneja desafio teorico y mapeo de rechazos contables")
    void getChallengeAttemptHistoryHandlesTheoreticalAndRejections() {
        LocalDateTime start = LocalDateTime.of(2026, 10, 8, 10, 0);
        LocalDateTime end = LocalDateTime.of(2026, 10, 8, 11, 30);
        UUID attemptId = UUID.randomUUID();

        AttemptEntity theoreticalAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .attemptNumber(1)
                .challengeVersionId(versionId)
                .status(AttemptStatus.COMPLETED)
                .startedAt(start)
                .completedAt(end)
                .build();

        AttemptLiquidationRejectionEntity rej1 = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "INVALID_FIELDS",
                "[\"score\", \"student_id\"]", Instant.parse("2026-10-08T12:00:00Z"));

        AttemptLiquidationRejectionEntity rej2Later = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "LATEST_REASON",
                "[\"coins\"]", Instant.parse("2026-10-08T12:30:00Z"));

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).build()));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION, studentId, challengeId, courseId))
                .thenReturn(List.of(theoreticalAttempt));
        when(attemptResultRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of());
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();
        when(rejectionRepository.findByAttemptIdIn(List.of(attemptId))).thenReturn(List.of(rej1, rej2Later));

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).durationMinutes()).isEqualTo(90L);
        assertThat(history.get(0).accountingRejection()).isNotNull();
        assertThat(history.get(0).accountingRejection().reason()).isEqualTo("LATEST_REASON");
        assertThat(history.get(0).accountingRejection().invalidFields()).containsExactly("coins");
    }

    @Test
    @DisplayName("latestRejections branches: receivedAt nulos y formatos anomalos de invalidFields")
    void latestRejectionsBranchesAndInvalidFieldsEdgeCases() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity a = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .challengeVersionId(versionId).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();

        AttemptLiquidationRejectionEntity rNull1 = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "R1", null, null);
        AttemptLiquidationRejectionEntity rNull2 = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "R2", "  ", null);
        AttemptLiquidationRejectionEntity rNonArray = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "R3", "{\"not\":\"array\"}", Instant.now());
        AttemptLiquidationRejectionEntity rMalformed = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "R4", "{malformed", Instant.now().minusSeconds(10));

        when(accessPolicy.resolveStudent(any(), any(), any(), any(), any())).thenReturn(studentId);
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any()))
                .thenReturn(List.of(a));
        when(rejectionRepository.findByAttemptIdIn(any()))
                .thenReturn(List.of(rNull1, rNull2, rNonArray, rMalformed));

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, List.of(), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).accountingRejection()).isNotNull();
        assertThat(history.get(0).accountingRejection().invalidFields()).isNull();
    }

    @Test
    @DisplayName("ramas adicionales de historyDuration, intentos sin resultado y reyeccion previa")
    void additionalBranchesCoverage() {
        LocalDateTime start = LocalDateTime.of(2026, 10, 8, 10, 0);
        LocalDateTime end = LocalDateTime.of(2026, 10, 8, 10, 45);
        UUID a1Id = UUID.randomUUID();

        // Intento practico pero sin resolutionDurationSeconds -> calcula con startedAt y completedAt
        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(a1Id)
                .attemptNumber(1)
                .challengeVersionId(versionId)
                .startedAt(start)
                .completedAt(end)
                .resolutionDurationSeconds(null)
                .build();

        // Intento 2 en progreso sin resultado
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .attemptNumber(2)
                .challengeVersionId(versionId)
                .startedAt(start)
                .build();

        Instant now = Instant.now();
        AttemptLiquidationRejectionEntity rejEarlier = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), a1Id, "EARLIER", "[]", now.minusSeconds(60));
        AttemptLiquidationRejectionEntity rejCurrent = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), a1Id, "CURRENT", "[]", now);

        when(accessPolicy.resolveStudent(any(), any(), any(), any(), any())).thenReturn(studentId);
        when(challengeRepository.findById(challengeId)).thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).build()));
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(eq(TestOrganizations.TEST_ORGANIZATION), any(), any(), any()))
                .thenReturn(List.of(a1, a2));
        when(rejectionRepository.findByAttemptIdIn(any()))
                .thenReturn(List.of(rejCurrent, rejEarlier));

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, List.of(), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(2);
        assertThat(history.get(0).durationMinutes()).isEqualTo(45L);
        assertThat(history.get(0).accountingRejection().reason()).isEqualTo("CURRENT");
        assertThat(history.get(0).accountingRejection().invalidFields()).isEmpty();

        assertThat(history.get(1).score()).isNull();
        assertThat(history.get(1).effectiveScore()).isNull();
        assertThat(history.get(1).durationMinutes()).isNull();
    }

    @Test
    @DisplayName("getChallengeAttemptHistory con lista de intentos vacia retorna vacio")
    void getChallengeAttemptHistoryEmptyAttempts() {
        when(accessPolicy.resolveStudent(any(), any(), any(), any(), any())).thenReturn(studentId);
        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, List.of(), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).isEmpty();
    }

    @Test
    @DisplayName("Pending manual results do not count under LAST")
    void getCourseProgressExcludesHiddenAttemptsFromCountedScore() {
        Pageable pageable = PageRequest.of(0, 10);
        UUID visibleVersionId = UUID.randomUUID();
        UUID hiddenVersionId = UUID.randomUUID();

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(2)
                .build();
        ChallengeVersionEntity current = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(2)
                .title("Algoritmos")
                .countedAttempt(CountedAttempt.LAST)
                .build();
        ChallengeVersionEntity visibleVersion = ChallengeVersionEntity.builder()
                .id(visibleVersionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .build();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(2)
                .attemptsLeft(1)
                .build();

        AttemptEntity a1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).attemptNumber(1)
                .challengeVersionId(visibleVersionId).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED).effectiveRetries(2).build();
        AttemptEntity a2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.randomUUID()).attemptNumber(2)
                .challengeVersionId(hiddenVersionId).category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.PENDING_MANUAL).effectiveRetries(2).build();
        AttemptResultEntity r1 = AttemptResultEntity.builder().attemptId(a1.getId())
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("90.00")).build();
        // Preliminary result of the hidden attempt: it is loaded with the history but must never be scored.
        AttemptResultEntity preliminary = AttemptResultEntity.builder().attemptId(a2.getId())
                .status(AcademicResultStatus.FAILED).score(new BigDecimal("40.00")).build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(current));
        AttemptHistory history = new AttemptHistory(List.of(a1, a2), List.of(r1, preliminary));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);
        when(challengeVersionRepository.findAllById(List.of(visibleVersionId, hiddenVersionId)))
                .thenReturn(List.of(visibleVersion, current));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("90.00");
        // Solo a1 es visible: LAST sobre visibles -> intento 1 con 90.00 sin penalizacion
        assertThat(response.content().get(0).countedScore()).isEqualByComparingTo("90.00");
    }

    @Test
    @DisplayName("getCourseProgress excluye resultados preliminares y anulados de best y counted")
    void getCourseProgressExcludesPreliminaryAndAnnulledResults() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withCurrentVersion(1)
                .buildChallenge();
        ChallengeVersionEntity version = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withTitle("Algoritmos I")
                .withCountedAttempt(CountedAttempt.BEST)
                .buildVersion();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(3)
                .attemptsLeft(0)
                .build();

        // Every numbered attempt of a series persists the allowance its opening resolved.
        AttemptEntity graded = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(1)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2).build();
        AttemptEntity pending = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(2)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2)
                .withStatus(AttemptStatus.PENDING_MANUAL).build();
        AttemptEntity annulled = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(3)
                .withChallengeVersionId(version.getId()).withEffectiveRetries(2)
                .withStatus(AttemptStatus.FAILED)
                .withClosureReason("CANCELLED").build();

        AttemptResultEntity gradedResult = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(graded.getId()).asPassed("80.00").build();
        AttemptResultEntity preliminary = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(pending.getId()).asPassed("100.00").build();
        AttemptResultEntity aborted = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(annulled.getId()).asPassed("95.00").build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(version));
        AttemptHistory history = new AttemptHistory(
                List.of(graded, pending, annulled), List.of(gradedResult, preliminary, aborted));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);

        when(challengeVersionRepository.findAllById(List.of(version.getId()))).thenReturn(List.of(version));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, courseId, studentId, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("80.00");
        assertThat(response.content().get(0).countedScore()).isEqualByComparingTo("80.00");
    }

    @Test
    @DisplayName("confirmaciones duplicadas conservan la mas nueva y toleran sellos sin fecha")
    void latestConfirmationKeepsTheNewestTimestampedOneAndToleratesMissingTimestamps() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .challengeVersionId(versionId).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();
        Instant now = Instant.now();
        AttemptLiquidationConfirmationEntity undated = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, null);
        AttemptLiquidationConfirmationEntity older = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, now.minusSeconds(60));
        AttemptLiquidationConfirmationEntity newest = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, now.minusSeconds(10));
        AttemptLiquidationConfirmationEntity alsoUndated = new AttemptLiquidationConfirmationEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, null);

        when(accessPolicy.resolveStudent(any(), any(), any(), any(), any())).thenReturn(studentId);
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(eq(TestOrganizations.TEST_ORGANIZATION),
                any(), any(), any())).thenReturn(List.of(attempt));
        when(confirmationRepository.findByAttemptIdIn(any()))
                .thenReturn(List.of(undated, older, newest, alsoUndated));

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, List.of(), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).accountingSettlement()).isNotNull();
        assertThat(history.get(0).accountingSettlement().eventId()).isEqualTo(newest.getEventId());
    }

    @Test
    @DisplayName("un rechazo fechado gana al sin fecha y sus campos invalidos malformados quedan en null")
    void aDatedRejectionBeatsAnUndatedOneAndKeepsMalformedFieldsAsNull() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).attemptNumber(1)
                .challengeVersionId(versionId).build();
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(versionId).build();
        AttemptLiquidationRejectionEntity dated = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "DATED", "{malformed", Instant.now());
        AttemptLiquidationRejectionEntity undated = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), attemptId, "UNDATED", "[]", null);

        when(accessPolicy.resolveStudent(any(), any(), any(), any(), any())).thenReturn(studentId);
        when(attemptRepository.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseCohortIdOrderByAttemptNumberAsc(eq(TestOrganizations.TEST_ORGANIZATION),
                any(), any(), any())).thenReturn(List.of(attempt));
        when(rejectionRepository.findByAttemptIdIn(any()))
                .thenReturn(List.of(dated, undated));

        List<AttemptDetailResponse> history = queries.getChallengeAttemptHistory(
                studentId, List.of(), TestOrganizations.TEST_ORGANIZATION, challengeId, courseId, null);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).accountingRejection().reason()).isEqualTo("DATED");
        assertThat(history.get(0).accountingRejection().invalidFields()).isNull();
    }

    @Test
    @DisplayName("versiones y resultados duplicados se resuelven con la primera fila en vez de fallar")
    void duplicatedVersionAndResultRowsKeepTheFirstOneInsteadOfFailing() {
        Pageable pageable = PageRequest.of(0, 10);
        ChallengeEntity challenge = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withCurrentVersion(1)
                .buildChallenge();
        ChallengeVersionEntity firstVersion = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withTitle("Primera version")
                .withCountedAttempt(CountedAttempt.BEST)
                .buildVersion();
        ChallengeVersionEntity duplicateVersion = ChallengeTestDataBuilder.aChallenge()
                .withId(challengeId)
                .withTitle("Segunda version")
                .withCountedAttempt(CountedAttempt.BEST)
                .buildVersion();
        ChallengeProgressEntity projection = ChallengeProgressEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .status(ChallengeProgressStatus.IN_PROGRESS)
                .attemptsUsed(1)
                .attemptsLeft(1)
                .build();

        AttemptEntity attempt = AttemptEntityTestDataBuilder.anAttempt().withAttemptNumber(1)
                .withChallengeVersionId(firstVersion.getId()).withEffectiveRetries(2).build();
        AttemptResultEntity firstResult = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).withScore("50.00").build();
        AttemptResultEntity duplicateResult = AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).withScore("90.00").build();

        when(accessPolicy.resolveStudent(eq(studentId), any(), any(), eq(courseId), any())).thenReturn(studentId);
        when(challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(eq(TestOrganizations.TEST_ORGANIZATION),
                eq(ChallengeStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(challenge)));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId)))
                .thenReturn(List.of(firstVersion, duplicateVersion));
        AttemptHistory history = new AttemptHistory(List.of(attempt), List.of(firstResult, duplicateResult));
        when(projectionService.lockedHistories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.histories(TestOrganizations.TEST_ORGANIZATION, studentId, List.of(challengeId),
                courseId)).thenReturn(Map.of(challengeId, history));
        when(projectionService.refresh(eq(studentId), eq(challenge), eq(courseId), eq(studentId), eq(history), any(), any()))
                .thenReturn(projection);

        when(challengeVersionRepository.findAllById(List.of(firstVersion.getId()))).thenReturn(List.of(firstVersion));

        CourseProgressPageResponse response = queries.getCourseProgress(
                studentId, Set.of("STUDENT"), TestOrganizations.TEST_ORGANIZATION, courseId, null, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).title()).isEqualTo("Primera version");
        // The best score still aggregates every stored row, while the counted score
        // resolves the duplicate result through the first row kept in the map.
        assertThat(response.content().get(0).bestScore()).isEqualByComparingTo("90.00");
        assertThat(response.content().get(0).countedScore()).isEqualByComparingTo("50.00");
    }
}
