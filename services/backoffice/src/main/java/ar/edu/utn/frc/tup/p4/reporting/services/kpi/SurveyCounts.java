package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

// Checkstyle JavadocType requires one @param per record component, which cannot fit
// PMD CommentSize's six-line limit, so that single rule is suppressed here.
/**
 * Survey aggregate of one course as T02 delivers it: counts only, never an
 * individual answer, an author or a precise timestamp (RF-ENC-04).
 *
 * @param oneStar answers with 1 star
 * @param twoStars answers with 2 stars
 * @param threeStars answers with 3 stars
 * @param fourStars answers with 4 stars
 * @param fiveStars answers with 5 stars
 * @param abstentions students who chose not to answer
 * @param surveyClosed whether the survey ended and no more answers come
 * @param eligibleStudents total eligible students, or null if unknown
 * @param submissions students who submitted a response, or null if unknown
 */
@SuppressWarnings("PMD.CommentSize")
public record SurveyCounts(int oneStar, int twoStars, int threeStars, int fourStars, int fiveStars,
                           int abstentions, boolean surveyClosed, Integer eligibleStudents,
                           Integer submissions) {

    /**
     * Backward-compatible constructor without participation metrics.
     */
    public SurveyCounts(int pOneStar, int pTwoStars, int pThreeStars, int pFourStars, int pFiveStars,
                        int pAbstentions, boolean pSurveyClosed) {
        this(pOneStar, pTwoStars, pThreeStars, pFourStars, pFiveStars, pAbstentions, pSurveyClosed, null, null);
    }

    /**
     * Validates that no count is negative.
     *
     * @throws IllegalArgumentException if any count is negative
     */
    public SurveyCounts {
        if (oneStar < 0 || twoStars < 0 || threeStars < 0 || fourStars < 0 || fiveStars < 0
                || abstentions < 0) {
            throw new IllegalArgumentException("Survey counts cannot be negative");
        }
        if (eligibleStudents != null && eligibleStudents < 0) {
            throw new IllegalArgumentException("Eligible students cannot be negative");
        }
        if (submissions != null && submissions < 0) {
            throw new IllegalArgumentException("Submissions cannot be negative");
        }
    }

    /**
     * Number of emitted answers; abstentions are not answers.
     *
     * @return the sum of the five star counts
     */
    public int responses() {
        return oneStar + twoStars + threeStars + fourStars + fiveStars;
    }

    /**
     * Sample size evaluated against PAR-18 (R3): measured on submissions (people) when known.
     * Falls back to responses count for legacy data.
     *
     * @return sample size for threshold evaluation
     */
    public int sampleSize() {
        return submissions != null ? submissions : responses();
    }
}
