package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;

import java.util.List;

/**
 * What a professor asks for when queueing a retest batch.
 *
 * @param attemptIds the attempts to run again, or null for every eligible attempt graded with older tests
 * @param reason why the tests changed and the attempts are run again
 * @param idempotencyKey key that makes a repeated request answer with the same batch
 * @param llmPolicy what happens to the scores the AI evaluator already gave, or null for the default
 * @param rubricMode which rubric the attempts are graded with, or null for the one pinned to each attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestRequestCommand(List<String> attemptIds, String reason, String idempotencyKey,
        RetestLlmPolicy llmPolicy, RetestRubricMode rubricMode) {

    /**
     * The request with the policy the batch will use: the one asked for, or {@code KEEP}, which costs nothing.
     * @return the policy of the batch
     */
    public RetestLlmPolicy effectivePolicy() {
        return llmPolicy == null ? RetestLlmPolicy.KEEP : llmPolicy;
    }

    /**
     * The rubric mode the batch will use: the one asked for, or the rubric pinned to each attempt.
     * @return the rubric mode of the batch
     */
    public RetestRubricMode effectiveRubricMode() {
        return rubricMode == null ? RetestRubricMode.PINNED : rubricMode;
    }
}
