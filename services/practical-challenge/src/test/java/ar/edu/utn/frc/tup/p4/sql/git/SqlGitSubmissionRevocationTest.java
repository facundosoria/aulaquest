package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptGrader;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The credential of the student is revoked in Users only after the close of an SQL attempt answered in Git has
 * committed. The revocation cannot be rolled back, so it must never run when the grading that follows the freeze
 * fails and the transaction is undone: the attempt stays open and the same credential has to be able to submit
 * again. It runs the real freeze service and the real submission service over a real transaction manager; only the
 * persistence, the provider and the grader are replaced.
 */
class SqlGitSubmissionRevocationTest {

    private static final String ATTEMPT = "attempt-sql-git";

    private static final String PATH = "solution.sql";

    private static final String HEAD = "a".repeat(40);

    private static final UUID VERSION_ID = UUID.randomUUID();

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final AssessmentAccessTokenRevokerPort revoker = mock(AssessmentAccessTokenRevokerPort.class);

    private final InlineAttemptGrader grader = mock(InlineAttemptGrader.class);

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    private final InlineGradingVersionService versions = mock(InlineGradingVersionService.class);

    private SqlGitSubmissionService submissions;

    @BeforeEach
    void wiresTheRealFreezeServiceOverARealTransactionManager() {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("revoker", revoker);
        AttemptFreezeService freezes = new AttemptFreezeService(attempts, mock(EventPublisher.class), null,
                beans.getBeanProvider(AssessmentAccessTokenRevokerPort.class));
        ReflectionTestUtils.setField(freezes, "rubrics", mock(EvaluationRubricService.class));
        TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(
                new DriverManagerDataSource("jdbc:h2:mem:sql-git-revocation-" + UUID.randomUUID())));
        submissions = new SqlGitSubmissionService(workspace, freezes,
                mock(AttemptSqlAnswerSnapshotJpaRepository.class, invocation -> invocation.getArgument(0, Object.class)),
                grader, new SqlGitExchangeSupport(versions), transactions);

        // Every read returns the row as the database holds it: an attempt still open, as after a rollback.
        when(attempts.findByIdForUpdate(ATTEMPT)).thenAnswer(call -> Optional.of(openAttempt()));
        when(attempts.save(any())).thenAnswer(call -> call.getArgument(0));
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder().id(VERSION_ID)
                .practicalChallengeId("challenge-1").templateCommitSha("sha").source("-- starter").answerKey("{}")
                .createdAt(Instant.now()).build();
        when(versions.find(VERSION_ID)).thenReturn(version);
        when(versions.answerKey(version)).thenReturn(
                new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, PATH, List.of(), List.of()));
        when(workspace.getFilesForAttempt(ATTEMPT, HEAD)).thenReturn(List.of(new WorkspaceFile(PATH, "select 1")));
    }

    @Test
    void aGradingFailureRollsBackWithoutRevokingAndTheSameCredentialCanSubmitAgain() {
        doThrow(new SqlUnavailableException("no capacity to grade")).doNothing().when(grader).grade(any());

        assertThatThrownBy(() -> submissions.submit(openAttempt(), HEAD)).isInstanceOf(SqlUnavailableException.class);
        verify(revoker, never()).revoke(any());

        assertThat(submissions.submit(openAttempt(), HEAD)).isNotNull();
        verify(revoker, times(1)).revoke(ATTEMPT);
    }

    @Test
    void theCredentialIsRevokedOnlyAfterTheGradingAndTheCommit() {
        doAnswer(call -> {
            verify(revoker, never()).revoke(any());
            return null;
        }).when(grader).grade(any());

        submissions.submit(openAttempt(), HEAD);

        verify(grader).grade(any());
        verify(revoker, times(1)).revoke(ATTEMPT);
    }

    @Test
    void aFailingRevocationNeverFailsTheSubmissionThatAlreadyCommitted() {
        doNothing().when(grader).grade(any());
        doThrow(new IllegalStateException("Users is down")).when(revoker).revoke(ATTEMPT);

        assertThat(submissions.submit(openAttempt(), HEAD)).isNotNull();

        // The revocation is retried a bounded number of times before it is reported; the submit still succeeds.
        verify(revoker, times(3)).revoke(ATTEMPT);
    }

    @Test
    void anAttemptThatIsNoLongerOpenIsNotFrozenAgainNorRevoked() {
        AttemptEntity frozen = openAttempt();
        frozen.recordSubmission(HEAD);
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(frozen));

        assertThat(frozen.getStatus()).isNotEqualTo(AttemptStatus.IN_PROGRESS);
        assertThatThrownBy(() -> submissions.submit(frozen, HEAD))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException.class);
        verify(revoker, never()).revoke(any());
    }

    private static AttemptEntity openAttempt() {
        return AttemptEntity.builder().id(ATTEMPT).studentId("student-1").inlineGradingVersionId(VERSION_ID)
                .answerSource(AttemptAnswerSource.GIT).creationDatetime(Instant.now()).build();
    }
}
