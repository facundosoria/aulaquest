package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the student already paid the quota of a FIXED collective goal
 * (409 fixed-contribution-already-made, US-9473).
 */
public class FixedContributionAlreadyMadeException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given goal.
     *
     * @param goalId identifier of the collective goal
     */
    public FixedContributionAlreadyMadeException(Long goalId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_FIXED_CONTRIBUTION_ALREADY_MADE, Map.of(),
                String.format("Ya hiciste tu aporte de cuota fija en la meta '%d'.", goalId));
    }
}
