package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

/**
 * Star counts and abstentions for a CSAT survey aggregate.
 *
 * @param oneStar count of 1 star ratings
 * @param twoStars count of 2 star ratings
 * @param threeStars count of 3 star ratings
 * @param fourStars count of 4 star ratings
 * @param fiveStars count of 5 star ratings
 * @param abstentions count of explicit abstentions
 */
@SuppressWarnings("PMD.CommentSize")
public record SurveyCsatCounts(int oneStar, int twoStars, int threeStars, int fourStars, int fiveStars,
                              int abstentions) {

    /**
     * Validates that counts are not negative.
     */
    public SurveyCsatCounts {
        if (oneStar < 0 || twoStars < 0 || threeStars < 0 || fourStars < 0 || fiveStars < 0 || abstentions < 0) {
            throw new IllegalArgumentException("Star counts and abstentions cannot be negative");
        }
    }
}
