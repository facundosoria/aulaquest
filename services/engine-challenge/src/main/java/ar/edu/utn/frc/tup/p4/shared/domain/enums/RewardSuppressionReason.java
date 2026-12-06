package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/** Why an attempt that passed carries no coins or experience. */
public enum RewardSuppressionReason {
    /**
     * The student already holds a definitive approval of the same challenge,
     * so repeat rewards are not granted.
     */
    ALREADY_APPROVED,
    /** The challenge is the IDE tutorial: it never grants rewards. */
    IDE_TUTORIAL
}
