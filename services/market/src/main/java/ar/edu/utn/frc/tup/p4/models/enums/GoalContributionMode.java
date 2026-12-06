package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Contribution mode configured by the professor when creating a collective
 * goal (D3).
 */
public enum GoalContributionMode {

    /**
     * Free contribution mode where students may contribute arbitrary coin
     * amounts, up to remaining goal target and optional maximums (D3, D6).
     */
    FREE,

    /**
     * Fixed quota mode where each contributor pledges a predefined fixed
     * amount once (D3, D8).
     */
    FIXED
}
