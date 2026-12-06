package ar.edu.utn.frc.tup.p4.attempts.service;

/**
 * Inputs of one opening pre-check: cohort ceiling and exam flag.
 *
 * @param captured reward parameters and cohort ceiling, or null
 * @param exam whether the gate decided an exam, which cannot pay
 */
public record OpeningRuleContext(RewardSnapshotCapture.CapturedParameters captured, boolean exam) {
}
