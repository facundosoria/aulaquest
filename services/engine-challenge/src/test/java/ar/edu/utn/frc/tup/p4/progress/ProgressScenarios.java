package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeProgressEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeProgressRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Shared HTTP and committed-state scenarios run against one implementation at a time. */
@AutoConfigureMockMvc
abstract class ProgressScenarios {
    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PROFESSOR = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID AUTHOR = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final long PROJECTION_READ_DELAY_MS = 300L;
    private static final String PROGRESS_ROUTE = "/api/engine-challenge/courses/%s/progress";
    private static final String HISTORY_ROUTE = "/api/engine-challenge/challenges/%s/attempts";
    private static final String COURSE_ATTEMPTS_ROUTE = "/api/engine-challenge/courses/%s/challenges/%s/attempts";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forName("progress_scenarios");

    @Autowired MockMvc http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @MockitoSpyBean ChallengeProgressRepository progress;
    @MockitoBean CourseAccessClient courses;
    @MockitoBean CourseParametersProvider parameters;
    @Autowired PlatformTransactionManager transactionManager;

    abstract void updateProgress(UUID studentId, UUID challengeId, UUID courseId, UUID updatedBy);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("app.progress.student-course-check.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
        reset(courses);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(courses.belongsToStudent(STUDENT, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        when(courses.belongsToOrganization(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        // The prospective ceiling does not bind here: min(version retries, 10) keeps the version value.
        when(parameters.forCourse(COURSE, TestOrganizations.TEST_ORGANIZATION)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return ProgressParametersFixtures.cohort(10);
        });
    }

    @Test
    void streakHistoryExposesCompletionTimeForDeferredGradingOrder() {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        LocalDateTime day = LocalDateTime.of(2026, 10, 30, 0, 0);
        AttemptEntity deferred = attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, day.plusHours(8), day.plusHours(14));
        deferred.setSubmittedAt(day.plusHours(9));
        attempts.saveAndFlush(deferred);
        result(deferred, AcademicResultStatus.PASSED, "80.00");
        AttemptEntity immediate = attempt(challengeId, currentVersion(challengeId), 2, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, day.plusHours(12), day.plusHours(13));
        immediate.setSubmittedAt(day.plusHours(12));
        attempts.saveAndFlush(immediate);
        result(immediate, AcademicResultStatus.PASSED, "80.00");

        var history = attempts.findGradedHistoryForStreaks(COURSE, STUDENT);
        assertThat(history).extracting(AttemptRepository.GradedAttemptHistoryItem::getCompletedAt)
                .containsExactly(day.plusHours(14), day.plusHours(13));
        assertThat(history.stream().max(Comparator.comparing(
                (AttemptRepository.GradedAttemptHistoryItem row) -> row.getCompletedAt() == null
                        ? row.getSubmittedAt() : row.getCompletedAt()))
                .orElseThrow().getAttemptId()).isEqualTo(deferred.getId());
    }

    @Test
    void anonymousRequestsRemainUnauthorizedForProgressAndHistory() throws Exception {
        http.perform(get(PROGRESS_ROUTE.formatted(COURSE)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.title").value("Not authenticated"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("A valid identity is required for this request."));
        http.perform(get(HISTORY_ROUTE.formatted(UUID.randomUUID())).param("courseId", COURSE.toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"));
    }

    @Test
    void progressPagingReturnsRequestedSliceAndGlobalTotals() throws Exception {
        challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 1, null);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("page", "1").param("size", "1"),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void publishedChallengesRemainInTheCatalogAcrossPages() throws Exception {
        UUID global = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        UUID future = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);

        for (String page : List.of("0", "1")) {
            http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("page", page).param("size", "1"),
                    STUDENT, "STUDENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.length()").value(1))
                    .andExpect(jsonPath("$.total_elements").value(2))
                    .andExpect(jsonPath("$.total_pages").value(2));
        }
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].challenge_id", containsInAnyOrder(global.toString(), future.toString())));
    }

    @Test
    void afterCloseResultsStayHiddenFromTheStudentUntilTheDueDate() throws Exception {
        // G09-HU45: AFTER_CLOSE masks results until due_date in every student view (06-H1).
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        version.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        version.setDueDate(LocalDateTime.now().plusHours(1));
        versions.saveAndFlush(version);
        LocalDateTime start = LocalDateTime.now().minusHours(2);
        result(attempt(challengeId, version, 1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED,
                start, start.plusHours(1)), AcademicResultStatus.PASSED, "86.00");

        http.perform(user(get(HISTORY_ROUTE.formatted(challengeId)).param("courseId", COURSE.toString()),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].score").value((Object) null))
                .andExpect(jsonPath("$[0].verdict").value((Object) null));
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].best_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].counted_score").value((Object) null));

        http.perform(user(get(HISTORY_ROUTE.formatted(challengeId)).param("courseId", COURSE.toString())
                .param("studentId", STUDENT.toString()), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].score").value(86.00))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"));
    }

