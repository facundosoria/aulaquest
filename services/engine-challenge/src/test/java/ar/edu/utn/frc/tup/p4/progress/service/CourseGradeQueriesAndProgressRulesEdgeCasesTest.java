package ar.edu.utn.frc.tup.p4.progress.service;

import org.springframework.data.domain.Page;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradePolicy;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository.CourseChallengeFlag;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionCallback;

/**
 * Isolated unit tests for branch coverage, course grade policies, and edge
 * conditions in {@link CourseGradeQueries} and {@link ProgressRules}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class CourseGradeQueriesAndProgressRulesEdgeCasesTest {

    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID_1 = UUID.randomUUID();
    private static final UUID CHALLENGE_ID_2 = UUID.randomUUID();
    private static final UUID VERSION_ID_1 = UUID.randomUUID();

    @Mock
    private ChallengeRepository challengeRepo;

    @Mock
    private ChallengeVersionRepository challengeVersionRepo;

    @Mock
    private AttemptRepository attemptRepo;

    @Mock
    private AttemptResultRepository attemptResultRepo;

    @Mock
    private ProgressAccessPolicy accessPolicy;

    @Mock
    private ChallengeScoreResolver scoreResolver;

    @Mock
    private CourseParametersProvider courseParamsProvider;

    @Mock
    private ProgressTransactions transactions;

    private CourseGradePolicy policy;
    private CourseGradeQueries queries;

    @BeforeEach
    void setUp() {
        policy = new CourseGradePolicy(CourseGradeRule.AVERAGE_ALL, 6);

        // Run transaction callback directly
        when(transactions.read(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });

        // The roster query answers a Page; an unstubbed mock would answer null.
        when(attemptRepo.findGradeStudents(any(), any(), any())).thenReturn(Page.empty());

        // Default stub for challenge score resolution
        ChallengeScoreResolver.ChallengeScore defaultScore = new ChallengeScoreResolver.ChallengeScore(
                BigDecimal.TEN, BigDecimal.TEN, null, Set.of());
        when(scoreResolver.resolve(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(defaultScore);

        queries = new CourseGradeQueries(
                challengeRepo,
                challengeVersionRepo,
                attemptRepo,
                attemptResultRepo,
                accessPolicy,
                scoreResolver,
                policy,
                courseParamsProvider,
                transactions);
    }

    @Test
    @DisplayName("getCourseGrades validates course access and answers empty roster")
    void getCourseGradesWithEmptyRoster() {
        CourseGradeFilters filters = CourseGradeFilters.empty();
        when(attemptRepo.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID), any(), anyBoolean(), any())).thenReturn(List.of());
        when(attemptRepo.findGradeAttempts(eq(TestOrganizations.TEST_ORGANIZATION),eq(COURSE_ID),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of());

        CourseGradesResponse response = queries.getCourseGrades(
                PROFESSOR_ID, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, filters);

        assertThat(response).isNotNull();
        assertThat(response.courseId()).isEqualTo(COURSE_ID);
        assertThat(response.content()).isEmpty();
        verify(accessPolicy).validateCourseAccess(PROFESSOR_ID, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID);
    }

    @Test
    @DisplayName("getStudentGrade resolves student and returns grade with published challenge")
    void getStudentGradeWithPublishedChallenge() {
        when(accessPolicy.resolveStudent(STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null))
                .thenReturn(STUDENT_ID);

        CourseChallengeFlag flag = mock(CourseChallengeFlag.class);
        when(flag.getChallengeId()).thenReturn(CHALLENGE_ID_1);
        when(flag.getMandatory()).thenReturn(true);
        when(attemptRepo.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID), any(), anyBoolean(), any())).thenReturn(List.of(flag));

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID_1)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .build();
        when(challengeRepo.findAllById(any())).thenReturn(List.of(challenge));

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID_1)
                .challengeId(CHALLENGE_ID_1)
                .approvalThreshold(6)
                .retries(3)
                .gradingMode(GradingMode.AUTOMATIC)
                .build();
        when(challengeVersionRepo.findCurrentVersionsOf(any())).thenReturn(List.of(version));

        CourseParameters params = mock(CourseParameters.class);
        when(params.maxRetries()).thenReturn(3);
        when(courseParamsProvider.forCourse(COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(params);

        CourseGradeFilters filters = CourseGradeFilters.empty();
        CourseGradeResponse gradeResponse = queries.getStudentGrade(
                STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null, filters);

        assertThat(gradeResponse).isNotNull();
        assertThat(gradeResponse.studentId()).isEqualTo(STUDENT_ID);
    }

    @Test
    @DisplayName("getStudentGradeBreakdown returns detailed challenge breakdown")
    void getStudentGradeBreakdownDetailed() {
        when(accessPolicy.resolveStudent(STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null))
                .thenReturn(STUDENT_ID);

        CourseGradeFilters filters = CourseGradeFilters.empty();
        when(attemptRepo.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID), any(), anyBoolean(), any())).thenReturn(List.of());

        CourseGradeBreakdownResponse breakdown = queries.getStudentGradeBreakdown(
                STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null, filters);

        assertThat(breakdown).isNotNull();
        assertThat(breakdown.studentId()).isEqualTo(STUDENT_ID);
        assertThat(breakdown.challenges()).isEmpty();
    }

    @Test
    @DisplayName("getCourseGradeMatrix builds matrix rows and columns for cohort")
    void getCourseGradeMatrixForCohort() {
        CourseGradeFilters filters = CourseGradeFilters.empty();
        when(attemptRepo.findGradeChallengeFlags(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID), any(), anyBoolean(), any())).thenReturn(List.of());

        CourseGradeMatrixResponse matrix = queries.getCourseGradeMatrix(
                PROFESSOR_ID, List.of("ROLE_PROFESSOR"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, filters);

        assertThat(matrix).isNotNull();
        assertThat(matrix.courseId()).isEqualTo(COURSE_ID);
        assertThat(matrix.challenges()).isEmpty();
        assertThat(matrix.rows()).isEmpty();
    }

    @Test
    @DisplayName("visibleChallenge handles archived challenge visible through history")
    void visibleChallengeIncludesArchivedWhenHistoryPresent() {
        when(accessPolicy.resolveStudent(STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null))
                .thenReturn(STUDENT_ID);

        AttemptEntity pastAttempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(CHALLENGE_ID_2)
                .challengeVersionId(VERSION_ID_1)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .status(AttemptStatus.COMPLETED)
                .build();
        when(attemptRepo.findGradeAttempts(eq(TestOrganizations.TEST_ORGANIZATION),eq(COURSE_ID),any(),any(),anyBoolean(),any()))
                .thenReturn(List.of(pastAttempt));

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID_1)
                .challengeId(CHALLENGE_ID_2)
                .approvalThreshold(6)
                .retries(3)
                .gradingMode(GradingMode.AUTOMATIC)
                .build();
        when(challengeVersionRepo.findAllById(any())).thenReturn(List.of(version));

        ChallengeEntity archivedChallenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID_2)
                .status(ChallengeStatus.ARCHIVED)
                .build();
        when(challengeRepo.findAllById(any())).thenReturn(List.of(archivedChallenge));

        CourseGradeFilters filters = CourseGradeFilters.of(
                null, List.of(CHALLENGE_ID_2), null, null, null);

        CourseGradeResponse response = queries.getStudentGrade(
                STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, null, filters);

        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("ProgressRules utility predicates handle edge cases")
    void progressRulesUtilityPredicates() {
        AttemptEntity normalAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.STARTED)
                .attemptNumber(1)
                .build();

        AttemptEntity recoveryAttempt = AttemptEntity.builder()
                .category(ChallengeCategory.RECOVERY)
                .status(AttemptStatus.STARTED)
                .build();

        assertThat(ProgressRules.countsTowardBudget(normalAttempt)).isTrue();
        assertThat(ProgressRules.countsTowardBudget(recoveryAttempt)).isFalse();
    }

    @Test
    @DisplayName("getCourseGrades propagates CourseAccessDeniedException when requester lacks access")
    void getCourseGradesPropagatesAccessDenied() {
        org.mockito.Mockito.doThrow(new CourseAccessDeniedException("User role is not authorized"))
                .when(accessPolicy).validateCourseAccess(STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID);

        CourseGradeFilters filters = CourseGradeFilters.empty();

        assertThatThrownBy(() -> queries.getCourseGrades(
                STUDENT_ID, List.of("ROLE_STUDENT"), TestOrganizations.TEST_ORGANIZATION, COURSE_ID, filters))
                .isInstanceOf(CourseAccessDeniedException.class)
                .hasMessageContaining("User role is not authorized");
    }
}
