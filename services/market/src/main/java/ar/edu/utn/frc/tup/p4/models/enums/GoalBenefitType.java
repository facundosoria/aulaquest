package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Type of reward or benefit delivered upon fulfillment of a collective
 * goal (D4, D31).
 */
public enum GoalBenefitType {

    /**
     * Platform inventory item (shield or exam-based boost, D28) granted to
     * each contributing student upon goal fulfillment.
     */
    ITEM,

    /**
     * Non-platform external benefit (e.g. bonus exam points, date
     * postponement) managed and distributed directly by the professor (D4, D10).
     */
    EXTERNAL
}
