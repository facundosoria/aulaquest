package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A submitted attempt of a challenge, with what a professor needs to decide whether to run it again.
 *
 * @param attemptId the attempt
 * @param studentId the student, or null
 * @param attemptOrdinal the ordinal of the attempt among the attempts of its student in the challenge, or null
 * @param submittedAt when the attempt was submitted, or null when it has no submission instant
 * @param gradingKind who owns the grade of the attempt
 * @param courseCohortId the cohort of the attempt, or null
 * @param submittedSha the frozen submission
 * @param testsShaUsed the tests commit the attempt was last graded against: the one of its newest confirmed
 *        retest, or the one recorded for its first dispatch, or null when none was recorded
 * @param currentQuality the grade the attempt has now, or null when it has none
 * @param currentRevision the revision of that grade, 1 for the automatic correction
 * @param outdated whether the attempt was graded with other tests than the ones the challenge has now
 * @param eligible whether the attempt can be run again
 * @param skipReason why it cannot, or null when it can
 * @param rubricOutdated whether the challenge has another rubric than the one pinned to the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestCandidate(String attemptId, String studentId, Integer attemptOrdinal, Instant submittedAt,
        RetestGradingKind gradingKind, String courseCohortId, String submittedSha,
        String testsShaUsed, BigDecimal currentQuality, int currentRevision, boolean outdated, boolean eligible,
        RetestReasonCode skipReason, boolean rubricOutdated) {
}
