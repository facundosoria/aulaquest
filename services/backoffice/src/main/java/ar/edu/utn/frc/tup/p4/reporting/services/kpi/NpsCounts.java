package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

/**
 * Net Promoter Score counts from 1 to 10 for a single course or platform aggregate.
 * Counts only, no author or timestamp (RF-ENC-04).
 *
 * @param score1 count of score 1
 * @param score2 count of score 2
 * @param score3 count of score 3
 * @param score4 count of score 4
 * @param score5 count of score 5
 * @param score6 count of score 6
 * @param score7 count of score 7
 * @param score8 count of score 8
 * @param score9 count of score 9
 * @param score10 count of score 10
 */
@SuppressWarnings("PMD.CommentSize")
public record NpsCounts(int score1, int score2, int score3, int score4, int score5,
                        int score6, int score7, int score8, int score9, int score10) {

    /**
     * Validates that no score count is negative.
     */
    public NpsCounts {
        if (score1 < 0 || score2 < 0 || score3 < 0 || score4 < 0 || score5 < 0
                || score6 < 0 || score7 < 0 || score8 < 0 || score9 < 0 || score10 < 0) {
            throw new IllegalArgumentException("NPS counts cannot be negative");
        }
    }

    /**
     * Total responses in the NPS survey.
     *
     * @return sum of all scores
     */
    public int responses() {
        return score1 + score2 + score3 + score4 + score5 + score6 + score7 + score8 + score9 + score10;
    }

    /**
     * Promoters count (scores 9 and 10).
     *
     * @return sum of score 9 and 10
     */
    public int promoters() {
        return score9 + score10;
    }

    /**
     * Passives count (scores 7 and 8).
     *
     * @return sum of score 7 and 8
     */
    public int passives() {
        return score7 + score8;
    }

    /**
     * Detractors count (scores 1 through 6).
     *
     * @return sum of scores 1 to 6
     */
    public int detractors() {
        return score1 + score2 + score3 + score4 + score5 + score6;
    }
}
