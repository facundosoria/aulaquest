package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import java.util.List;

/** Simulation cases that do not match the plan, reported with one field-level error each. */
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanSimulationInvalidException extends RuntimeException {
    /** Serialization identity. */
    private static final long serialVersionUID = 1L;
    /** Invalid request paths such as {@code cases[0].items[2].score}; never carries rejected values. */
    private final transient List<ErrorFieldApi> fields;

    /**
     * Creates the rejection.
     * @param invalid one entry per invalid path and stable validation code
     */
    public GradingPlanSimulationInvalidException(List<ErrorFieldApi> invalid) {
        super("The simulation cases do not match the grading plan");
        this.fields = List.copyOf(invalid);
    }

    /**
     * Field-level errors of the rejection.
     * @return immutable list of invalid paths
     */
    public List<ErrorFieldApi> invalidFields() {
        return fields;
    }
}
