package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.util.Map;

/**
 * What a retest of a challenge would run if the professor asked for it now: how many submissions it brings to the
 * newest published revision, which of them only run again in the sandbox and which may also need the AI evaluator
 * to score its criteria again (with the most calls that could take), and how many are left out and why. Asking
 * for the batch authorizes that AI spend, so the professor sees its maximum before asking.
 *
 * @param publishedRevision the newest published revision of the challenge, or null when it was never published
 * @param outdated submissions a batch for all would take
 * @param sandboxOnly of those, the ones graded by the internal engine, which only run again in the sandbox
 * @param mayNeedAi of those, the ones graded by a plan, whose AI criteria are scored again if the tests change
 *        what they show
 * @param maxAiCalls the most calls to the AI evaluator the batch could take
 * @param skippedByReason outdated submissions that cannot run again, counted by why
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestPlan(Integer publishedRevision, int outdated, int sandboxOnly, int mayNeedAi, int maxAiCalls,
        Map<RetestReasonCode, Integer> skippedByReason) {

    /** Copies the counts of the skipped submissions. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public RetestPlan {
        skippedByReason = skippedByReason == null ? Map.of() : Map.copyOf(skippedByReason);
    }
}
