package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Tells a student, or the professor who teaches the attempt, whether the grade of an attempt was revised because
 * the tests of the challenge were corrected.
 *
 * <p>It exposes only that it happened, when and how many times. It never exposes who revised the grade, the
 * reason the professor wrote or the previous grade: those stay with the professors and the Motor. It reads the
 * attempt with the same authorization as the correction, so a student reaches only their own attempts and
 * another attempt answers as a missing one.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GradeReviewService {

    /** Kind of change of a revision graded with the pinned rubric: the tests of the challenge were corrected. */
    public static final String TESTS_CHANGED = "TESTS_CHANGED";

    /** Kind of change of a revision graded with the current rubric of the challenge. */
    public static final String RUBRIC_CHANGED = "RUBRIC_CHANGED";

    /** Authorizes the read of the attempt as the correction does. */
    private final CorrectionQueryService corrections;

    /** Persistence of the retests. */
    private final RetestRepository retests;

    /**
     * Creates the service.
     * @param correctionQueryService authorizes the read of the attempt
     * @param retestRepository persistence of the retests
     */
    public GradeReviewService(CorrectionQueryService correctionQueryService, RetestRepository retestRepository) {
        this.corrections = correctionQueryService;
        this.retests = retestRepository;
    }

    /**
     * Reads whether the grade of an attempt was revised by a retest.
     * @param attemptId the attempt
     * @param callerId the authenticated caller
     * @param student whether the caller is limited to their own attempts
     * @return what the caller may know about the revisions
     */
    public GradeReview read(String attemptId, String callerId, boolean student) {
        corrections.authorizedAttempt(attemptId, callerId, student, false);
        return retests.findAppliedReviews(attemptId)
                .map(applied -> new GradeReview(true, applied.latest(),
                        applied.rubricChanged() ? RUBRIC_CHANGED : TESTS_CHANGED, applied.total()))
                .orElseGet(() -> new GradeReview(false, null, null, 0));
    }

    /**
     * What a caller may know about the revisions of a grade.
     *
     * @param reviewed whether the grade was revised
     * @param reviewedAt when the latest revision was confirmed, or null
     * @param reasonKind the kind of change, never the text a professor wrote, or null
     * @param reviewCount how many revisions were applied
     */
    public record GradeReview(boolean reviewed, Instant reviewedAt, String reasonKind, int reviewCount) {
    }
}
