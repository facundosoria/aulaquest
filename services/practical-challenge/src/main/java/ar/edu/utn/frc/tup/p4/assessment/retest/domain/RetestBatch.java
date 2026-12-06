package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One request of a professor to run again the submitted attempts of a challenge whose tests changed.
 *
 * @param batchId the batch
 * @param organizationId the organization of the challenge, never taken from the request
 * @param challengeId the challenge
 * @param testsSha the tests commit every attempt of the batch is run against
 * @param reason why the professor asked
 * @param requestedBy the professor who asked
 * @param requestedAt when it was asked
 * @param idempotencyKey key of the request
 * @param requestHash hash of the request body that the key stands for
 * @param llmPolicy what happens to the scores the AI evaluator already gave
 * @param rubricMode which rubric the attempts are graded with
 * @param confirmedBy the professor who confirmed the grades, or null while the batch is open
 * @param confirmedAt when the grades were confirmed, or null while the batch is open
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestBatch(UUID batchId, UUID organizationId, String challengeId, String testsSha, String reason,
        String requestedBy, Instant requestedAt, String idempotencyKey, String requestHash,
        RetestLlmPolicy llmPolicy, RetestRubricMode rubricMode, String confirmedBy, Instant confirmedAt) {

    /**
     * Tells whether the grades of the batch were already confirmed.
     * @return true once a professor confirmed them
     */
    public boolean isConfirmed() {
        return confirmedAt != null;
    }
}
