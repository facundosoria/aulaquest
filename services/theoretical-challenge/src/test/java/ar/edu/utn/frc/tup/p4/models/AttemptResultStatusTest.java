package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - HU62 / HU82 / HU102: como se traduce el estado de la evaluacion al estado que ve el alumno.
 */
class AttemptResultStatusTest {

    private static final Instant WHEN = Instant.parse("2026-10-16T18:30:00Z");

    private static final BigDecimal GRADE = new BigDecimal("80.00");

    @Test
    @DisplayName("HU107-CA1 · HU62 · con dos argumentos: sin nota queda en revision y con nota esta corregido")
    void twoArgumentsDependOnTheGrade() {
        assertThat(AttemptResultStatus.fromEvaluation("GRADED", GRADE)).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(AttemptResultStatus.fromEvaluation("GRADED", null)).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        assertThat(AttemptResultStatus.fromEvaluation(EvaluationStatus.PENDING, GRADE))
                .isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        assertThat(AttemptResultStatus.fromEvaluation(EvaluationStatus.NO_ANSWERS, null))
                .isEqualTo(AttemptResultStatus.NO_ANSWERS);
    }

    @Test
    @DisplayName("HU107-CA1 · HU82 · con el aviso del motor el intento vencio, aunque tenga nota")
    void engineExpiredAtMarksCorrectionExpired() {
        assertThat(AttemptResultStatus.fromEvaluation("GRADED", GRADE, WHEN))
                .isEqualTo(AttemptResultStatus.CORRECTION_EXPIRED);
        assertThat(AttemptResultStatus.fromEvaluation(EvaluationStatus.EXPIRED, null, null))
                .isEqualTo(AttemptResultStatus.CORRECTION_EXPIRED);
        assertThat(AttemptResultStatus.fromEvaluation("GRADED", GRADE, null)).isEqualTo(AttemptResultStatus.GRADED);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102 · el rechazo de la entrega tardia manda sobre el resto")
    void lateRejectionWinsOverEverything() {
        assertThat(AttemptResultStatus.fromEvaluation(EvaluationStatus.EXPIRED, GRADE, WHEN, WHEN))
                .isEqualTo(AttemptResultStatus.LATE_REJECTED);
        assertThat(AttemptResultStatus.fromEvaluation("GRADED", GRADE, null, WHEN))
                .isEqualTo(AttemptResultStatus.LATE_REJECTED);
    }
}
