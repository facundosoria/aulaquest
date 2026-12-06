package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineItemVerdictEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptGrader;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.sql.application.LocalSqlExecutionFixture;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;
import ar.edu.utn.frc.tup.p4.sql.application.SqlGrader;
import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The close of an SQL attempt answered in Git with the real services, the real engine and the real grader; only the
 * persistence, the freeze, the repository and Motor are replaced. It proves that the grade comes from the snapshot
 * of the frozen commit: what is pushed afterwards, or read again, changes nothing.
 */
class SqlGitFlowIntegrationTest {

    private static final String ATTEMPT = "attempt-sql-git";

    private static final String STUDENT = "student-1";

    private static final String PATH = "solution.sql";

    private static final String HEAD = "a".repeat(40);

    private static final String LATER_HEAD = "b".repeat(40);

    private static final UUID VERSION_ID = UUID.randomUUID();

    private static final String RIGHT = "SELECT e.name AS employee, d.name AS department FROM employee e "
            + "JOIN department d ON d.id = e.department_id WHERE e.salary > 1200 ORDER BY e.salary DESC, e.name";

    private static final String WRONG = RIGHT.replace("> 1200", ">= 1200");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final InlineItemVerdictJpaRepository verdicts = mock(InlineItemVerdictJpaRepository.class);

    private final InlineGradingVersionService versions = mock(InlineGradingVersionService.class);

    private final AttemptFreezeService freezes = mock(AttemptFreezeService.class);

    private final MotorCorrectionPublisher motor = mock(MotorCorrectionPublisher.class);

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    private final AttemptSqlAnswerSnapshotJpaRepository snapshots = mock(AttemptSqlAnswerSnapshotJpaRepository.class);

    private final Map<String, AttemptSqlAnswerSnapshotEntity> savedSnapshots = new HashMap<>();

    private final List<InlineItemVerdictEntity> savedVerdicts = new ArrayList<>();

    private final Map<String, List<WorkspaceFile>> repository = new HashMap<>();

    private SqlExecutionGuard guard;

    private InlineAttemptGrader grader;

    private SqlGitSubmissionService submissions;

    private SqlGitRegradeService regrades;

    private AttemptEntity attempt;

