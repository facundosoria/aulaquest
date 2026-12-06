package ar.edu.utn.frc.tup.p4.enums;

/** Whether an audited evaluator event may affect the effective result. */
public enum LlmResultDisposition {
    /** Accepted result, eligible for the effective-state projection. */
    APPLIED,
    /** Stale or equivalent event, retained without another state transition. */
    HISTORICAL,
    /** Contradictory terminal event requiring operator reconciliation. */
    CONFLICT
}
