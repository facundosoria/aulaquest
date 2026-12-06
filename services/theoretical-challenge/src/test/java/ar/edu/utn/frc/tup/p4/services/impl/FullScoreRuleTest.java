package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** D-G: la suma de los puntajes admite el desvio de redondeo 0,005 x N, con tope en 0,05. */
class FullScoreRuleTest {

    @ParameterizedTest(name = "{0} preguntas de {1}")
    @CsvSource({"3, 33.33, 99.99", "6, 16.67, 100.02", "7, 14.29, 100.03", "9, 11.11, 99.99", "2, 50.00, 100.00"})
    @DisplayName("D-G: un reparto equitativo redondeado a 2 decimales entra y el total guardado es el nominal 100,00")
    void anEvenSplitRoundedToTwoDecimalsIsAccepted(final int questions, final String each, final String sum) {
        final List<BigDecimal> points = Collections.nCopies(questions, new BigDecimal(each));

        assertThat(FullScoreRule.requireFullScore(points)).isEqualByComparingTo("100.00");
    }

    @ParameterizedTest(name = "{0} preguntas de {1}")
    @CsvSource({"3, 33.32, 0.015", "7, 14.28, 0.035", "2, 49.99, 0.010"})
    @DisplayName("D-G: pasado el 0,005 x N ya no es redondeo y da 422 con la suma y la tolerancia")
    void aSumBeyondTheToleranceIsRejected(final int questions, final String each, final String tolerance) {
        final List<BigDecimal> points = Collections.nCopies(questions, new BigDecimal(each));

        final TheoryException rejected = assertThrows(TheoryException.class,
                () -> FullScoreRule.requireFullScore(points));

        assertThat(rejected.getReason()).contains("content.points.total_mismatch")
                .endsWith("tolerance: " + tolerance);
    }

    @Test
    @DisplayName("D-G: la tolerancia tiene tope en 0,05 aunque haya muchas preguntas")
    void theToleranceIsCapped() {
        assertThat(FullScoreRule.toleranceFor(3)).isEqualByComparingTo("0.015");
        assertThat(FullScoreRule.toleranceFor(10)).isEqualByComparingTo("0.05");
        assertThat(FullScoreRule.toleranceFor(40)).isEqualByComparingTo("0.05");
    }
}
