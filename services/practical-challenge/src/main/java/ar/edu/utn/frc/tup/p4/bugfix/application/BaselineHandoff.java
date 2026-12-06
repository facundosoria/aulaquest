package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;

/**
 * What starting a run against the original code gave back: either the id of a
 * run whose answer arrives later, or the outcome of a run that already ended.
 *
 * @param executionId id of the run in the sandbox, null when it already ended
 * @param outcome the outcome, null while the run is in flight
 */
public record BaselineHandoff(String executionId, BaselineOutcome outcome) {

    /**
     * A run whose answer arrives later.
     * @param executionId the id of the run in the sandbox
     * @return the handoff
     */
    public static BaselineHandoff inFlight(String executionId) {
        return new BaselineHandoff(executionId, null);
    }

    /**
     * A run that already ended.
     * @param outcome how it ended
     * @return the handoff
     */
    public static BaselineHandoff ended(BaselineOutcome outcome) {
        return new BaselineHandoff(null, outcome);
    }
}
