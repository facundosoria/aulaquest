package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** HU53 y HU51 (CI-66): la regla de seleccion que comparten el registro del recalculo y la vista del impacto. */
class RecalculationSelectionTest {

    private static final BigDecimal GRADE = new BigDecimal("80.00");

    private static final Instant AT = Instant.parse("2026-10-20T00:00:00Z");

    @Test
    @DisplayName("HU53: toma las pendientes y las que tienen nota recuperable")
    void pendingAndRecoverableAreEligible() {
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.PENDING, null, null, null)).isTrue();
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.FINAL, GRADE, null, null)).isTrue();
    }

    @Test
    @DisplayName("HU53: no reabre las dadas de baja, las finales sin nota, las vencidas ni las que el motor vencio o rechazo")
    void closedOnesAreNotEligible() {
        assertThat(RecalculationSelection.eligible(true, EvaluationStatus.PENDING, null, null, null)).isFalse();
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.FINAL, null, null, null)).isFalse();
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.EXPIRED, GRADE, null, null)).isFalse();
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.FINAL, GRADE, AT, null)).isFalse();
        assertThat(RecalculationSelection.eligible(false, EvaluationStatus.PENDING, null, null, AT)).isFalse();
    }

    @Test
    @DisplayName("HU53: una edicion toca las entregas no vacias que respondieron alguna version de la pregunta")
    void anEditTouchesTheAnswersOfItsQuestion() {
        assertThat(RecalculationSelection.touches(Set.of(70L), 7L, Set.of(69L, 70L))).isTrue();
        assertThat(RecalculationSelection.touches(Set.of(80L), 7L, Set.of(69L, 70L))).isFalse();
        assertThat(RecalculationSelection.touches(Set.of(), 7L, Set.of(70L))).isFalse();
    }

    @Test
    @DisplayName("HU53: un cambio de ponderacion toca todas las entregas no vacias")
    void aPointsChangeTouchesEveryNonEmptySubmission() {
        assertThat(RecalculationSelection.touches(Set.of(80L), null, Set.of())).isTrue();
        assertThat(RecalculationSelection.touches(Set.of(), null, Set.of())).isFalse();
    }
}
