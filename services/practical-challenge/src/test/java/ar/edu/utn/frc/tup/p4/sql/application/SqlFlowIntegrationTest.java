package ar.edu.utn.frc.tup.p4.sql.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineItemVerdictEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptGrader;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.application.InvalidInlineAnswerException;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlCatalogReader;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The whole flow of an SQL attempt with the real services, the real engine and the real grader; only the
 * persistence, the freeze and Motor are replaced: open the attempt, try a script, autosave, submit, read the
 * result and see the event Motor receives.
 */
class SqlFlowIntegrationTest {

    private static final String ATTEMPT = "attempt-sql";

    private static final String STUDENT = "student-1";

    private static final String PROFESSOR = "teacher-1";

    private static final UUID VERSION_ID = UUID.randomUUID();

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String RIGHT = "SELECT e.name AS employee, d.name AS department FROM employee e "
            + "JOIN department d ON d.id = e.department_id WHERE e.salary > 1200 ORDER BY e.salary DESC, e.name";

    private static final String WRONG = RIGHT.replace("> 1200", ">= 1200");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final InlineItemVerdictJpaRepository verdicts = mock(InlineItemVerdictJpaRepository.class);

    private final InlineGradingVersionService versions = mock(InlineGradingVersionService.class);

    private final AttemptFreezeService freezes = mock(AttemptFreezeService.class);

    private final MotorCorrectionPublisher motor = mock(MotorCorrectionPublisher.class);

    private final EngineStubDataResolver stubs = mock(EngineStubDataResolver.class);

    private final List<InlineItemVerdictEntity> savedVerdicts = new ArrayList<>();

    private SqlExecutionGuard guard;

    private SqlAttemptService sql;

    private InlineAttemptService inline;

    private AttemptEntity attempt;

    private TestRequestIdentity requestIdentity;

    @BeforeEach
    void wiresTheRealServices() {
        requestIdentity = TestRequestIdentity.user(STUDENT, "STUDENT", ORGANIZATION_ID);
        SqlProperties properties = SqlTestProperties.enabled();
        guard = new SqlExecutionGuard(properties, SqlTestProperties.noRegistry());
        H2SqlEngine engine = new H2SqlEngine(guard, properties);
        SqlFeature feature = new SqlFeature(properties, new ToolchainRegistry(List.of(new JavaToolchainModule())));
        InlineAttemptGrader grader = new InlineAttemptGrader(attempts, verdicts, versions, motor);
        ReflectionTestUtils.setField(grader, "sqlGrader", new SqlGrader(new LocalSqlExecutionFixture(engine, properties)));
        inline = new InlineAttemptService(attempts, grader, versions, freezes, stubs,
                new TeachingCourseAccessPolicy(mock(TeachingMembershipPort.class)));
        ReflectionTestUtils.setField(inline, "sqlFeature", feature);
        sql = new SqlAttemptService(inline, new LocalSqlExecutionFixture(engine, properties),
                new SqlRunRateLimiter(properties, Clock.fixed(Instant.parse("2026-10-22T10:00:00Z"), ZoneOffset.UTC)),
                properties, new SqlVisibleTables(new LocalSqlExecutionFixture(engine, properties)));
        when(stubs.resolveFromBatchOrFallback(any(), eq("challenge-1"))).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Employees above the threshold").build());
        when(attempts.save(any())).thenAnswer(call -> call.getArgument(0));
        when(verdicts.save(any())).thenAnswer(call -> {
            savedVerdicts.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(verdicts.findAllByAttemptId(ATTEMPT)).thenAnswer(call -> List.copyOf(savedVerdicts));
        openAttempt(null, SqlFixtures.QUERY_JOIN);
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
        requestIdentity.close();
    }

    private void openAttempt(Instant deadline, String exercise) {
        openAttempt(deadline, exercise, null);
    }

    /**
     * Opens the attempt. A non-null {@code answerPath} is the file the key declares, so the answer lives
     * in the student repository and the attempt is the one answered in Git.
     */
    private void openAttempt(Instant deadline, String exercise, String answerPath) {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).organizationId(ORGANIZATION_ID)
                .inlineGradingVersionId(VERSION_ID)
                .answerSource(answerPath == null ? AttemptAnswerSource.INLINE : AttemptAnswerSource.GIT)
                .deadline(deadline).creationDatetime(Instant.now())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").userCreatorId(PROFESSOR)
                        .organizationId(ORGANIZATION_ID)
                        .statement("Write the query")
                        .challengeType(ChallengeTypeEntity.builder().id("sql-sql-query-v1").build()).build())
                .build();
        AnswerKey parsed = SqlFixtures.key(exercise);
        AnswerKey key = answerPath == null ? parsed : new AnswerKey(parsed.type(), parsed.scoringMode(), answerPath,
                parsed.bugs(), parsed.blanks(), parsed.sql());
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder().id(VERSION_ID)
                .practicalChallengeId("challenge-1").templateCommitSha("sha")
                .source(SqlFixtures.starter(exercise)).answerKey("{}").createdAt(Instant.now()).build();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(versions.find(VERSION_ID)).thenReturn(version);
        when(versions.answerKey(version)).thenReturn(key);
    }

