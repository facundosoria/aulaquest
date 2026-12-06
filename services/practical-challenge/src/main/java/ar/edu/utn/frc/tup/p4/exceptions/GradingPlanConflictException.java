package ar.edu.utn.frc.tup.p4.exceptions;

/** Stale authoring selection; never overwrites or auto-approves. */
public class GradingPlanConflictException extends RuntimeException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates a safe conflict with no private document in its detail.
     * @param detail server-owned explanation
     */
    public GradingPlanConflictException(String detail) {
        super(detail);
    }
}
