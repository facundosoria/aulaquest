package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU33/HU54: la unica cuenta de la nota, la que comparten la correccion manual y el recalculo. */
class GradeConsolidatorTest {

    private static final UUID EVALUATION = UUID.randomUUID();
    private final GradeConsolidator consolidator = new GradeConsolidator();

    @Test
    @DisplayName("D-G: 3 preguntas de 33,33 todas bien dan 100,00; una mal, 66,67")
    void normalizesTheGradeByTheTotalPossible() {
        final GradeConsolidator.Consolidation allRight = consolidator.consolidate(List.of(
                item(1L, "33.33", "33.33"), item(2L, "33.33", "33.33"), item(3L, "33.33", "33.33")));
        final GradeConsolidator.Consolidation oneWrong = consolidator.consolidate(List.of(
                item(1L, "33.33", "33.33"), item(2L, "33.33", "33.33"), item(3L, "33.33", "0")));

        assertThat(allRight.total()).isEqualByComparingTo("100.00");
        assertThat(oneWrong.total()).isEqualByComparingTo("66.67");
    }

    @Test
    @DisplayName("D-G: con puntajes que suman 100,00 la nota no cambia respecto de la suma")
    void aContentThatAddsUpToAHundredKeepsItsGrade() {
        assertThat(GradeConsolidator.normalize(new BigDecimal("75.50"), new BigDecimal("100.00")))
                .isEqualByComparingTo("75.50");
        assertThat(GradeConsolidator.normalize(new BigDecimal("-5"), new BigDecimal("100.00")))
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU33: suma los puntajes y deja la nota con dos decimales (CI-69)")
    void sumsTheScoresWithTwoDecimals() {
        final GradeConsolidator.Consolidation result = consolidator.consolidate(List.of(
                item(1L, "50.00", "40"), item(2L, "50.00", "35.5")));

        assertThat(result.isComplete()).isTrue();
        assertThat(result.total()).isEqualByComparingTo("75.50");
        assertThat(result.total().scale()).isEqualTo(2);
        assertThat(result.isCompatible()).isTrue();
    }

    @Test
    @DisplayName("HU33: mientras falte una pregunta no hay total")
    void hasNoTotalWhileAQuestionIsPending() {
        final GradeConsolidator.Consolidation result = consolidator.consolidate(List.of(
                item(1L, "50.00", "40.00"), item(2L, "50.00", null)));

        assertThat(result.isComplete()).isFalse();
        assertThat(result.total()).isNull();
    }

    @Test
    @DisplayName("HU33: una penalizacion no deja la nota debajo de cero")
    void neverGoesBelowZero() {
        final GradeConsolidator.Consolidation result = consolidator.consolidate(List.of(
                item(1L, "50.00", "-30.00"), item(2L, "50.00", "10.00")));

        assertThat(result.total()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §4.3): un puntaje que supera el nuevo maximo se informa y no se toca")
    void reportsAManualScoreAboveTheNewMaximum() {
        final EvaluationItemEntity reweighted = item(2L, "20.00", "35.00");

        final GradeConsolidator.Consolidation result = consolidator.consolidate(List.of(
                item(1L, "80.00", "60.00"), reweighted));

        assertThat(result.isCompatible()).isFalse();
        assertThat(result.incompatibleManualItems()).containsExactly(2L);
        assertThat(reweighted.getPointsObtained()).isEqualByComparingTo("35.00");
    }

    private static EvaluationItemEntity item(final Long contentItemId, final String assigned, final String obtained) {
        return new EvaluationItemEntity(EVALUATION, contentItemId, new BigDecimal(assigned),
                obtained == null ? null : new BigDecimal(obtained));
    }
}
