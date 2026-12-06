package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * Thrown when a student's first contribution is below the goal minimum
 * (400 contribution-below-minimum, params {@code min} in whole coins, D14,
 * US-9473).
 */
public class ContributionBelowMinimumException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given goal.
     *
     * @param goalId identifier of the collective goal
     * @param min minimum first contribution of the goal
     */
    public ContributionBelowMinimumException(Long goalId, BigDecimal min) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_CONTRIBUTION_BELOW_MINIMUM,
                params("min", wholeCoins(min)),
                String.format("El primer aporte a la meta '%d' tiene que ser de al menos %s monedas.",
                        goalId, wholeCoins(min)));
    }

    /**
     * Expresses the minimum in whole coins, rounded up so a whole
     * contribution of that size satisfies it.
     *
     * @param min minimum first contribution, may be {@code null}
     * @return the minimum as whole coins, or {@code null}
     */
    private static BigInteger wholeCoins(BigDecimal min) {
        return min == null ? null : min.setScale(0, RoundingMode.CEILING).toBigInteger();
    }
}
