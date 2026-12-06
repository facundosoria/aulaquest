package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptGrader;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grades again an SQL attempt that was answered in Git. The grading reads the snapshot taken when the attempt was
 * frozen, never the repository, so the result is the same whatever was pushed afterwards.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class SqlGitRegradeService {

    /**
     * Attempts.
     */
    private final AttemptJpaRepository attempts;

    /**
     * Item verdicts of the previous grading.
     */
    private final InlineItemVerdictJpaRepository verdicts;

    /**
     * The grader, which reads the snapshot.
     */
    private final InlineAttemptGrader grader;

    /**
     * Replaces the verdicts of the attempt with the ones its frozen answer gets today.
     * @param attemptId the attempt to grade again
     * @throws AttemptNotFoundException when there is no such attempt
     * @throws InlineAttemptConflictException when the attempt does not keep its answer in Git or is not frozen
     */
    @Transactional
    public void regrade(String attemptId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!attempt.answersInGitWithPinnedKey()) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + attemptId + " does not keep its answer in a repository");
        }
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + attemptId + " has no frozen answer yet");
        }
        verdicts.deleteAll(verdicts.findAllByAttemptId(attemptId));
        verdicts.flush();
        grader.grade(attempt);
    }
}