    @Test
    void aPendingManualGradeKeepsThePreliminaryResultPrivateFromTheStudentButNotFromTheProfessor() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        LocalDateTime start = LocalDateTime.now().minusHours(2);
        AttemptEntity pending = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.PENDING_MANUAL, start, null);
        result(pending, AcademicResultStatus.PASSED, "86.00");

        http.perform(user(get(HISTORY_ROUTE.formatted(challengeId)).param("courseId", COURSE.toString()),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].score").value((Object) null))
                .andExpect(jsonPath("$[0].verdict").value((Object) null));
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].best_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].counted_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"));

        http.perform(user(get(HISTORY_ROUTE.formatted(challengeId)).param("courseId", COURSE.toString())
                .param("studentId", STUDENT.toString()), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].score").value(86.00))
                .andExpect(jsonPath("$[0].verdict").value("PASSED"));
    }

    @Test
    void annulledPreliminaryManualResultDoesNotCompleteProgress() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 0, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        LocalDateTime start = LocalDateTime.now().minusHours(2);
        AttemptEntity annulled = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.PENDING_MANUAL, start, null);
        result(annulled, AcademicResultStatus.PASSED, "86.00");

        // The annulment keeps the preliminary corrector result for audit only.
        annulled.setStatus(AttemptStatus.FAILED);
        annulled.setClosureReason("CANCELLED");
        annulled.setCompletedAt(start.plusHours(1));
        attempts.saveAndFlush(annulled);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(0))
                .andExpect(jsonPath("$.content[0].best_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].counted_score").value((Object) null));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.FAILED);
    }

    @Test
    void pendingManualPreliminaryResultDoesNotFeedStaffBestOrCountedScores() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        AttemptEntity pending = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.PENDING_MANUAL, LocalDateTime.now().minusHours(1), null);
        result(pending, AcademicResultStatus.PASSED, "86.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("studentId", STUDENT.toString()),
                PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].best_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].counted_score").value((Object) null));
    }

    @Test
    void theProfessorsOverrideReplacesThePreliminaryResultAndBecomesVisibleOnceTheAttemptCloses() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        LocalDateTime start = LocalDateTime.now().minusHours(2);
        AttemptEntity attempt = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.PENDING_MANUAL, start, null);
        result(attempt, AcademicResultStatus.PASSED, "86.00");

        // the professor overrides the corrector's preliminary 86 with a final 40 and closes the attempt
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(start.plusHours(1));
        attempts.saveAndFlush(attempt);
        AttemptResultEntity stored = results.findFirstByAttemptId(attempt.getId()).orElseThrow();
        stored.setScore(new BigDecimal("40.00"));
        stored.setStatus(AcademicResultStatus.FAILED);
        results.saveAndFlush(stored);

        http.perform(user(get(HISTORY_ROUTE.formatted(challengeId)).param("courseId", COURSE.toString()),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].score").value(40.00))
                .andExpect(jsonPath("$[0].verdict").value("FAILED"));
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].best_score").value(40.00));
    }

    @Test
    void progressGetUsesGlobalPublishedCatalogAndCommitsProjectionWithoutAttempts() throws Exception {
        UUID published = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        challenge(ChallengeType.THEORETICAL, ChallengeStatus.DRAFT, 1, null);
        challenge(ChallengeType.PRACTICAL, ChallengeStatus.ARCHIVED, 1, LocalDateTime.now());

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.student_id").value(STUDENT.toString()))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].challenge_id").value(published.toString()))
                .andExpect(jsonPath("$.content[0].status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(0))
                .andExpect(jsonPath("$.content[0].attempts_left").value(3));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, published, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(projection.getCreatedBy()).isEqualTo(STUDENT);
        assertThat(projection.getCreatedAt()).isNotNull();
        assertThat(projection.getUpdatedAt()).isNotNull();
    }

    @Test
    void retryBudgetStaysFrozenWhilePriorAttemptKeepsItsPinnedResult() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 0, null);
        ChallengeVersionEntity original = currentVersion(challengeId);
        ChallengeVersionEntity revised = version(challengeId, 2, 3);
        ChallengeEntity row = challenges.findById(challengeId).orElseThrow();
        row.setCurrentVersion(2);
        challenges.saveAndFlush(row);
        AttemptEntity previous = attempt(challengeId, original, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now());
        result(previous, AcademicResultStatus.FAILED, "57.25");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                // The series froze zero retries with its first attempt; the new version does not reset it.
                .andExpect(jsonPath("$.content[0].attempts_left").value(0))
                .andExpect(jsonPath("$.content[0].best_score").value(57.25));

        assertThat(attempts.findById(previous.getId()).orElseThrow().getChallengeVersionId())
                .isEqualTo(original.getId());
        assertThat(revised.getRetries()).isEqualTo(3);
    }

    @Test
    void academicProgressFiltersRecoveryKeepsLlmAndPendingPrecedesEarlierPass() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity current = currentVersion(challengeId);
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity passed = attempt(challengeId, current, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(4), now.minusHours(3));
        AttemptEntity pending = attempt(challengeId, current, 2, ChallengeCategory.NORMAL,
                AttemptStatus.STARTED, now.minusMinutes(3), null);
        AttemptEntity recovery = attempt(challengeId, current, null, ChallengeCategory.RECOVERY,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        AttemptEntity llm = attempt(challengeId, current, null, ChallengeCategory.LLM,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        result(passed, AcademicResultStatus.PASSED, "82.00");
        result(recovery, AcademicResultStatus.PASSED, "100.00");
        result(llm, AcademicResultStatus.PASSED, "99.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                // The LLM pass feeds the grade but spends no NORMAL retry; RECOVERY never counts.
                .andExpect(jsonPath("$.content[0].attempts_used").value(2))
                .andExpect(jsonPath("$.content[0].attempts_left").value(1))
                .andExpect(jsonPath("$.content[0].best_score").value(99.00));
    }

    @Test
    void pendingManualGradeAttemptIsReportedAsInProgress() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 2, null);
        attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.PENDING_MANUAL, LocalDateTime.now().minusHours(1), null);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1));
    }

    @Test
    void completedNormalAttemptWithoutPendingCommitsCompletedProjection() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        AttemptEntity passed = attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        result(passed, AcademicResultStatus.PASSED, "80.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(2))
                .andExpect(jsonPath("$.content[0].best_score").value(80.00));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(projection.getAttemptsUsed()).isEqualTo(1);
        assertThat(projection.getAttemptsLeft()).isEqualTo(2);
    }

    @Test
    void exhaustedNormalFailureCommitsFailedProjection() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 0, null);
        AttemptEntity failed = attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        result(failed, AcademicResultStatus.FAILED, "35.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(0))
                .andExpect(jsonPath("$.content[0].best_score").value(35.00));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.FAILED);
        assertThat(projection.getAttemptsLeft()).isZero();
    }

    @Test
    void failedNormalAttemptWithRetriesLeftRemainsInProgress() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        AttemptEntity failed = attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        result(failed, AcademicResultStatus.FAILED, "35.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(2))
                .andExpect(jsonPath("$.content[0].best_score").value(35.00));
    }

    @Test
    void recoveryPassCannotCompleteExhaustedNormalProgress() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 0, null);
        ChallengeVersionEntity current = currentVersion(challengeId);
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity normal = attempt(challengeId, current, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(4), now.minusHours(3));
        AttemptEntity recovery = attempt(challengeId, current, null, ChallengeCategory.RECOVERY,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        result(normal, AcademicResultStatus.FAILED, "35.00");
        result(recovery, AcademicResultStatus.PASSED, "100.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(0))
                .andExpect(jsonPath("$.content[0].best_score").value(35.00));
    }

    @Test
    void llmPassCompletesExhaustedNormalProgressWithoutSpendingTheBudget() throws Exception {
        UUID challengeId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 0, null);
        ChallengeVersionEntity current = currentVersion(challengeId);
        LocalDateTime now = LocalDateTime.now();
        AttemptEntity normal = attempt(challengeId, current, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(4), now.minusHours(3));
        AttemptEntity recovery = attempt(challengeId, current, null, ChallengeCategory.RECOVERY,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        AttemptEntity llm = attempt(challengeId, current, null, ChallengeCategory.LLM,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        result(normal, AcademicResultStatus.FAILED, "35.00");
        result(recovery, AcademicResultStatus.PASSED, "100.00");
        result(llm, AcademicResultStatus.PASSED, "99.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(0))
                .andExpect(jsonPath("$.content[0].best_score").value(99.00));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(
                TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    void completedStatusRemainsUnderLastRuleWhenLastAttemptFails() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        version.setCountedAttempt(CountedAttempt.LAST);
        versions.saveAndFlush(version);

        LocalDateTime now = LocalDateTime.now();
        // Primer intento: aprobado con 85.00
        AttemptEntity first = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(3), now.minusHours(2));
        result(first, AcademicResultStatus.PASSED, "85.00");

        // Segundo intento: desaprobado con 40.00
        AttemptEntity second = attempt(challengeId, version, 2, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        result(second, AcademicResultStatus.FAILED, "40.00");

        // El progreso del curso refleja:
        // - status: COMPLETED (la acreditacion academica es irreversible segun G09-HU10/HU41)
        // - best_score: 85.00 (el mayor puntaje nominal)
        // - counted_score: 40.00 (la nota del ultimo intento segun regla LAST)
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].best_score").value(85.00))
                .andExpect(jsonPath("$.content[0].counted_score").value(40.00))
                .andExpect(jsonPath("$.content[0].attempts_used").value(2))
                .andExpect(jsonPath("$.content[0].attempts_left").value(1));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
    }

    @Test
    void lastRuleDoesNotDiscloseAnAttemptHiddenUntilItsDueDate() throws Exception {
        // G09-HU45: LAST selects the hidden latest attempt and keeps it undisclosed until due_date;
        // the earlier visible attempt stays in the history but never stands in for it, not even as best_score.
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity visibleVersion = currentVersion(challengeId);
        ChallengeVersionEntity hiddenVersion = version(challengeId, 2, 2);
        hiddenVersion.setCountedAttempt(CountedAttempt.LAST);
        hiddenVersion.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        hiddenVersion.setDueDate(LocalDateTime.now().plusHours(1));
        versions.saveAndFlush(hiddenVersion);
        ChallengeEntity challenge = challenges.findById(challengeId).orElseThrow();
        challenge.setCurrentVersion(2);
        challenges.saveAndFlush(challenge);

        LocalDateTime now = LocalDateTime.now();
        AttemptEntity visible = attempt(challengeId, visibleVersion, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(3), now.minusHours(2));
        AttemptEntity hidden = attempt(challengeId, hiddenVersion, 2, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, now.minusHours(2), now.minusHours(1));
        result(visible, AcademicResultStatus.PASSED, "85.00");
        result(hidden, AcademicResultStatus.FAILED, "40.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].best_score").value((Object) null))
                .andExpect(jsonPath("$.content[0].counted_score").value((Object) null));
    }

    @Test
    void missingCurrentVersionKeepsTheFrozenSeriesRetries() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        AttemptEntity failed = attempt(challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        result(failed, AcademicResultStatus.FAILED, "35.00");
        ChallengeEntity row = challenges.findById(challengeId).orElseThrow();
        row.setCurrentVersion(null);
        challenges.saveAndFlush(row);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Challenge " + challengeId))
                // The frozen allowance survives a missing current version instead of falling back to zero.
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(2))
                .andExpect(jsonPath("$.content[0].best_score").value(35.00));
    }

    @Test
    void adminRolePrecedesProfessorAndStudentWhenResolvingIdentity() throws Exception {
        UUID otherStudent = UUID.randomUUID();
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("studentId", otherStudent.toString()),
                STUDENT, "STUDENT,PROFESSOR,ADMIN"))
                .andExpect(status().isOk());
        verifyNoInteractions(courses);
    }

    @Test
    void studentCannotReadProgressForAnotherCourse() throws Exception {
        UUID otherCourse = UUID.randomUUID();

        http.perform(user(get(PROGRESS_ROUTE.formatted(otherCourse)), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        verify(courses).belongsToStudent(STUDENT, otherCourse, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void professorRequiresTargetAndUsesCoursesAssignmentForBothProgressAndHistory() throws Exception {
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        verify(courses).belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION);

        reset(courses);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        http.perform(user(get(HISTORY_ROUTE.formatted(UUID.randomUUID())).param("courseId", COURSE.toString())
                .param("studentId", STUDENT.toString()), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk());
        verify(courses).belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION);

        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        reset(courses);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("studentId", STUDENT.toString()),
                PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden());
        assertThat(progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEmpty();
    }

    @Test
    void gestorRequiresTargetAndUsesCoursesAssignmentForBothProgressAndHistory() throws Exception {
        UUID gestor = UUID.randomUUID();
        when(courses.belongsToProfessor(gestor, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        http.perform(user(get(HISTORY_ROUTE.formatted(UUID.randomUUID())).param("courseId", COURSE.toString())
                .param("studentId", STUDENT.toString()), gestor, "GESTOR"))
                .andExpect(status().isOk());
        verify(courses).belongsToProfessor(gestor, COURSE, TestOrganizations.TEST_ORGANIZATION);

        http.perform(user(get(HISTORY_ROUTE.formatted(UUID.randomUUID()))
                .param("cursoId", COURSE.toString())
                .param("alumnoId", STUDENT.toString()), gestor, "GESTOR"))
                .andExpect(status().isOk());

        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        reset(courses);
        when(courses.belongsToProfessor(gestor, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param("studentId", STUDENT.toString()),
                gestor, "GESTOR"))
                .andExpect(status().isForbidden());
        assertThat(progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEmpty();
    }

    @Test
    void historyWithoutCourseAndAdminTargetFallbackRemainCompatible() throws Exception {
        http.perform(user(get(HISTORY_ROUTE.formatted(UUID.randomUUID())), STUDENT, "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray()).andExpect(jsonPath("$").isEmpty());

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), PROFESSOR, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(PROFESSOR.toString()));
    }

    @Test
    void invalidPaginationIsRejectedAsAValidationFailure() throws Exception {
        for (String[] invalid : List.of(new String[] {"page", "-1"}, new String[] {"size", "0"},
                new String[] {"size", "49"})) {
            http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)).param(invalid[0], invalid[1]),
                            STUDENT, "STUDENT"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM challenge_progress", Long.class)).isZero();
    }

    @Test
    void historyRetainsTypeSpecificDurationAndClosureReasonSuppressesScore() throws Exception {
        UUID practicalId = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 0, null);
        UUID theoreticalId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 0, null);
        ChallengeVersionEntity practicalVersion = currentVersion(practicalId);
        ChallengeVersionEntity theoreticalVersion = currentVersion(theoreticalId);
        LocalDateTime start = LocalDateTime.of(2026, 9, 26, 12, 0);
        AttemptEntity practical = attempt(practicalId, practicalVersion, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, start, start.plusHours(4));
        practical.setSubmittedAt(start.plusMinutes(2));
        practical.setResolutionDurationSeconds(119L);
        practical.setIsLate(true);
        attempts.saveAndFlush(practical);
        AttemptEntity exceptional = attempt(practicalId, practicalVersion, 2, ChallengeCategory.NORMAL,
                AttemptStatus.FAILED, start.plusHours(5), start.plusHours(6));
        exceptional.setClosureReason("TIMEOUT");
        exceptional.setResolutionDurationSeconds(null);
        attempts.saveAndFlush(exceptional);
        AttemptEntity theoretical = attempt(theoreticalId, theoreticalVersion, 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, start, start.plusHours(4));
        theoretical.setResolutionDurationSeconds(119L);
        attempts.saveAndFlush(theoretical);
        result(exceptional, AcademicResultStatus.PASSED, "99.00");

        http.perform(user(get(HISTORY_ROUTE.formatted(practicalId)).param("courseId", COURSE.toString()),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].duration_minutes").value(1))
                .andExpect(jsonPath("$[0].submitted_at").value("2026-09-26T12:02:00"))
                .andExpect(jsonPath("$[0].late").value(true))
                .andExpect(jsonPath("$[1].duration_minutes").value(60))
                .andExpect(jsonPath("$[1].score").value((Object) null))
                .andExpect(jsonPath("$[1].verdict").value((Object) null))
                .andExpect(jsonPath("$[1].closure_reason").value("TIMEOUT"));
        http.perform(user(get(HISTORY_ROUTE.formatted(theoreticalId)).param("courseId", COURSE.toString()),
                STUDENT, "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].duration_minutes").value(240));
    }

    @Test
    void projectionCreationJoinsCallerTransactionAndRollsBackOnCallerFailure() {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            updateProgress(STUDENT, challengeId, COURSE, STUDENT);
            throw new IllegalStateException("force caller rollback");
        })).isInstanceOf(IllegalStateException.class).hasMessage("force caller rollback");

        assertThat(progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isEmpty();
    }

    @Test
    void concurrentProjectionCreationIsSerializedByTheScopeLock() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 1, null);
        attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        CyclicBarrier start = new CyclicBarrier(2);
        doAnswer(invocation -> {
            Object result = mockingDetails(progress).getMockCreationSettings().getDefaultAnswer().answer(invocation);
            // Without the lock the other writer reads the same missing projection meanwhile and collides.
            Thread.sleep(PROJECTION_READ_DELAY_MS);
            return result;
        }).when(progress).findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return updateOutcome(challengeId);
            });
            var second = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return updateOutcome(challengeId);
            });
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactly("committed", "committed");
        } finally {
            reset(progress);
        }

        assertThat(progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE)).isPresent();
        assertThat(progress.count()).isEqualTo(1);
    }

    private String updateOutcome(UUID challengeId) {
        try {
            updateProgress(STUDENT, challengeId, COURSE, STUDENT);
            return "committed";
        } catch (RuntimeException failure) {
            Throwable cause = failure;
            while (cause != null && !(cause instanceof DataIntegrityViolationException)) {
                cause = cause.getCause();
            }
            if (cause == null) {
                throw failure;
            }
            return "duplicate";
        }
    }

    @Test
    void assignedProfessorCanListCourseChallengeAttempts() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        UUID otherStudent = UUID.randomUUID();

        AttemptEntity firstAttempt = attempt(challengeId, version, 1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED,
                LocalDateTime.parse("2026-10-09T10:00:00"), LocalDateTime.parse("2026-10-09T10:30:00"));
        result(firstAttempt, AcademicResultStatus.PASSED, "90.00");

        AttemptEntity secondAttempt = attemptForStudent(otherStudent, challengeId, version, 1, ChallengeCategory.NORMAL,
                AttemptStatus.STARTED, LocalDateTime.parse("2026-10-09T11:00:00"), null);

        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].attempt_id").value(secondAttempt.getId().toString()))
                .andExpect(jsonPath("$[0].student_id").value(otherStudent.toString()))
                .andExpect(jsonPath("$[0].status").value("STARTED"))
                .andExpect(jsonPath("$[0].score").doesNotExist())
                .andExpect(jsonPath("$[1].attempt_id").value(firstAttempt.getId().toString()))
                .andExpect(jsonPath("$[1].student_id").value(STUDENT.toString()))
                .andExpect(jsonPath("$[1].status").value("COMPLETED"))
                .andExpect(jsonPath("$[1].score").value(90.00))
                .andExpect(jsonPath("$[1].verdict").value("PASSED"));
    }

    @Test
    void unassignedProfessorReceivesForbiddenForCourseChallengeAttempts() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentReceivesForbiddenForCourseChallengeAttempts() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanListCourseChallengeAttemptsWithoutCourseAssignment() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        attempt(challengeId, version, 1, ChallengeCategory.NORMAL, AttemptStatus.STARTED,
                LocalDateTime.parse("2026-10-09T10:00:00"), null);

        UUID admin = UUID.randomUUID();
        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), admin, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void assignedGestorCanListCourseChallengeAttempts() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);
        attempt(challengeId, version, 1, ChallengeCategory.NORMAL, AttemptStatus.STARTED,
                LocalDateTime.parse("2026-10-09T10:00:00"), null);

        UUID gestor = UUID.randomUUID();
        when(courses.belongsToProfessor(gestor, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), gestor, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void unassignedGestorReceivesForbiddenForCourseChallengeAttempts() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        UUID gestor = UUID.randomUUID();
        when(courses.belongsToProfessor(gestor, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(false);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId)), gestor, "GESTOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void filterCourseChallengeAttemptsByStatus() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        ChallengeVersionEntity version = currentVersion(challengeId);

        AttemptEntity completed = attempt(challengeId, version, 1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED,
                LocalDateTime.parse("2026-10-09T10:00:00"), LocalDateTime.parse("2026-10-09T10:30:00"));
        result(completed, AcademicResultStatus.PASSED, "85.00");

        attempt(challengeId, version, 2, ChallengeCategory.NORMAL, AttemptStatus.STARTED,
                LocalDateTime.parse("2026-10-09T11:00:00"), null);

        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, challengeId) + "?status=COMPLETED"),
                PROFESSOR, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].attempt_id").value(completed.getId().toString()))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));
    }

    @Test
    void nonExistentChallengeReturnsNotFoundForCourseAttempts() throws Exception {
        UUID unknownChallenge = UUID.randomUUID();
        when(courses.belongsToProfessor(PROFESSOR, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);

        http.perform(user(get(COURSE_ATTEMPTS_ROUTE.formatted(COURSE, unknownChallenge)), PROFESSOR, "PROFESSOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void readingProgressAgainDoesNotRewriteAnUnchangedProjection() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk());
        LocalDateTime lastChange = LocalDateTime.of(2026, 1, 1, 0, 0);
        jdbc.update("UPDATE challenge_progress SET updated_at = ? WHERE challenge_id = ?",
                Timestamp.valueOf(lastChange), challengeId);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("NOT_STARTED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(0))
                .andExpect(jsonPath("$.content[0].attempts_left").value(3));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.NOT_STARTED);
        assertThat(projection.getUpdatedAt()).isEqualTo(lastChange);
    }

    @Test
    void aNewAttemptIsStillWrittenToTheProjectionOnTheNextRead() throws Exception {
        UUID challengeId = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2, null);
        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("NOT_STARTED"));
        LocalDateTime lastChange = LocalDateTime.of(2026, 1, 1, 0, 0);
        jdbc.update("UPDATE challenge_progress SET updated_at = ? WHERE challenge_id = ?",
                Timestamp.valueOf(lastChange), challengeId);
        AttemptEntity passed = attempt(challengeId, currentVersion(challengeId), 1, ChallengeCategory.NORMAL,
                AttemptStatus.COMPLETED, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        result(passed, AcademicResultStatus.PASSED, "75.00");

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].attempts_used").value(1))
                .andExpect(jsonPath("$.content[0].attempts_left").value(2))
                .andExpect(jsonPath("$.content[0].best_score").value(75.00));

        ChallengeProgressEntity projection = progress.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseId(TestOrganizations.TEST_ORGANIZATION,
                STUDENT, challengeId, COURSE).orElseThrow();
        assertThat(projection.getStatus()).isEqualTo(ChallengeProgressStatus.COMPLETED);
        assertThat(projection.getAttemptsUsed()).isEqualTo(1);
        assertThat(projection.getAttemptsLeft()).isEqualTo(2);
        assertThat(projection.getUpdatedAt()).isAfter(lastChange);
    }

    @Test
    void everyChallengeOnThePageUsesItsOwnCurrentVersion() throws Exception {
        UUID first = challenge(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 0, null);
        UUID second = challenge(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 1, null);
        version(second, 2, 4);
        ChallengeEntity revised = challenges.findById(second).orElseThrow();
        revised.setCurrentVersion(2);
        challenges.saveAndFlush(revised);

        http.perform(user(get(PROGRESS_ROUTE.formatted(COURSE)), STUDENT, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[?(@.challenge_id == '%s')].title".formatted(first),
                        containsInAnyOrder("Challenge 1")))
                .andExpect(jsonPath("$.content[?(@.challenge_id == '%s')].attempts_left".formatted(first),
                        containsInAnyOrder(1)))
                .andExpect(jsonPath("$.content[?(@.challenge_id == '%s')].title".formatted(second),
                        containsInAnyOrder("Challenge 2")))
                .andExpect(jsonPath("$.content[?(@.challenge_id == '%s')].attempts_left".formatted(second),
                        containsInAnyOrder(5)));
    }

    private AttemptEntity attemptForStudent(UUID studentId, UUID challengeId, ChallengeVersionEntity version, Integer number,
            ChallengeCategory category, AttemptStatus status, LocalDateTime startedAt, LocalDateTime completedAt) {
        UUID id = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).studentId(studentId).challengeId(challengeId)
                .challengeVersionId(version.getId()).courseId(COURSE).category(category)
                .effectiveRetries(version.getRetries()).attemptNumber(number)
                .status(status).authorizationRef("authorization-" + id).startedAt(startedAt)
                .completedAt(completedAt).createdBy(studentId).createdAt(startedAt).build();
        return attempts.saveAndFlush(attempt);
    }

    private UUID challenge(ChallengeType type, ChallengeStatus status, int retries, LocalDateTime archivedAt) {
        UUID id = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).authorId(AUTHOR).type(type).status(status)
                .currentVersion(1).createdBy(AUTHOR).createdAt(LocalDateTime.now()).archivedAt(archivedAt).build();
        challenges.saveAndFlush(challenge);
        version(id, 1, retries);
        return id;
    }

    private ChallengeVersionEntity version(UUID challengeId, int number, int retries) {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(number).title("Challenge " + number)
                .difficulty(ChallengeDifficulty.MEDIUM).retries(retries)
                .approvalThreshold(60).mandatory(true).createdBy(AUTHOR).createdAt(LocalDateTime.now()).build();
        return versions.saveAndFlush(version);
    }

    private ChallengeVersionEntity currentVersion(UUID challengeId) {
        return versions.findByChallengeIdAndVersionNumber(challengeId,
                challenges.findById(challengeId).orElseThrow().getCurrentVersion()).orElseThrow();
    }

    private AttemptEntity attempt(UUID challengeId, ChallengeVersionEntity version, Integer number,
            ChallengeCategory category, AttemptStatus status, LocalDateTime startedAt, LocalDateTime completedAt) {
        UUID id = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).studentId(STUDENT).challengeId(challengeId)
                .challengeVersionId(version.getId()).courseId(COURSE).category(category)
                .effectiveRetries(version.getRetries()).attemptNumber(number)
                .status(status).authorizationRef("authorization-" + id).startedAt(startedAt)
                .completedAt(completedAt).createdBy(STUDENT).createdAt(startedAt).build();
        return attempts.saveAndFlush(attempt);
    }

    private void result(AttemptEntity attempt, AcademicResultStatus status, String score) {
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt.getId())
                .status(status).score(new BigDecimal(score)).idempotencyKey("key-" + attempt.getId())
                .createdBy(STUDENT).createdAt(LocalDateTime.now()).build());
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID userId, String roles) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
