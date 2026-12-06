package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import java.util.UUID;

/** External compatibility gate, with no permissive default. */
public interface GradingPlanMotorContract {
    /**
     * Checks already agreed semantics using local policy only, never network I/O.
     * Requires agreed unmet-minimum, lookup and rectification semantics.
     * @param attemptId original attempt
     * @param correctionId stable resolvable global correction identity
     * @param grade complete numeric result, including suggested verdict and minima
     */
    void requireCompatible(String attemptId, UUID correctionId, GradingPlanCalculator.CalculatedGrade grade);
}