    @BeforeEach
    void wiresTheRealServices() {
        SqlProperties properties = SqlTestProperties.enabled();
        guard = new SqlExecutionGuard(properties, SqlTestProperties.noRegistry());
        H2SqlEngine engine = new H2SqlEngine(guard, properties);
        grader = new InlineAttemptGrader(attempts, verdicts, versions, motor);
        ReflectionTestUtils.setField(grader, "sqlGrader", new SqlGrader(new LocalSqlExecutionFixture(engine, properties)));
        ReflectionTestUtils.setField(grader, "sqlSnapshots", snapshots);
        TransactionTemplate transactions = new TransactionTemplate(mock(PlatformTransactionManager.class));
        submissions = new SqlGitSubmissionService(workspace, freezes, snapshots, grader,
                new SqlGitExchangeSupport(versions), transactions);
        regrades = new SqlGitRegradeService(attempts, verdicts, grader);

        when(attempts.save(any())).thenAnswer(call -> call.getArgument(0));
        when(verdicts.save(any())).thenAnswer(call -> {
            savedVerdicts.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(verdicts.findAllByAttemptId(ATTEMPT)).thenAnswer(call -> List.copyOf(savedVerdicts));
        doAnswer(call -> {
            savedVerdicts.removeAll(call.<List<InlineItemVerdictEntity>>getArgument(0));
            return null;
        }).when(verdicts).deleteAll(any(Iterable.class));
        when(snapshots.saveAndFlush(any())).thenAnswer(call -> {
            AttemptSqlAnswerSnapshotEntity snapshot = call.getArgument(0);
            savedSnapshots.put(snapshot.getAttemptId(), snapshot);
            return snapshot;
        });
        when(snapshots.findById(anyString())).thenAnswer(call -> Optional.ofNullable(
                savedSnapshots.get(call.<String>getArgument(0))));
        when(workspace.getFilesForAttempt(eq(ATTEMPT), anyString())).thenAnswer(call -> repository.getOrDefault(
                call.<String>getArgument(1), List.of()));
        openAttempt();
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
    }

    private void openAttempt() {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).inlineGradingVersionId(VERSION_ID)
                .answerSource(AttemptAnswerSource.GIT).creationDatetime(Instant.now())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("teacher-1")
                        .statement("Write the query")
                        .challengeType(ChallengeTypeEntity.builder().id("sql-sql-query-v1").build()).build())
                .build();
        AnswerKey queryKey = SqlFixtures.key(SqlFixtures.QUERY_JOIN);
        AnswerKey key = new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.PROPORTIONAL, PATH, List.of(), List.of(),
                queryKey.sql());
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder().id(VERSION_ID)
                .practicalChallengeId("challenge-1").templateCommitSha("sha").source("-- starter")
                .answerKey("{}").createdAt(Instant.now()).build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(versions.find(VERSION_ID)).thenReturn(version);
        when(versions.answerKey(version)).thenReturn(key);
    }

    private void freezesOnSubmit() {
        when(freezes.freezeSqlGit(ATTEMPT, HEAD, null, null)).thenAnswer(call -> {
            attempt.recordSubmission(HEAD);
            return attempt;
        });
    }

    private InlineResultResponse result() {
        return grader.result(attempt);
    }

    @Test
    void submittingFreezesTheCommitStoresTheSnapshotAndGradesIt() {
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT)));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        AttemptSqlAnswerSnapshotEntity snapshot = savedSnapshots.get(ATTEMPT);
        assertThat(snapshot.getCommitSha()).isEqualTo(HEAD);
        assertThat(snapshot.getAnswerPath()).isEqualTo(PATH);
        assertThat(snapshot.getOutcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
        assertThat(snapshot.getScript()).isEqualTo(RIGHT);
        assertThat(snapshot.getBlobSha()).hasSize(40);
        assertThat(snapshot.getHeadSource()).isNull();
        assertThat(result().status()).isEqualTo("GRADED");
        assertThat(result().quality()).isEqualByComparingTo("100");
    }

    @Test
    void aPushAfterTheFreezeChangesNeitherTheGradeNorTheRegrade() {
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT)));
        freezesOnSubmit();
        submissions.submit(attempt, HEAD);
        assertThat(result().quality()).isEqualByComparingTo("100");

        // The student keeps pushing after submitting: neither the frozen commit nor a new one changes anything.
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, WRONG)));
        repository.put(LATER_HEAD, List.of(new WorkspaceFile(PATH, WRONG)));
        regrades.regrade(ATTEMPT);

        assertThat(savedSnapshots.get(ATTEMPT).getScript()).isEqualTo(RIGHT);
        assertThat(result().quality()).isEqualByComparingTo("100");
        assertThat(result().items()).hasSize(3).allSatisfy(item -> assertThat(item.correct()).isTrue());
        verify(workspace).getFilesForAttempt(eq(ATTEMPT), anyString());
    }

    @Test
    void aWrongAnswerGetsAProportionalGrade() {
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, WRONG)));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        assertThat(result().quality()).isEqualByComparingTo("33.33");
    }

    @Test
    void aMissingFileGradesAsEmptyAndIsAcademicNotAnInfrastructureFailure() {
        repository.put(HEAD, List.of(new WorkspaceFile("README.md", "# x")));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        assertThat(savedSnapshots.get(ATTEMPT).getOutcome()).isEqualTo(SqlAnswerOutcome.MISSING);
        assertThat(savedSnapshots.get(ATTEMPT).getScript()).isEmpty();
        assertThat(result().status()).isEqualTo("GRADED");
        assertThat(result().quality()).isEqualByComparingTo("0");
    }

    @Test
    void anOversizedFileGradesAsEmptyWithItsOutcome() {
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT + " ".repeat(10_001))));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        assertThat(savedSnapshots.get(ATTEMPT).getOutcome()).isEqualTo(SqlAnswerOutcome.TOO_LARGE);
        assertThat(result().quality()).isEqualByComparingTo("0");
    }

    @Test
    void anUnreachableRepositoryFreezesNothingAndStoresNothing() {
        when(workspace.getFilesForAttempt(eq(ATTEMPT), anyString()))
                .thenThrow(new ProviderTransientException("provider down"));

        assertThatThrownBy(() -> submissions.submit(attempt, HEAD)).isInstanceOf(ProviderTransientException.class);

        verify(freezes, never()).freezeSqlGit(any(), any(), any(), any());
        assertThat(savedSnapshots).isEmpty();
        assertThat(savedVerdicts).isEmpty();
        assertThat(attempt.getSubmissionDatetime()).isNull();
    }

    @Test
    void aSymlinkAtTheAnswerPathFreezesWithItsOutcomeAndGradesAsEmpty() {
        // The provider decodes a symlink as the text of its target: here a valid answer that must not be graded.
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT)));
        when(workspace.listAttemptTree(ATTEMPT, HEAD)).thenReturn(
                List.of(new GitTreeEntry(PATH, GitTreeEntry.MODE_SYMLINK, GitTreeEntry.TYPE_BLOB, 12L, "a1")));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        assertThat(savedSnapshots.get(ATTEMPT).getOutcome()).isEqualTo(SqlAnswerOutcome.SYMLINK);
        assertThat(savedSnapshots.get(ATTEMPT).getScript()).isEmpty();
        assertThat(result().quality()).isEqualByComparingTo("0");
    }

    @Test
    void aSubmoduleAtTheAnswerPathFreezesWithItsOutcomeAndGradesAsEmpty() {
        when(workspace.listAttemptTree(ATTEMPT, HEAD)).thenReturn(
                List.of(new GitTreeEntry(PATH, GitTreeEntry.MODE_SUBMODULE, "commit", null, "b1")));
        freezesOnSubmit();

        submissions.submit(attempt, HEAD);

        assertThat(savedSnapshots.get(ATTEMPT).getOutcome()).isEqualTo(SqlAnswerOutcome.SUBMODULE);
        assertThat(result().quality()).isEqualByComparingTo("0");
    }

    @Test
    void aSecondSubmitLosesTheRaceWithoutASecondSnapshot() {
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT)));
        freezesOnSubmit();
        submissions.submit(attempt, HEAD);
        org.mockito.Mockito.doThrow(new AttemptAlreadyExecutedException(ATTEMPT)).when(freezes)
                .freezeSqlGit(ATTEMPT, HEAD, null, null);

        assertThatThrownBy(() -> submissions.submit(attempt, HEAD)).isInstanceOf(AttemptAlreadyExecutedException.class);

        verify(snapshots, org.mockito.Mockito.times(1)).saveAndFlush(any());
    }

    @Test
    void theDeadlineFreezesTheLastSavedCommitAndLeavesWhatWasNotSavedOut() {
        Instant now = Instant.now();
        repository.put(HEAD, List.of(new WorkspaceFile(PATH, RIGHT)));
        when(freezes.freezeSqlGit(ATTEMPT, HEAD, "PROVIDER_HEAD", now)).thenAnswer(call -> {
            attempt.recordDeadlineFreeze(HEAD, "PROVIDER_HEAD", now);
            return attempt;
        });

        submissions.closeAtDeadline(attempt, HEAD, "PROVIDER_HEAD", now);

        assertThat(savedSnapshots.get(ATTEMPT).getHeadSource()).isEqualTo("PROVIDER_HEAD");
        assertThat(savedSnapshots.get(ATTEMPT).getCommitSha()).isEqualTo(HEAD);
        assertThat(result().quality()).isEqualByComparingTo("100");
        assertThat(attempt.isFrozenByDeadline()).isTrue();
    }

    @Test
    void anAttemptThatNeverSavedAnythingClosesAtTheDeadlineWithAnEmptyAnswerGradedZero() {
        Instant now = Instant.now();
        when(freezes.freezeSqlGit(ATTEMPT, null, "NO_COMMIT", now)).thenAnswer(call -> {
            attempt.recordDeadlineFreeze(null, "NO_COMMIT", now);
            return attempt;
        });

        submissions.closeAtDeadline(attempt, null, "NO_COMMIT", now);

        assertThat(savedSnapshots.get(ATTEMPT).getOutcome()).isEqualTo(SqlAnswerOutcome.MISSING);
        assertThat(savedSnapshots.get(ATTEMPT).getCommitSha()).isNull();
        assertThat(result().quality()).isEqualByComparingTo("0");
        verify(workspace, never()).getFilesForAttempt(any(), any());
    }

    @Test
    void theRegradeRefusesAnAttemptThatDoesNotAnswerInGitOrIsStillOpen() {
        assertThatThrownBy(() -> regrades.regrade(ATTEMPT))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException.class);
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).inlineGradingVersionId(VERSION_ID)
                .answerSource(AttemptAnswerSource.INLINE).creationDatetime(Instant.now())
                .practicalChallenge(attempt.getPracticalChallenge()).build();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        attempt.recordSubmission(null);

        assertThatThrownBy(() -> regrades.regrade(ATTEMPT))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException.class);
    }
}
