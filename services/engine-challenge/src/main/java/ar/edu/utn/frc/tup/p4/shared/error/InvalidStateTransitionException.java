package ar.edu.utn.frc.tup.p4.shared.error;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;

/**
 * The requested status change is not a valid challenge lifecycle transition
 * (G09-HU05). An archived challenge cannot go back and a published one
 * cannot be published again.
 */
public class InvalidStateTransitionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Status the challenge has. */
    private final ChallengeStatus from;

    /** Status that was requested. */
    private final ChallengeStatus to;

    /**
     * Creates the exception for a transition that is not permitted.
     *
     * @param current current challenge status
     * @param requested requested status
     */
    public InvalidStateTransitionException(ChallengeStatus current, ChallengeStatus requested) {
        super("Cannot transition from " + current + " to " + requested);
        this.from = current;
        this.to = requested;
    }

    /** @return status the challenge has */
    public ChallengeStatus getFrom() {
        return from;
    }

    /** @return status that was requested */
    public ChallengeStatus getTo() {
        return to;
    }
}
