package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.builder.AttemptResultEntityTestDataBuilder;
import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradePolicy;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentAttemptHistoryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeSummaryStatus;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.progress.ProgressParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseChallengeFlag;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.data.domain.PageImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.mockito.junit.jupiter.MockitoExtension;

/** Course grade assembly: scope resolution, batch reads, counters and student visibility. */
@ExtendWith(MockitoExtension.class)
class CourseGradeQueriesTest {
    private static final List<String> PROFESSOR = List.of("ROLE_PROFESSOR");
    private static final List<String> STUDENT = List.of("ROLE_STUDENT");

    @Mock private ChallengeRepository challengeRepository;
    @Mock private ChallengeVersionRepository challengeVersionRepository;
    @Mock private AttemptRepository attemptRepository;
    @Mock private AttemptResultRepository attemptResultRepository;
    @Mock private CourseAccessClient courseAccess;
    @Mock private CourseParametersProvider courseParameters;
    @Mock private PlatformTransactionManager transactionManager;

    private CourseGradeQueries queries;

    private final UUID courseId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID otherChallengeId = UUID.randomUUID();
    private final UUID versionId = UUID.randomUUID();
    private final UUID otherVersionId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID otherStudentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        queries = new CourseGradeQueries(
                challengeRepository,
                challengeVersionRepository,
                attemptRepository,
                attemptResultRepository,
                new ProgressAccessPolicy(courseAccess, false),
                new ChallengeScoreResolver(new ProgressResultVisibility(challengeVersionRepository, Clock.systemUTC())),
                new CourseGradePolicy(CourseGradeRule.AVERAGE_MANDATORY, 60),
                courseParameters,
                new ProgressTransactions(transactionManager));
        // Only a challenge without a NORMAL attempt reads the prospective cohort ceiling.
        lenient().when(courseParameters.forCourse(any(), any()))
                .thenReturn(ProgressParametersFixtures.cohort(1));
    }

    @Test
    void examEmbargoAlsoHidesBreakdownGradesAndRewards() {
        AttemptEntity exam = attempt(1, AttemptStatus.COMPLETED);
        exam.setExam(true);
        exam.setExpiresAt(LocalDateTime.now().plusDays(1));
        givenCatalog(challengeId);
        givenAttempts(List.of(exam), List.of(result(exam, "90")));
        var breakdown = queries.getStudentGradeBreakdown(studentId, STUDENT,
                TestOrganizations.TEST_ORGANIZATION, courseId, null, mandatoryScope());
        assertThat(breakdown.challenges()).singleElement().satisfies(challenge -> {
            assertThat(challenge.countedScore()).isNull();
            assertThat(challenge.xp()).isNull();
            assertThat(challenge.coins()).isNull();
            assertThat(challenge.attempts().getFirst().score()).isNull();
        });
    }

    @Test
    @DisplayName("Without a requested roster the answer comes from the students that hold attempts")
    void readsEveryStudentWithAttemptsWhenTheRequestDoesNotScopeThem() {
        givenCourseMember();
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any())).thenReturn(new PageImpl<>(List.of(studentId)));
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        givenCatalog(challengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "90.00")));

        CourseGradesResponse response = queries.getCourseGrades(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope());

        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.totalElements()).isEqualTo(1);
        assertThat(response.content()).singleElement().satisfies(grade -> {
            assertThat(grade.studentId()).isEqualTo(studentId);
            assertThat(grade.finalScore()).isEqualByComparingTo("90.00");
            assertThat(grade.status()).isEqualTo(CourseGradeStatus.APPROVED);
            assertThat(grade.rule()).isEqualTo(CourseGradeRule.AVERAGE_MANDATORY);
            assertThat(grade.approvalThreshold()).isEqualTo(60);
            assertThat(grade.mandatoryTotal()).isEqualTo(1);
            assertThat(grade.mandatoryPassed()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("getCourseGradeSummary aggregates grades and challenge metrics consistent with cohort reads")
    void getCourseGradeSummaryAggregatesConsistentMetrics() {
        givenCourseMember();
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any())).thenReturn(new PageImpl<>(List.of(studentId)));
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        attempt.setResolutionDurationSeconds(300L);
        givenCatalog(challengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "90.00")));

        CourseGradeSummaryResponse summary = queries.getCourseGradeSummary(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope());

        assertThat(summary.status()).isEqualTo(CourseGradeSummaryStatus.AVAILABLE);
        assertThat(summary.courseId()).isEqualTo(courseId);
        assertThat(summary.students().total()).isEqualTo(1);
        assertThat(summary.students().approved()).isEqualTo(1);
        assertThat(summary.students().failed()).isZero();
        assertThat(summary.students().notStarted()).isZero();
        assertThat(summary.finalScore().average()).isEqualByComparingTo("90.00");
        assertThat(summary.finalScore().median()).isEqualByComparingTo("90.00");
        assertThat(summary.challenges()).singleElement().satisfies(ch -> {
            assertThat(ch.challengeId()).isEqualTo(challengeId);
            assertThat(ch.approvalRatePct()).isEqualByComparingTo("100.00");
            assertThat(ch.averageAttempts()).isEqualByComparingTo("1.00");
            assertThat(ch.avgResolutionSeconds()).isEqualTo(300L);
        });
    }

    @Test
    @DisplayName("getCourseGradeSummary orders challenges by title")
    void getCourseGradeSummaryOrdersChallengesByTitle() {
        givenCourseMember();
        ChallengeEntity c1 = challenge(challengeId, ChallengeType.THEORETICAL);
        ChallengeEntity c2 = challenge(otherChallengeId, ChallengeType.PRACTICAL);
        ChallengeVersionEntity v1 = version(challengeId, versionId, "Zeta Challenge");
        ChallengeVersionEntity v2 = version(otherChallengeId, otherVersionId, "Alpha Challenge");
        when(challengeRepository.findAllById(any())).thenReturn(List.of(c1, c2));
        when(challengeVersionRepository.findCurrentVersionsOf(any())).thenReturn(List.of(v1, v2));
        when(attemptRepository.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), any(), anyBoolean(), any())).thenReturn(List.of());
        when(attemptRepository.findGradeAttempts(any(),eq(courseId),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of());

        CourseGradeSummaryResponse summary = queries.getCourseGradeSummary(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId, otherChallengeId), null, null, null));

        assertThat(summary.challenges()).extracting(CourseGradeSummaryChallengeResponse::title)
                .containsExactly("Alpha Challenge", "Zeta Challenge");
    }

    @Test
    @DisplayName("A requested roster is answered complete and in identity order without asking for the course")
    void answersTheRequestedRosterInIdentityOrder() {
        givenCourseMember();
        List<UUID> requested = List.of(otherStudentId, studentId, otherStudentId);
        givenCatalog(challengeId);
        when(attemptRepository.findGradeAttempts(any(),eq(courseId),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of());

        CourseGradesResponse response = queries.getCourseGrades(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(requested, List.of(challengeId), List.of(challengeId), null, null));

        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.content()).extracting(CourseGradeResponse::studentId)
                .containsExactlyElementsOf(Stream.of(studentId, otherStudentId).sorted().toList());
        verify(attemptRepository, never()).findGradeStudents(any(),any(),any());
    }

    @Test
    @DisplayName("A challenge nobody attempted stays unknown when the caller cannot report obligatoriness")
    void reportsAnUntouchedChallengeAsUnknown() {
        givenCourseMember();
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any())).thenReturn(new PageImpl<>(List.of(studentId)));
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        givenCatalog(challengeId, otherChallengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "70.00")));

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(null, List.of(challengeId, otherChallengeId), null, null, null));

        assertThat(matrix.challenges()).hasSize(2);
        assertThat(matrix.challenges().get(0).mandatory()).isTrue();
        assertThat(matrix.challenges().get(1).mandatory()).isNull();
        assertThat(matrix.rows()).singleElement().satisfies(row -> {
            assertThat(row.finalScore()).isEqualByComparingTo("70.00");
            assertThat(row.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
            assertThat(row.cells()).hasSize(2);
            assertThat(row.cells().get(1).status()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
            assertThat(row.cells().get(1).countedScore()).isNull();
        });
    }

    @Test
    @DisplayName("A challenge left out of the reported mandatory set is optional")
    void treatsAChallengeLeftOutOfTheReportedMandatorySetAsOptional() {
        givenCourseMember();
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId),
                any())).thenReturn(new PageImpl<>(List.of(studentId)));
        givenCatalog(challengeId, otherChallengeId);
        when(attemptRepository.findGradeAttempts(any(),eq(courseId),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of());

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(null, List.of(challengeId, otherChallengeId), List.of(challengeId), null, null));

        assertThat(matrix.challenges().get(0).mandatory()).isTrue();
        assertThat(matrix.challenges().get(1).mandatory()).isFalse();
        assertThat(matrix.rows()).singleElement().satisfies(row -> {
            assertThat(row.status()).isEqualTo(CourseGradeStatus.NOT_STARTED);
            assertThat(row.finalScore()).isNull();
        });
    }

    @Test
    @DisplayName("A pending correction is counted and the grade stays IN_PROGRESS with the last score")
    void countsPendingCorrectionsAndReportsTheLatestActivity() {
        givenCourseMember();
        LocalDateTime firstActivity = LocalDateTime.of(2026, 10, 1, 10, 0);
        LocalDateTime lastActivity = LocalDateTime.of(2026, 10, 8, 18, 30);
        AttemptEntity graded = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStartedAt(firstActivity.minusMinutes(30)).withCompletedAt(firstActivity)
                .withSubmittedAt(firstActivity.minusMinutes(1)).build();
        AttemptEntity submitted = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(2).withIsMandatory(true).withEffectiveRetries(1).asSubmitted()
                .withStartedAt(lastActivity.minusMinutes(20)).withSubmittedAt(lastActivity).build();
        givenCatalog(challengeId);
        givenAttempts(List.of(graded, submitted), List.of(result(graded, "80.00")));

        CourseGradesResponse response = queries.getCourseGrades(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId), List.of(challengeId), null, null));

        assertThat(response.content()).singleElement().satisfies(grade -> {
            assertThat(grade.pendingCorrection()).isEqualTo(1);
            assertThat(grade.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
            assertThat(grade.finalScore()).isEqualByComparingTo("80.00");
            assertThat(grade.lastActivityAt()).isEqualTo(lastActivity);
        });
    }

    @Test
    @DisplayName("Challenge identifiers the catalog does not know are left out of the answer")
    void ignoresChallengeIdentifiersTheCatalogDoesNotKnow() {
        givenCourseMember();
        UUID unknownChallengeId = UUID.randomUUID();
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        givenCatalog(challengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "65.00")));

        CourseGradesResponse response = queries.getCourseGrades(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId, unknownChallengeId),
                        List.of(challengeId), null, null));

        assertThat(response.content()).singleElement()
                .extracting(CourseGradeResponse::challengesTotal).isEqualTo(1);
    }

    @Test
    @DisplayName("A student without attempts still gets a NOT_STARTED row when the roster asks for it")
    void includesStudentsWithoutAttempts() {
        givenCourseMember();
        givenCatalog(challengeId);
        when(attemptRepository.findGradeAttempts(any(),eq(courseId),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of());

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId), List.of(challengeId), null, null));

        assertThat(matrix.rows()).singleElement().satisfies(row -> {
            assertThat(row.status()).isEqualTo(CourseGradeStatus.NOT_STARTED);
            assertThat(row.finalScore()).isNull();
            assertThat(row.cells()).singleElement().satisfies(cell -> {
                assertThat(cell.status()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
                assertThat(cell.attemptsUsed()).isZero();
                assertThat(cell.pendingCorrection()).isFalse();
            });
        });
    }

    @Test
    @DisplayName("The requested rule and threshold override the configured defaults")
    void appliesTheRequestedRuleOverTheConfiguredDefault() {
        givenCourseMember();
        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED);
        AttemptEntity second = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(otherChallengeId).withChallengeVersionId(otherVersionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED).build();
        givenCatalog(challengeId, otherChallengeId);
        givenAttempts(List.of(first, second), List.of(result(first, "90.00"), result(second, "20.00")));

        CourseGradesResponse response = queries.getCourseGrades(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId, otherChallengeId),
                        List.of(challengeId), CourseGradeRule.AVERAGE_ALL, 50));

        assertThat(response.content()).singleElement().satisfies(grade -> {
            assertThat(grade.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
            assertThat(grade.approvalThreshold()).isEqualTo(50);
            assertThat(grade.finalScore()).isEqualByComparingTo("55.00");
            assertThat(grade.status()).isEqualTo(CourseGradeStatus.APPROVED);
        });
    }

    @Test
    @DisplayName("Student reads use configured policy even when the student also holds an admin role")
    void studentReadsUseConfiguredPolicy() {
        queries = new CourseGradeQueries(
                challengeRepository, challengeVersionRepository, attemptRepository, attemptResultRepository,
                new ProgressAccessPolicy(courseAccess, false),
                new ChallengeScoreResolver(new ProgressResultVisibility(challengeVersionRepository, Clock.systemUTC())),
                new CourseGradePolicy(CourseGradeRule.AVERAGE_ALL, 80),
                courseParameters,
                new ProgressTransactions(transactionManager));
        AttemptEntity first = attempt(1, AttemptStatus.COMPLETED);
        AttemptEntity second = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(otherChallengeId).withChallengeVersionId(otherVersionId)
                .withAttemptNumber(1).withIsMandatory(false).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED).build();
        givenCatalog(challengeId, otherChallengeId);
        givenAttempts(List.of(first, second), List.of(result(first, "90.00"), result(second, "60.00")));
        CourseGradeFilters filters = CourseGradeFilters.of(null, List.of(challengeId, otherChallengeId),
                List.of(challengeId), CourseGradeRule.AVERAGE_MANDATORY, 0);
        List<String> roles = List.of("ROLE_STUDENT", "ROLE_ADMIN");

        CourseGradeResponse grade = queries.getStudentGrade(studentId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, null, filters);
        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                studentId, roles, TestOrganizations.TEST_ORGANIZATION, courseId, null, filters);

        assertThat(grade.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(grade.approvalThreshold()).isEqualTo(80);
        assertThat(grade.finalScore()).isEqualByComparingTo("75.00");
        assertThat(grade.status()).isEqualTo(CourseGradeStatus.FAILED);
        assertThat(breakdown.rule()).isEqualTo(grade.rule());
        assertThat(breakdown.approvalThreshold()).isEqualTo(grade.approvalThreshold());
        assertThat(breakdown.finalScore()).isEqualByComparingTo(grade.finalScore());
        assertThat(breakdown.status()).isEqualTo(grade.status());
    }

    @Test
    @DisplayName("Student breakdown orders challenges by the date and time of the latest attempt")
    void studentBreakdownOrdersChallengesByLatestAttemptCreation() {
        AttemptEntity older = attempt(1, AttemptStatus.COMPLETED);
        older.setCreatedAt(LocalDateTime.of(2026, 10, 1, 9, 30));
        AttemptEntity newer = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(otherChallengeId).withChallengeVersionId(otherVersionId)
                .withAttemptNumber(1).withIsMandatory(false).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED).build();
        newer.setCreatedAt(LocalDateTime.of(2026, 10, 1, 15, 45));
        givenCatalog(challengeId, otherChallengeId);
        givenAttempts(List.of(older, newer), List.of(result(older, "90.00"), result(newer, "60.00")));
        CourseGradeFilters filters = CourseGradeFilters.of(null, List.of(challengeId, otherChallengeId), null, null, null);

        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, null, filters);

        assertThat(breakdown.challenges()).extracting(challenge -> challenge.challengeId())
                .containsExactly(otherChallengeId, challengeId);
    }

    @Test
    @DisplayName("The breakdown reports the experience and coins of the counted attempt")
    void breakdownReportsTheRewardsOfTheCountedAttempt() {
        AttemptEntity counted = attempt(1, AttemptStatus.COMPLETED);
        counted.setExperience(228);
        counted.setCoins(new BigDecimal("50.00"));
        AttemptEntity retried = attempt(2, AttemptStatus.COMPLETED);
        retried.setExperience(0);
        retried.setCoins(BigDecimal.ZERO);
        givenCatalog(challengeId);
        givenAttempts(List.of(counted, retried), List.of(result(counted, "91.00"), result(retried, "40.00")));

        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, null, mandatoryScope());

        assertThat(breakdown.challenges()).singleElement().satisfies(challenge -> {
            assertThat(challenge.countedAttemptId()).isEqualTo(counted.getId());
            assertThat(challenge.xp()).isEqualTo(228);
            assertThat(challenge.coins()).isEqualByComparingTo("50.00");
        });
    }

    @Test
    @DisplayName("A student sees their own breakdown with the pending attempt hidden")
    void hidesThePreliminaryAttemptFromTheStudentBreakdown() {
        AttemptEntity graded = attempt(1, AttemptStatus.COMPLETED);
        AttemptEntity pending = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(2).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.PENDING_MANUAL).build();
        givenCatalog(challengeId);
        givenAttempts(List.of(graded, pending), List.of(result(graded, "80.00"), result(pending, "95.00")));
        givenCourseMember();

        CourseGradeBreakdownResponse student = queries.getStudentGradeBreakdown(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, null, mandatoryScope());
        CourseGradeBreakdownResponse staff = queries.getStudentGradeBreakdown(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, studentId, mandatoryScope());

        assertThat(student.finalScore()).isEqualByComparingTo("80.00");
        assertThat(student.status()).isEqualTo(CourseGradeStatus.IN_PROGRESS);
        assertThat(student.challenges()).singleElement().satisfies(challenge -> {
            assertThat(challenge.countedScore()).isEqualByComparingTo("80.00");
            assertThat(challenge.status()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
            assertThat(challenge.pendingCorrection()).isTrue();
            assertThat(challenge.attempts()).hasSize(2);
            assertThat(challenge.attempts().get(1).score()).isNull();
            assertThat(challenge.attempts().get(1).verdict()).isNull();
        });
        assertThat(staff.challenges()).singleElement().satisfies(challenge -> {
            assertThat(challenge.attempts().get(1).score()).isEqualByComparingTo("95.00");
            // The challenge stays open while a manual grade is pending: the professor sees the
            // preliminary score, the student sees neither the score nor the attempt.
            assertThat(challenge.status()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
        });
    }

    @Test
    @DisplayName("A service reads the same commission grades a professor reads, without an assignment check")
    void serviceReadsTheGradesAProfessorReads() {
        givenCourseMember();
        when(courseAccess.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), any()))
                .thenReturn(new PageImpl<>(List.of(studentId)));
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        givenCatalog(challengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "90.00")));

        CourseGradesResponse forProfessor = queries.getCourseGrades(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope());
        CourseGradesResponse forService = queries.getCourseGradesForService(
                TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope());

        assertThat(forService.content()).usingRecursiveComparison().isEqualTo(forProfessor.content());
        assertThat(forService.rule()).isEqualTo(forProfessor.rule());
        assertThat(forService.approvalThreshold()).isEqualTo(forProfessor.approvalThreshold());
        assertThat(forService.content()).singleElement().satisfies(grade -> {
            assertThat(grade.studentId()).isEqualTo(studentId);
            assertThat(grade.finalScore()).isEqualByComparingTo("90.00");
        });
        verify(courseAccess).belongsToProfessor(professorId, courseId, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("A service cannot read a course of another organization, and nothing is read")
    void serviceCannotReadACourseOfAnotherOrganization() {
        when(courseAccess.belongsToOrganization(courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        assertThatThrownBy(() -> queries.getCourseGradesForService(
                TestOrganizations.TEST_ORGANIZATION, courseId, CourseGradeFilters.empty()))
                .isInstanceOf(CourseNotFoundException.class);

        verifyNoInteractions(attemptRepository, challengeRepository, challengeVersionRepository);
    }

    @Test
    @DisplayName("A role without course review permission is rejected before any read")
    void rejectsRolesWithoutCourseReviewPermissionBeforeReadingAnything() {
        assertThatThrownBy(() -> queries.getCourseGrades(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, CourseGradeFilters.empty()))
                .isInstanceOf(CourseAccessDeniedException.class);
        assertThatThrownBy(() -> queries.getCourseGradeMatrix(
                studentId, List.of("ROLE_UNKNOWN"), TestOrganizations.TEST_ORGANIZATION, courseId, CourseGradeFilters.empty()))
                .isInstanceOf(CourseAccessDeniedException.class);

        verifyNoInteractions(attemptRepository, challengeRepository, challengeVersionRepository);
    }

    @Test
    @DisplayName("A pending asynchronous attempt stays IN_PROGRESS without consuming the retry budget")
    void pendingAsyncAttemptDoesNotConsumeTheRetryBudget() {
        givenCourseMember();
        AttemptEntity pendingAsync = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.PROVISIONING)
                .withCountsTowardBudget(Boolean.FALSE).build();
        givenCatalog(challengeId);
        givenAttempts(List.of(pendingAsync), List.of());

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId), List.of(challengeId), null, null));

        assertThat(matrix.rows()).singleElement().satisfies(row -> {
            assertThat(row.finalScore()).isNull();
            assertThat(row.cells()).singleElement().satisfies(cell -> {
                assertThat(cell.status()).isEqualTo(ChallengeProgressStatus.IN_PROGRESS);
                assertThat(cell.attemptsUsed()).isZero();
                assertThat(cell.countedScore()).isNull();
            });
        });
    }

    @Test
    @DisplayName("An activated asynchronous attempt consumes the retry budget")
    void activatedAsyncAttemptCountsTowardTheBudget() {
        givenCourseMember();
        AttemptEntity activated = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withCountsTowardBudget(Boolean.TRUE).build();
        givenCatalog(challengeId);
        givenAttempts(List.of(activated), List.of(result(activated, "80.00")));

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId), List.of(challengeId), null, null));

        assertThat(matrix.rows()).singleElement().satisfies(row ->
                assertThat(row.cells()).singleElement().satisfies(cell -> {
                    assertThat(cell.status()).isEqualTo(ChallengeProgressStatus.COMPLETED);
                    assertThat(cell.attemptsUsed()).isEqualTo(1);
                    assertThat(cell.countedScore()).isEqualByComparingTo("80.00");
                }));
    }

    @Test
    @DisplayName("getCourseGradeSummary counts staff annulments, not technical cancellations")
    void summaryCountsStaffAnnulledAttemptsOnly() {
        givenCourseMember();
        when(attemptRepository.findDistinctStudentIdsByCourseId(TestOrganizations.TEST_ORGANIZATION, courseId))
                .thenReturn(List.of(studentId));
        AttemptEntity staffAnnulled = attempt(1, AttemptStatus.FAILED);
        staffAnnulled.setClosureReason("CANCELLED");
        staffAnnulled.setCountsTowardBudget(Boolean.FALSE);
        staffAnnulled.setStaffAnnulled(Boolean.TRUE);
        AttemptEntity technicalCancellation = attempt(2, AttemptStatus.FAILED);
        technicalCancellation.setClosureReason("CANCELLED");
        technicalCancellation.setCountsTowardBudget(Boolean.FALSE);
        givenCatalog(challengeId);
        givenAttempts(List.of(staffAnnulled, technicalCancellation), List.of());

        CourseGradeSummaryResponse summary = queries.getCourseGradeSummary(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope());

        assertThat(summary.challenges()).singleElement()
                .satisfies(challenge -> assertThat(challenge.annulledAttempts()).isEqualTo(1));
    }

    @Test
    @DisplayName("Explicit student ids beyond one roster block are processed in blocks of 200")
    void explicitStudentIdsAreProcessedInBlocks() {
        givenCourseMember();
        ChallengeEntity challenge = challenge(challengeId, ChallengeType.THEORETICAL);
        when(challengeRepository.findAllById(any())).thenReturn(List.of(challenge));
        when(challengeVersionRepository.findCurrentVersionsOf(any()))
                .thenReturn(List.of(version(challengeId, versionId, "A")));
        when(attemptRepository.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), any(),
                anyBoolean(), any())).thenReturn(List.of());
        List<Integer> blockSizes = new ArrayList<>();
        when(attemptRepository.findGradeAttempts(any(), eq(courseId), any(), any(), anyBoolean(), any()))
                .thenAnswer(invocation -> {
                    blockSizes.add(((java.util.Collection<?>) invocation.getArgument(2)).size());
                    return List.of();
                });
        List<UUID> students = Stream.generate(UUID::randomUUID).limit(450).toList();

        queries.getCourseGradeSummary(professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(students, List.of(challengeId), null, null, null));

        assertThat(blockSizes).containsExactly(200, 200, 50);
        verify(attemptRepository, never()).findDistinctStudentIdsByCourseId(any(), any());
    }

    @Test
    @DisplayName("The enrolled count completes the not started students of the inferred roster only")
    void enrolledCountAppliesToTheInferredRosterOnly() {
        givenCourseMember();
        when(attemptRepository.findDistinctStudentIdsByCourseId(TestOrganizations.TEST_ORGANIZATION, courseId))
                .thenReturn(List.of(studentId));
        AttemptEntity attempt = attempt(1, AttemptStatus.COMPLETED);
        givenCatalog(challengeId);
        givenAttempts(List.of(attempt), List.of(result(attempt, "90.00")));

        CourseGradeSummaryResponse inferred = queries.getCourseGradeSummary(professorId, PROFESSOR,
                TestOrganizations.TEST_ORGANIZATION, courseId, mandatoryScope().withEnrolledCount(5));
        CourseGradeSummaryResponse explicit = queries.getCourseGradeSummary(professorId, PROFESSOR,
                TestOrganizations.TEST_ORGANIZATION, courseId,
                CourseGradeFilters.of(List.of(studentId), List.of(challengeId), List.of(challengeId), null, null)
                        .withEnrolledCount(5));

        assertThat(inferred.students().total()).isEqualTo(5);
        assertThat(inferred.students().notStarted()).isEqualTo(4);
        assertThat(explicit.students().total()).isEqualTo(1);
        assertThat(explicit.students().notStarted()).isZero();
    }

    private CourseGradeFilters mandatoryScope() {
        return CourseGradeFilters.of(null, List.of(challengeId), List.of(challengeId), null, null);
    }

    // The catalog answers with the challenges it knows, titled in the order they are asked for, so
    // a matrix keeps a deterministic column order the assertions can pin.
    private void givenCatalog(UUID... challengeIds) {
        List<ChallengeEntity> challenges = new ArrayList<>();
        List<ChallengeVersionEntity> versions = new ArrayList<>();
        for (int index = 0; index < challengeIds.length; index++) {
            UUID id = challengeIds[index];
            UUID pinnedVersionId = challengeId.equals(id) ? versionId : otherVersionId;
            challenges.add(challenge(id, index == 0 ? ChallengeType.THEORETICAL : ChallengeType.PRACTICAL));
            versions.add(version(id, pinnedVersionId, String.valueOf((char) ('A' + index))));
        }
        when(challengeRepository.findAllById(any())).thenReturn(challenges);
        when(challengeVersionRepository.findCurrentVersionsOf(any())).thenReturn(versions);
    }

    private void givenAttempts(List<AttemptEntity> attempts, List<AttemptResultEntity> results) {
        List<CourseChallengeFlag> flags = attempts.stream().map(attempt -> {
            CourseChallengeFlag flag = mock(CourseChallengeFlag.class);
            when(flag.getChallengeId()).thenReturn(attempt.getChallengeId());
            when(flag.getMandatory()).thenReturn(Boolean.TRUE.equals(attempt.getIsMandatory()));
            return flag;
        }).toList();
        when(attemptRepository.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), any(), anyBoolean(), any())).thenReturn(flags);
        when(attemptRepository.findGradeAttempts(any(),eq(courseId),any(),any(),anyBoolean(),any()))
                .thenReturn(attempts);
        when(attemptResultRepository.findByAttemptIdIn(any())).thenReturn(results);
        when(challengeVersionRepository.findAllById(any())).thenReturn(List.of(
                version(challengeId, versionId, "A"),
                version(otherChallengeId, otherVersionId, "B")));
    }

    private void givenCourseMember() {
        when(courseAccess.belongsToProfessor(professorId, courseId, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
    }

    private AttemptEntity attempt(int number, AttemptStatus status) {
        return AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(number).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(status).build();
    }

    private static ChallengeEntity challenge(UUID id, ChallengeType type) {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id).type(type).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdAt(LocalDateTime.now()).createdBy(UUID.randomUUID()).build();
    }

    private static ChallengeVersionEntity version(UUID challengeId, UUID id, String title) {
        return ChallengeVersionEntity.builder()
                .id(id).challengeId(challengeId).versionNumber(1).title(title)
                .retries(1).approvalThreshold(60).countedAttempt(CountedAttempt.BEST)
                .build();
    }

    private static AttemptResultEntity result(AttemptEntity attempt, String score) {
        return AttemptResultEntityTestDataBuilder.anAttemptResult()
                .withAttemptId(attempt.getId()).asPassed(score).build();
    }


    @Test
    @DisplayName("answers empty roster when course has no students with attempts")
    void answersEmptyRosterWhenCourseHasNoStudents() {
        givenCourseMember();
        when(attemptRepository.findGradeStudents(eq(TestOrganizations.TEST_ORGANIZATION),eq(courseId),any())).thenReturn(new PageImpl<>(List.of()));
        when(attemptRepository.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), any(), anyBoolean(), any())).thenReturn(List.of());

        CourseGradesResponse response = queries.getCourseGrades(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, CourseGradeFilters.empty());

        assertThat(response.content()).isEmpty();
        assertThat(response.totalElements()).isZero();
    }

    @Test
    @DisplayName("breakdown handles challenges with no attempts from the student")
    void breakdownHandlesChallengesWithNoAttempts() {
        givenCourseMember();
        ChallengeEntity c1 = challenge(challengeId, ChallengeType.THEORETICAL);
        ChallengeVersionEntity v1 = version(challengeId, versionId, "Theoretical Challenge");
        when(attemptRepository.findGradeAttempts(eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(List.of(studentId)), any(),
                anyBoolean(), any()))
                .thenReturn(List.of());
        when(challengeRepository.findAllById(List.of(challengeId))).thenReturn(List.of(c1));
        when(challengeVersionRepository.findCurrentVersionsOf(List.of(challengeId))).thenReturn(List.of(v1));

        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                professorId, PROFESSOR, TestOrganizations.TEST_ORGANIZATION, courseId, studentId, CourseGradeFilters.of(null, List.of(challengeId), null, null, null));

        assertThat(breakdown.challenges()).hasSize(1);
        assertThat(breakdown.challenges().getFirst().attempts()).isEmpty();
        assertThat(breakdown.challenges().getFirst().xp()).isNull();
        assertThat(breakdown.challenges().getFirst().coins()).isNull();
    }

    @Test
    @DisplayName("getOwnAttemptHistory returns paged history and summary excluding hidden attempt rewards")
    void getOwnAttemptHistoryReturnsPagedHistoryAndSummary() {
        AttemptEntity graded = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withStartedAt(LocalDateTime.of(2026, 10, 10, 10, 0))
                .build();
        graded.setExperience(100);
        graded.setCoins(new BigDecimal("25.50"));

        AttemptEntity pending = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(2).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.PENDING_MANUAL)
                .withStartedAt(LocalDateTime.of(2026, 10, 11, 10, 0))
                .build();
        pending.setExperience(500);
        pending.setCoins(new BigDecimal("100.00"));

        givenCatalog(challengeId);
        givenAttempts(List.of(graded, pending), List.of(result(graded, "80.00"), result(pending, "95.00")));

        AttemptHistoryQuery query = new AttemptHistoryQuery(0, 8, null, null, null, challengeId);
        StudentAttemptHistoryResponse response = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, query);

        assertThat(response.success()).isTrue();
        assertThat(response.summary().xp()).isEqualTo(100);
        assertThat(response.summary().coins()).isEqualByComparingTo("25.50");
        assertThat(response.summary().studentId()).isEqualTo(studentId);
        assertThat(response.pagination().totalItems()).isEqualTo(1);
        assertThat(response.data()).hasSize(1);
        assertThat(response.focus()).isNotNull();
        assertThat(response.focus().found()).isTrue();
        assertThat(response.focus().page()).isZero();
        assertThat(response.focus().index()).isZero();
    }

    @Test
    @DisplayName("getOwnAttemptHistory summary rewards are the counted attempt's, like the breakdown rows")
    void getOwnAttemptHistorySummaryAddsOnlyTheRewardsOfTheCountedAttempt() {
        AttemptEntity counted = attempt(1, AttemptStatus.COMPLETED);
        counted.setExperience(228);
        counted.setCoins(new BigDecimal("50.00"));
        AttemptEntity retried = attempt(2, AttemptStatus.COMPLETED);
        retried.setExperience(40);
        retried.setCoins(new BigDecimal("10.00"));
        givenCatalog(challengeId);
        givenAttempts(List.of(counted, retried), List.of(result(counted, "91.00"), result(retried, "40.00")));

        StudentAttemptHistoryResponse response = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId,
                new AttemptHistoryQuery(0, 8, null, null, null, null));

        assertThat(response.data()).singleElement().satisfies(challenge ->
                assertThat(challenge.countedAttemptId()).isEqualTo(counted.getId()));
        assertThat(response.summary().xp()).isEqualTo(228);
        assertThat(response.summary().coins()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("getOwnAttemptHistory rejects unauthorized role before executing reads")
    void getOwnAttemptHistoryRejectsUnauthorizedRole() {
        AttemptHistoryQuery query = new AttemptHistoryQuery(0, 8, null, null, null, null);
        assertThatThrownBy(() -> queries.getOwnAttemptHistory(
                studentId, List.of("ROLE_UNKNOWN"), TestOrganizations.TEST_ORGANIZATION, courseId, query))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("getOwnAttemptHistory scopes attempts exclusively to authenticated student")
    void getOwnAttemptHistoryScopesExclusivelyToAuthenticatedStudent() {
        AttemptEntity studentAttempt = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withStartedAt(LocalDateTime.of(2026, 10, 10, 10, 0))
                .build();
        studentAttempt.setExperience(100);
        studentAttempt.setCoins(new BigDecimal("20.00"));

        AttemptEntity otherAttempt = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(otherStudentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withStartedAt(LocalDateTime.of(2026, 10, 10, 11, 0))
                .build();
        otherAttempt.setExperience(999);
        otherAttempt.setCoins(new BigDecimal("999.00"));

        givenCatalog(challengeId);
        givenAttempts(List.of(studentAttempt, otherAttempt),
                List.of(result(studentAttempt, "85.00"), result(otherAttempt, "100.00")));

        AttemptHistoryQuery query = new AttemptHistoryQuery(0, 8, null, null, null, null);
        StudentAttemptHistoryResponse response = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, query);

        assertThat(response.summary().studentId()).isEqualTo(studentId);
        assertThat(response.summary().xp()).isEqualTo(100);
        assertThat(response.summary().coins()).isEqualByComparingTo("20.00");
        assertThat(response.pagination().totalItems()).isEqualTo(1);
        assertThat(response.data()).singleElement().satisfies(ch -> {
            assertThat(ch.challengeId()).isEqualTo(challengeId);
            assertThat(ch.attempts()).singleElement().satisfies(att -> {
                assertThat(att.score()).isEqualByComparingTo("85.00");
            });
        });
    }

    @Test
    @DisplayName("getOwnAttemptHistory summary is identical across pages/filters and matches getStudentGradeBreakdown")
    void getOwnAttemptHistorySummaryMatchesBreakdownAndIsIndependentOfPaging() {
        ChallengeEntity c1 = challenge(challengeId, ChallengeType.THEORETICAL);
        ChallengeEntity c2 = challenge(otherChallengeId, ChallengeType.PRACTICAL);
        ChallengeVersionEntity v1 = version(challengeId, versionId, "Algoritmos 1");
        ChallengeVersionEntity v2 = version(otherChallengeId, otherVersionId, "Algoritmos 2");

        when(challengeRepository.findAllById(any())).thenReturn(List.of(c1, c2));
        when(challengeVersionRepository.findCurrentVersionsOf(any())).thenReturn(List.of(v1, v2));

        AttemptEntity att1 = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(challengeId).withChallengeVersionId(versionId)
                .withAttemptNumber(1).withIsMandatory(true).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withStartedAt(LocalDateTime.of(2026, 10, 10, 10, 0))
                .build();
        att1.setExperience(50);
        att1.setCoins(new BigDecimal("10.00"));

        AttemptEntity att2 = AttemptEntityTestDataBuilder.anAttempt()
                .withStudentId(studentId).withChallengeId(otherChallengeId).withChallengeVersionId(otherVersionId)
                .withAttemptNumber(1).withIsMandatory(false).withEffectiveRetries(1)
                .withStatus(AttemptStatus.COMPLETED)
                .withStartedAt(LocalDateTime.of(2026, 10, 10, 12, 0))
                .build();
        att2.setExperience(30);
        att2.setCoins(new BigDecimal("5.50"));

        givenAttempts(List.of(att1, att2), List.of(result(att1, "80.00"), result(att2, "40.00")));

        // Authoritative breakdown
        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, null, mandatoryScope());

        // Page 0 with pageSize 1
        AttemptHistoryQuery qPage0 = new AttemptHistoryQuery(0, 1, null, null, null, null);
        StudentAttemptHistoryResponse resPage0 = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, qPage0);

        // Page 1 with pageSize 1
        AttemptHistoryQuery qPage1 = new AttemptHistoryQuery(1, 1, null, null, null, null);
        StudentAttemptHistoryResponse resPage1 = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, qPage1);

        // Out-of-range page
        AttemptHistoryQuery qOutOfRange = new AttemptHistoryQuery(99, 1, null, null, null, null);
        StudentAttemptHistoryResponse resOutOfRange = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, qOutOfRange);

        // Filter matching 0 items
        AttemptHistoryQuery qEmpty = new AttemptHistoryQuery(0, 10, "NonExistentTitle", null, null, null);
        StudentAttemptHistoryResponse resEmpty = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, qEmpty);

        for (StudentAttemptHistoryResponse res : List.of(resPage0, resPage1, resOutOfRange, resEmpty)) {
            assertThat(res.summary().finalScore()).isEqualByComparingTo(breakdown.finalScore());
            assertThat(res.summary().status()).isEqualTo(breakdown.status());
            assertThat(res.summary().rule()).isEqualTo(breakdown.rule());
            assertThat(res.summary().approvalThreshold()).isEqualTo(breakdown.approvalThreshold());
            assertThat(res.summary().challengesTotal()).isEqualTo(breakdown.challenges().size());
            assertThat(res.summary().studentId()).isEqualTo(studentId);
            assertThat(res.summary().xp()).isEqualTo(80);
            assertThat(res.summary().coins()).isEqualByComparingTo("15.50");
        }

        assertThat(resPage0.data()).hasSize(1);
        assertThat(resPage1.data()).hasSize(1);
        assertThat(resOutOfRange.data()).isEmpty();
        assertThat(resEmpty.data()).isEmpty();
    }

    @Test
    @DisplayName("getOwnAttemptHistory with zero attempts returns empty data and zero totals with filled summary")
    void getOwnAttemptHistoryWithZeroAttemptsReturnsEmptyData() {
        AttemptHistoryQuery query = new AttemptHistoryQuery(0, 8, null, null, null, null);
        StudentAttemptHistoryResponse response = queries.getOwnAttemptHistory(
                studentId, STUDENT, TestOrganizations.TEST_ORGANIZATION, courseId, query);

        assertThat(response.data()).isEmpty();
        assertThat(response.pagination().totalItems()).isZero();
        assertThat(response.pagination().totalPages()).isZero();
        assertThat(response.summary().xp()).isZero();
        assertThat(response.summary().coins()).isEqualByComparingTo("0.00");
        assertThat(response.summary().studentId()).isEqualTo(studentId);
    }
}
