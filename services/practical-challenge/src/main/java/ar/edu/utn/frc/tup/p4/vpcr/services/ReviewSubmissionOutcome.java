package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;

/** Result of a one-shot submission, including whether it was a replay and its stored grade.
 * @param submission persisted submission
 * @param replay whether the request matched an existing submission
 * @param grade stored automatic grade, null only in isolated tests without grading
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewSubmissionOutcome(ReviewSubmissionEntity submission, boolean replay,
        ReviewSubmissionGradeEntity grade) {
    /** Compatibility constructor for callers that do not read the grade.
     * @param initialSubmission persisted submission
     * @param initialReplay whether the request matched an existing submission
     */
    public ReviewSubmissionOutcome(ReviewSubmissionEntity initialSubmission, boolean initialReplay) {
        this(initialSubmission, initialReplay, null);
    }
}
