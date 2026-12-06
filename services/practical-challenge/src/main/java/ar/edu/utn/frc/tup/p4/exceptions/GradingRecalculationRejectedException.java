package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Problem;

import java.util.List;

/**
 * Thrown when a bulk grade recalculation cannot start: the plan version is
 * not the active version of the challenge row, or it cannot recalculate the
 * attempts graded with another version. The problems say why.
 */
public class GradingRecalculationRejectedException extends RuntimeException {

    /** Serial version identifier for the exception serialization. */
    private static final long serialVersionUID = 1L;

    /** Incompatibilities, empty when the plan version is not active. */
    private final transient List<Problem> incompatibilities;

    /**
     * Creates the exception.
     * @param message why the recalculation is rejected
     * @param problems the incompatibilities, possibly empty
     */
    public GradingRecalculationRejectedException(String message, List<Problem> problems) {
        super(message);
        this.incompatibilities = List.copyOf(problems);
    }

    /**
     * Reads the incompatibilities.
     * @return the problems, empty when the rejection is not about the plan content
     */
    public List<Problem> problems() {
        return incompatibilities;
    }
}
