package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Contribution business exceptions: status, code, params and detail (US-9473)")
class GoalContributionExceptionsTest {

    @Test
    @DisplayName("GoalAlreadyFundedException is 409 MARKET_GOAL_ALREADY_FUNDED with no params")
    void goalAlreadyFunded() {
        GoalAlreadyFundedException ex = new GoalAlreadyFundedException(7L);

        assertThat(ex).isInstanceOf(MarketException.class)
                .hasMessage("La meta '7' ya alcanzó su monto.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_GOAL_ALREADY_FUNDED);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    @DisplayName("ContributionInProgressException is 409 MARKET_CONTRIBUTION_IN_PROGRESS with no params")
    void contributionInProgress() {
        ContributionInProgressException ex = new ContributionInProgressException(7L);

        assertThat(ex).isInstanceOf(MarketException.class)
                .hasMessage("Ya tenés un aporte en curso en la meta '7'. Esperá a que termine.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_CONTRIBUTION_IN_PROGRESS);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    @DisplayName("ContributionAboveStudentMaxException is 409 with the max in whole coins")
    void contributionAboveStudentMax() {
        ContributionAboveStudentMaxException ex = new ContributionAboveStudentMaxException(7L, new BigDecimal("200"));

        assertThat(ex).isInstanceOf(MarketException.class)
                .hasMessage("Ya alcanzaste el tope de 200 monedas por alumno en la meta '7'.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_CONTRIBUTION_ABOVE_STUDENT_MAX);
        assertThat(ex.getParams()).containsExactly(Map.entry("max", BigInteger.valueOf(200)));
    }

    @Test
    @DisplayName("FixedContributionAlreadyMadeException is 409 MARKET_FIXED_CONTRIBUTION_ALREADY_MADE with no params")
    void fixedContributionAlreadyMade() {
        FixedContributionAlreadyMadeException ex = new FixedContributionAlreadyMadeException(7L);

        assertThat(ex).isInstanceOf(MarketException.class)
                .hasMessage("Ya hiciste tu aporte de cuota fija en la meta '7'.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_FIXED_CONTRIBUTION_ALREADY_MADE);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    @DisplayName("ContributionBelowMinimumException is 400 with the min in whole coins")
    void contributionBelowMinimum() {
        ContributionBelowMinimumException ex = new ContributionBelowMinimumException(7L, new BigDecimal("10.00"));

        assertThat(ex).isInstanceOf(MarketException.class)
                .hasMessage("El primer aporte a la meta '7' tiene que ser de al menos 10 monedas.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_CONTRIBUTION_BELOW_MINIMUM);
        assertThat(ex.getParams()).containsExactly(Map.entry("min", BigInteger.valueOf(10)));
    }

    @Test
    @DisplayName("A fractional max is shown rounded down, so the student never exceeds it")
    void fractionalMaxIsRoundedDown() {
        ContributionAboveStudentMaxException ex =
                new ContributionAboveStudentMaxException(7L, new BigDecimal("200.50"));

        assertThat(ex.getParams()).containsExactly(Map.entry("max", BigInteger.valueOf(200)));
        assertThat(ex).hasMessageContaining("tope de 200 monedas");
    }

    @Test
    @DisplayName("A fractional min is shown rounded up, so a whole contribution reaches it")
    void fractionalMinIsRoundedUp() {
        ContributionBelowMinimumException ex = new ContributionBelowMinimumException(7L, new BigDecimal("10.50"));

        assertThat(ex.getParams()).containsExactly(Map.entry("min", BigInteger.valueOf(11)));
        assertThat(ex).hasMessageContaining("al menos 11 monedas");
    }

    @Test
    @DisplayName("A missing max or min is left out of params")
    void missingBoundIsLeftOutOfParams() {
        assertThat(new ContributionAboveStudentMaxException(7L, null).getParams()).isEmpty();
        assertThat(new ContributionBelowMinimumException(7L, null).getParams()).isEmpty();
    }
}
