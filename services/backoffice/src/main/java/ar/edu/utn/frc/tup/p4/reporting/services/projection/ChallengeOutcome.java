package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import java.time.OffsetDateTime;

/**
 * A closed T03 challenge attempt, normalized from either payload format.
 *
 * @param courseId course/cohort of the attempt
 * @param studentId student who made the attempt
 * @param challengeId challenge attempted, or null when the event omits it
 * @param challengeType NORMAL, LIVES or LLM in upper case, or null when the
 *     event omits it
 * @param lastAttempt whether the attempt used up the attempts the challenge
 *     allows: a failure then fails the challenge (PRD RF-DES-07)
 * @param verdict how the attempt counts
 * @param completedAt when the attempt closed
 * @param subtractLive whether the attempt consumed a life (resources.subtractLive)
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeOutcome(
        String courseId,
        String studentId,
        String challengeId,
        String challengeType,
        boolean lastAttempt,
        ChallengeVerdict verdict,
        OffsetDateTime completedAt,
        boolean subtractLive
) {

    /**
     * An attempt without challenge data, as the legacy formats send it: it
     * counts as activity and never settles a challenge.
     *
     * @param course course/cohort of the attempt
     * @param student student who made the attempt
     * @param attemptVerdict how the attempt counts
     * @param closedAt when the attempt closed
     */
    public ChallengeOutcome(String course, String student, ChallengeVerdict attemptVerdict, OffsetDateTime closedAt) {
        this(course, student, null, null, false, attemptVerdict, closedAt, false);
    }
}
