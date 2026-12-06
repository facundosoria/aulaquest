package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * Thrown when the student already reached the goal's per-student cap
 * (409 contribution-above-student-max, params {@code max} in whole coins,
 * US-9473).
 */
public class ContributionAboveStudentMaxException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the given goal.
     *
     * @param goalId identifier of the collective goal
     * @param max per-student cap of the goal
     */
    public ContributionAboveStudentMaxException(Long goalId, BigDecimal max) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX,
                params("max", wholeCoins(max)),
                String.format("Ya alcanzaste el tope de %s monedas por alumno en la meta '%d'.",
                        wholeCoins(max), goalId));
    }

    /**
     * Expresses the cap in whole coins, rounded down so it is never exceeded.
     *
     * @param max per-student cap, may be {@code null}
     * @return the cap as whole coins, or {@code null}
     */
    private static BigInteger wholeCoins(BigDecimal max) {
        return max == null ? null : max.setScale(0, RoundingMode.FLOOR).toBigInteger();
    }
}