    private void freezesOnSubmit() {
        when(freezes.freezeInline(ATTEMPT, null, null)).thenAnswer(call -> {
            attempt.recordSubmission(null);
            return attempt;
        });
    }

    @Test
    void theStudentOpensTriesAutosavesSubmitsAndReadsTheResult() {
        SqlAttemptViewResponse view = sql.view(ATTEMPT, STUDENT);
        assertThat(view.kind().name()).isEqualTo("QUERY");
        assertThat(view.title()).isEqualTo("Employees above the threshold");
        assertThat(view.schema()).contains("CREATE TABLE employee");
        assertThat(view.visibleDataset().id()).isEqualTo("visible");
        assertThat(view.visibleDataset().seed()).contains("Ana").doesNotContain("Gala");
        assertThat(view.visibleTables()).extracting(table -> table.name()).containsExactly("department", "employee");
        assertThat(view.visibleTables().get(1).rows()).hasSize(5);
        assertThat(view.visibleTables().toString()).contains("Ana").doesNotContain("Gala", "Fede", "Kira");
        assertThat(view.starter()).startsWith("-- Write your query here");
        assertThat(view.sql()).isNull();
        assertThat(view.revision()).isZero();
        assertThat(view.status()).isEqualTo("IN_PROGRESS");
        assertThat(view.limits().maxScriptChars()).isEqualTo(10_000);

        SqlRunResponse tried = sql.run(ATTEMPT, STUDENT, WRONG);
        assertThat(tried.status()).isEqualTo("OK");
        assertThat(tried.columns()).containsExactly("employee", "department");
        assertThat(tried.rowCount()).isEqualTo(4);
        assertThat(tried.rows().get(0)).containsExactly("Carla", "HR");
        assertThat(tried.durationMs()).isNotNegative();
        assertThat(attempt.getAnswerJson()).as("a trial run is not stored").isNull();
        verify(freezes, never()).freezeInline(any(), any(), any());

        var saved = inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, WRONG));
        assertThat(saved.revision()).isEqualTo(1);
        var fixed = inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(1, null, null, RIGHT));
        assertThat(fixed.revision()).isEqualTo(2);
        assertThat(sql.view(ATTEMPT, STUDENT).sql()).isEqualTo(RIGHT);

        freezesOnSubmit();
        InlineResultResponse result = inline.submit(ATTEMPT, STUDENT);

        assertThat(result.status()).isEqualTo("GRADED");
        assertThat(result.quality()).isEqualByComparingTo("100");
        assertThat(result.items()).extracting(InlineResultResponse.InlineItemResult::itemId)
                .containsExactly("visible", "hidden-1", "hidden-2");
        assertThat(result.items()).allSatisfy(item -> {
            assertThat(item.correct()).isTrue();
            assertThat(item.feedback().verdict()).isEqualTo(SqlDatasetFeedback.Verdict.MATCH);
        });
        verify(motor).publish(ATTEMPT, EngineCorrectionStatus.COMPLETED, new BigDecimal("100.00"), null);
        assertThat(inline.result(ATTEMPT, STUDENT).quality()).isEqualByComparingTo("100");
        assertThat(inline.result(ATTEMPT, PROFESSOR).items()).hasSize(3);
        assertThat(sql.view(ATTEMPT, STUDENT).status()).isEqualTo("SUBMITTED");
    }

    @Test
    void sandboxFailureLeavesTheSubmissionPendingUntilAnOwnerRetries() {
        inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, RIGHT));
        freezesOnSubmit();
        InlineAttemptGrader grader = (InlineAttemptGrader) ReflectionTestUtils.getField(inline, "grader");
        Object workingGrader = ReflectionTestUtils.getField(grader, "sqlGrader");
        SqlGrader unavailable = mock(SqlGrader.class);
        when(unavailable.grade(any(), any(), any(), any())).thenThrow(new SqlUnavailableException("Sandbox returned 503"));
        ReflectionTestUtils.setField(grader, "sqlGrader", unavailable);

        InlineResultResponse pending = inline.submit(ATTEMPT, STUDENT);

        assertThat(pending.status()).isEqualTo("PENDING_CORRECTION");
        assertThat(pending.quality()).isNull();
        assertThat(pending.pendingReason()).contains("Sandbox");
        assertThat(attempt.getStatus().name()).isEqualTo("SUBMITTED");
        verify(motor, never()).publish(any(), any(), any(), any());
        assertThatThrownBy(() -> inline.retrySqlCorrection(ATTEMPT, PROFESSOR))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        when(attempts.findPendingInlineCorrectionIds(any(), any())).thenReturn(List.of(ATTEMPT));
        assertThat(inline.pendingCorrectionIds(Instant.now(), 10)).containsExactly(ATTEMPT);

        ReflectionTestUtils.setField(grader, "sqlGrader", workingGrader);
        InlineResultResponse graded = inline.retrySqlCorrection(ATTEMPT, STUDENT);
        assertThat(graded.status()).isEqualTo("GRADED");
        assertThat(graded.quality()).isEqualByComparingTo("100");
    }

    @Test
    void theBoundedSweeperGradesAPendingSubmissionWithoutTheStudent() {
        inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, RIGHT));
        freezesOnSubmit();
        InlineAttemptGrader grader = (InlineAttemptGrader) ReflectionTestUtils.getField(inline, "grader");
        Object workingGrader = ReflectionTestUtils.getField(grader, "sqlGrader");
        SqlGrader unavailable = mock(SqlGrader.class);
        when(unavailable.grade(any(), any(), any(), any())).thenThrow(new SqlUnavailableException("Sandbox returned 503"));
        ReflectionTestUtils.setField(grader, "sqlGrader", unavailable);
        assertThat(inline.submit(ATTEMPT, STUDENT).status()).isEqualTo("PENDING_CORRECTION");

        ReflectionTestUtils.setField(grader, "sqlGrader", workingGrader);

        assertThat(inline.retryPendingCorrection(ATTEMPT)).isTrue();
        assertThat(inline.retryPendingCorrection(ATTEMPT)).isFalse();
        assertThat(inline.result(ATTEMPT, STUDENT).status()).isEqualTo("GRADED");
        verify(motor).publish(ATTEMPT, EngineCorrectionStatus.COMPLETED, new BigDecimal("100.00"), null);
    }

    @Test
    void aWrongScriptGetsAProportionalQualityAndFeedbackOnlyOnTheVisibleDataset() {
        inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, WRONG));
        freezesOnSubmit();

        InlineResultResponse result = inline.submit(ATTEMPT, STUDENT);

        assertThat(result.quality()).isEqualByComparingTo("33.33");
        SqlDatasetFeedback visible = result.items().get(0).feedback();
        assertThat(visible.verdict()).isEqualTo(SqlDatasetFeedback.Verdict.DIFFERS);
        assertThat(visible.expected().rows()).hasSize(3);
        assertThat(visible.actual().rows()).hasSize(4);
        SqlDatasetFeedback hidden = result.items().get(1).feedback();
        assertThat(hidden.expected()).isNull();
        assertThat(hidden.actual()).isNull();
        assertThat(result.items().get(2).correct()).isTrue();
        verify(motor).publish(eq(ATTEMPT), eq(EngineCorrectionStatus.COMPLETED), any(BigDecimal.class), eq(null));
        assertThat(savedVerdicts.get(0).getDetail()).contains("\"verdict\":\"DIFFERS\"");
    }

    @Test
    void aStudentWhoSavedNothingIsGradedZeroWhenTheDeadlinePasses() {
        Instant now = Instant.now();
        when(freezes.freezeInline(ATTEMPT, "AUTOSAVE", now)).thenAnswer(call -> {
            attempt.recordDeadlineFreeze(null, "AUTOSAVE", now);
            return attempt;
        });

        assertThat(inline.closeAtDeadline(ATTEMPT, now)).isTrue();

        assertThat(savedVerdicts).extracting(InlineItemVerdictEntity::isCorrect).containsOnly(false);
        verify(motor).publish(eq(ATTEMPT), eq(EngineCorrectionStatus.COMPLETED), any(BigDecimal.class), eq(null));
    }

    @Test
    void aTrialRunThatFailsIsAnAnswerNotAnError() {
        SqlRunResponse missing = sql.run(ATTEMPT, STUDENT, "SELECT * FROM nowhere");
        SqlRunResponse rejected = sql.run(ATTEMPT, STUDENT, "DROP TABLE employee");
        SqlRunResponse empty = sql.run(ATTEMPT, STUDENT, " ");

        assertThat(missing.status()).isEqualTo("ERROR");
        assertThat(missing.error().kind()).isEqualTo("SCRIPT_ERROR");
        assertThat(missing.error().message()).contains("not found");
        assertThat(missing.columns()).isNull();
        assertThat(rejected.error().kind()).isEqualTo("REJECTED");
        assertThat(rejected.error().message()).contains("not allowed");
        assertThat(empty.error().message()).isEqualTo("The script is empty");
    }

    @Test
    void aTrialRunOfADataExerciseShowsTheStateTheScriptLeaves() {
        openAttempt(null, SqlFixtures.DML_UPDATE);

        SqlRunResponse run = sql.run(ATTEMPT, STUDENT, "UPDATE employee SET salary = salary * 1.10 "
                + "WHERE department_id = (SELECT id FROM department WHERE name = 'IT')");

        assertThat(run.status()).isEqualTo("OK");
        assertThat(run.columns()).containsExactly("id", "name", "salary", "department_id");
        assertThat(run.rows().get(0).get(2)).isEqualTo(new BigDecimal("1100.00"));
        assertThat(run.rows().get(2).get(2)).isEqualTo(new BigDecimal("1500.00"));
    }

    @Test
    void stopsATrialRunThatTakesTooLongAndKeepsServing() {
        SqlRunResponse heavy = sql.run(ATTEMPT, STUDENT, "SELECT COUNT(*) FROM employee a, employee b, employee c, "
                + "employee d, employee e, employee f, employee g, employee h, employee i, employee j, employee k, "
                + "employee l, employee m, employee n");

        assertThat(heavy.status()).isEqualTo("ERROR");
        assertThat(heavy.error().kind()).isIn("TIMEOUT", "MEMORY");
        assertThat(sql.run(ATTEMPT, STUDENT, "SELECT COUNT(*) AS n FROM employee").status()).isEqualTo("OK");
    }

    @Test
    void limitsTheTrialRunsOfAStudentButNotTheirSaves() {
        SqlProperties tight = new SqlProperties(true, 4, 16, 5000, 3000, 10_000, 300, 512, 200, 1000, 20_000, 1000, 2, 8,
                2);
        H2SqlEngine tightEngine = new H2SqlEngine(guard, tight);
        SqlAttemptService limited = new SqlAttemptService(inline, new LocalSqlExecutionFixture(tightEngine, tight),
                new SqlRunRateLimiter(tight, Clock.fixed(Instant.parse("2026-10-22T10:00:00Z"), ZoneOffset.UTC)), tight,
                new SqlVisibleTables(new LocalSqlExecutionFixture(tightEngine, tight)));

        limited.run(ATTEMPT, STUDENT, "SELECT 1 AS a");
        limited.run(ATTEMPT, STUDENT, "SELECT 1 AS a");
        assertThatThrownBy(() -> limited.run(ATTEMPT, STUDENT, "SELECT 1 AS a"))
                .isInstanceOfSatisfying(SqlRateLimitedException.class,
                        limit -> assertThat(limit.getRetryAfterSeconds()).isEqualTo(60));

        assertThat(inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, "SELECT 1")).revision())
                .isEqualTo(1);
    }

    @Test
    void readsTheExerciseOfAnAttemptAnsweredInGitWithoutOpeningItsBrowserAnswer() {
        openAttempt(null, SqlFixtures.QUERY_JOIN, "solution.sql");

        // The exercise route of the browser serves it: this is what the desktop screen shows.
        SqlAttemptViewResponse view = sql.view(ATTEMPT, STUDENT);
        assertThat(view.title()).isEqualTo("Employees above the threshold");
        assertThat(view.schema()).contains("CREATE TABLE employee");
        assertThat(view.visibleDataset().seed()).contains("Ana").doesNotContain("Gala");
        assertThat(view.visibleTables()).extracting(table -> table.name()).containsExactly("department", "employee");
        assertThat(view.starter()).startsWith("-- Write your query here");
        assertThat(view.sql()).as("the answer is the file of the repository, not a row").isNull();
        assertThat(view.revision()).isZero();
        assertThat(view.status()).isEqualTo("IN_PROGRESS");

        SqlRunResponse tried = sql.run(ATTEMPT, STUDENT, WRONG);
        assertThat(tried.status()).isEqualTo("OK");
        assertThat(tried.rowCount()).isEqualTo(4);

        // The generic inline view and every write of the browser stay closed: that is what keeps it in the desktop.
        assertThatThrownBy(() -> inline.view(ATTEMPT, STUDENT)).isInstanceOfSatisfying(
                InlineAttemptConflictException.class,
                conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("not-inline-attempt"));
        assertThatThrownBy(() -> inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, RIGHT)))
                .isInstanceOfSatisfying(InlineAttemptConflictException.class,
                        conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("not-inline-attempt"));
        assertThat(attempt.getAnswerJson()).as("a trial run never stores the script").isNull();
        verify(freezes, never()).freezeInline(any(), any(), any());
    }

    @Test
    void keepsTheConflictsOfTheInlineFlow() {
        inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, RIGHT));

        assertThatThrownBy(() -> inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, WRONG)))
                .isInstanceOfSatisfying(InlineAttemptConflictException.class,
                        conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("stale-answer"));
        assertThatThrownBy(() -> inline.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(1, null, null, "x".repeat(10_001))))
                .isInstanceOf(InvalidInlineAnswerException.class);

        freezesOnSubmit();
        inline.submit(ATTEMPT, STUDENT);
        assertThatThrownBy(() -> inline.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(1, null, null, RIGHT)))
                .isInstanceOfSatisfying(InlineAttemptConflictException.class,
                        conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("attempt-frozen"));
        assertThatThrownBy(() -> sql.run(ATTEMPT, STUDENT, RIGHT)).isInstanceOfSatisfying(
                InlineAttemptConflictException.class,
                conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("attempt-frozen"));
    }

    @Test
    void aTrialRunAfterTheDeadlineIsRefused() {
        openAttempt(Instant.now().minusSeconds(5), SqlFixtures.QUERY_JOIN);

        assertThatThrownBy(() -> sql.run(ATTEMPT, STUDENT, RIGHT)).isInstanceOfSatisfying(
                InlineAttemptConflictException.class,
                conflict -> assertThat(conflict.getCode().legacySlug()).isEqualTo("deadline-passed"));
        assertThat(sql.view(ATTEMPT, STUDENT).deadline()).isNotNull();
    }

    @Test
    void anotherStudentCanNotReadOrTryTheAttempt() {
        assertThatThrownBy(() -> sql.view(ATTEMPT, "intruder")).isNotNull();
        assertThatThrownBy(() -> sql.run(ATTEMPT, "intruder", RIGHT)).isNotNull();
        verify(motor, never()).publish(any(), any(), any(), any());
    }

    @Test
    void anAttemptThatIsNotSqlIsRefused() {
        AnswerKey bug = new AnswerKey(ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_HUNTING, null, null,
                List.of(new ar.edu.utn.frc.tup.p4.inline.domain.BugEntry("b", new ar.edu.utn.frc.tup.p4.inline.domain
                        .LineRange(1, 1), null)), List.of());
        InlineGradingVersionEntity version = versions.find(VERSION_ID);
        when(versions.answerKey(version)).thenReturn(bug);

        assertThatThrownBy(() -> sql.run(ATTEMPT, STUDENT, RIGHT)).isInstanceOf(InlineAttemptConflictException.class)
                .hasMessageContaining("not an SQL attempt");
    }

    @Test
    void whileTheFlagIsOffTheAttemptCanNotBeOpenedOrTried() {
        SqlProperties off = new SqlProperties(false, 4, 16, 5000, 3000, 10_000, 300, 512, 200, 1000, 20_000, 1000, 30, 8,
                2);
        ReflectionTestUtils.setField(inline, "sqlFeature",
                new SqlFeature(off, new ToolchainRegistry(List.of(new JavaToolchainModule()))));

        assertThatThrownBy(() -> sql.view(ATTEMPT, STUDENT)).isInstanceOfSatisfying(UnsupportedLanguageException.class,
                unsupported -> assertThat(unsupported.getLanguage()).isEqualTo("SQL"));
        assertThatThrownBy(() -> sql.run(ATTEMPT, STUDENT, RIGHT)).isInstanceOf(UnsupportedLanguageException.class);
        assertThatThrownBy(() -> inline.view(ATTEMPT, STUDENT)).isInstanceOf(UnsupportedLanguageException.class);
    }
}
