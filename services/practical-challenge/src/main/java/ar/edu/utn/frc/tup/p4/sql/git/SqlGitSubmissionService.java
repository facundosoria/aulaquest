package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptGrader;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

/**
 * Closes an SQL attempt whose answer is a file of the student repository. It reads the answer at the frozen commit,
 * freezes the attempt, stores the snapshot of the answer and grades it, all in one transaction: the grade comes from
 * the snapshot, so a push after the freeze changes nothing. If the repository cannot be read, nothing is frozen.
 * If Sandbox cannot grade, the answer remains frozen without quality and the correction can be retried later.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class SqlGitSubmissionService {

    /**
     * Reads the files of a commit of the attempt repository.
     */
    private final WorkspaceService workspace;

    /**
     * The atomic freeze transition.
     */
    private final AttemptFreezeService freezes;

    /**
     * Snapshots of the answers.
     */
    private final AttemptSqlAnswerSnapshotJpaRepository snapshots;

    /**
     * Grades the frozen attempt from its snapshot.
     */
    private final InlineAttemptGrader grader;

    /**
     * The answer path of the version the attempt pinned.
     */
    private final SqlGitExchangeSupport answerPaths;

    /**
     * Runs the freeze, the snapshot and the grading together.
     */
    private final TransactionTemplate transactions;

    /**
     * Freezes the attempt on a delivered commit and grades it.
     * @param attempt the attempt that keeps its answer in Git
     * @param commitSha the head of the delivery branch, resolved by the server
     * @return the moment the attempt was frozen
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException when it was already frozen
     */
    public Instant submit(AttemptEntity attempt, String commitSha) {
        return close(attempt, commitSha, null, null);
    }

    /**
     * Freezes the attempt at its deadline on the last saved commit and grades it. What was not saved stays out.
     * @param attempt the attempt that keeps its answer in Git
     * @param commitSha the last saved commit, null when the attempt has none
     * @param headSource where the commit came from, kept for the audit trail
     * @param frozenAt the moment of the freeze
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException when it was already frozen
     */
    public void closeAtDeadline(AttemptEntity attempt, String commitSha, String headSource, Instant frozenAt) {
        close(attempt, commitSha, headSource, frozenAt);
    }

    private Instant close(AttemptEntity attempt, String commitSha, String headSource, Instant frozenAt) {
        String answerPath = answerPaths.answerPathOf(attempt);
        // The read happens outside the transaction: if the provider fails nothing is frozen and it is retried.
        SqlAnswerRead answer = commitSha == null ? SqlAnswerRead.unusable(SqlAnswerOutcome.MISSING)
                : SqlAnswerBlobPolicy.read(workspace.getFilesForAttempt(attempt.getId(), commitSha),
                        workspace.listAttemptTree(attempt.getId(), commitSha), answerPath,
                        SqlLimits.student().maxScriptChars());
        return transactions.execute(status -> {
            AttemptEntity frozen = freezes.freezeSqlGit(attempt.getId(), commitSha, headSource, frozenAt);
            snapshots.saveAndFlush(AttemptSqlAnswerSnapshotEntity.builder()
                    .attemptId(attempt.getId())
                    .answerPath(answerPath)
                    .commitSha(commitSha)
                    .blobSha(answer.blobSha())
                    .outcome(answer.outcome())
                    .script(answer.script())
                    .headSource(headSource)
                    .createdAt(frozen.getSubmissionDatetime())
                    .build());
            grader.grade(frozen);
            return frozen.getSubmissionDatetime();
        });
    }
}
