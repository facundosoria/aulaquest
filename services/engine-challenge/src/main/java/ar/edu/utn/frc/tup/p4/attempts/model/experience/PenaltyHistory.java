package ar.edu.utn.frc.tup.p4.attempts.model.experience;

/** Confirmed retry facts of one series, frozen when the attempt opened.
 * @param failures attempts of the series that did not pass
 * @param livesLost failures whose life debit was confirmed
 * @param recoveries recoveries linked to a depletion of the series
 */
public record PenaltyHistory(int failures, int livesLost, int recoveries) {

    /** Rejects negative counts instead of hiding a broken fact query. */
    public PenaltyHistory {
        if (failures < 0 || livesLost < 0 || recoveries < 0) {
            throw new IllegalArgumentException("Penalty counts must not be negative");
        }
    }

    /** A series without retry facts.
     * @return the empty history
     */
    public static PenaltyHistory none() {
        return new PenaltyHistory(0, 0, 0);
    }
}
