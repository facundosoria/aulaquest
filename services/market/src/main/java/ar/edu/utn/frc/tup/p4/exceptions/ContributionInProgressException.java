package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the student already has a contribution to the goal waiting for
 * Accounting (409 contribution-in-progress, D15, US-9473).
 */
public class ContributionInProgressException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given goal.
     *
     * @param goalId identifier of the collective goal
     */
    public ContributionInProgressException(Long goalId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_CONTRIBUTION_IN_PROGRESS, Map.of(),
                String.format("Ya tenés un aporte en curso en la meta '%d'. Esperá a que termine.", goalId));
    }
}
