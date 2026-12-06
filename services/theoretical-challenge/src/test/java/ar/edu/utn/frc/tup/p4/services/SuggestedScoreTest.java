package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D21 (review PR #129) - El puntaje que sugiere el camino con IA: score x el maximo, con la regla de que el score manda.
 * Desde el 2026-11-08, una PARTIAL_COVERAGE lexica sugiere coverage x el maximo ({@link SuggestedScore#fraction}).
 */
class SuggestedScoreTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final BigDecimal MAX = new BigDecimal("60.00");

    @Test
    @DisplayName("D21 - con score, el puntaje es score x el maximo, acotado y con 2 decimales")
    void withScoreWeighsTheMaximum() {
        assertThat(SuggestedScore.points(MAX, 0.5, true)).isEqualByComparingTo("30.00");
        assertThat(SuggestedScore.points(MAX, 0.0, true)).isEqualByComparingTo("0.00");
        assertThat(SuggestedScore.points(MAX, 1.0, false)).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("D21 (review PR #129) - con score, manda el score aunque correct sea false (credito parcial de la rubrica)")
    void scoreWinsOverCorrect() {
        assertThat(SuggestedScore.points(MAX, 0.9, false)).isEqualByComparingTo("54.00");
        assertThat(SuggestedScore.points(MAX, 0.2, true)).isEqualByComparingTo("12.00");
    }

    @Test
    @DisplayName("D21 - sin score cae en la decision binaria: el maximo si es correcta, cero si no")
    void withoutScoreFallsBackToTheBinaryDecision() {
        assertThat(SuggestedScore.points(MAX, null, true)).isEqualByComparingTo("60.00");
        assertThat(SuggestedScore.points(MAX, null, false)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("HU91 review 3 - el puntaje redondea HALF_UP en vez de fallar si el maximo trae mas decimales")
    void roundsHalfUp() {
        assertThat(SuggestedScore.points(new BigDecimal("33.335"), null, true)).isEqualByComparingTo("33.34");
        assertThat(SuggestedScore.points(new BigDecimal("33.335"), 1.0, true)).isEqualByComparingTo("33.34");
    }

    @Test
    @DisplayName("D19/D21 - con ai_outcome APPLIED el score se lee del detalle guardado, o null si no es numero")
    void readsTheScoreFromTheDetail() {
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"APPLIED\",\"score\":0.75}"))).isEqualTo(0.75);
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"APPLIED\"}"))).isNull();
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"APPLIED\",\"score\":\"x\"}"))).isNull();
    }

    @Test
    @DisplayName("D21 (review PR #129) - el score solo cuenta con APPLIED: sin ai_outcome o con otro valor se ignora")
    void readsTheScoreOnlyWhenApplied() {
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"score\":0.75}"))).isNull();
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"NOT_APPLIED\",\"score\":0.9}"))).isNull();
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"UNAVAILABLE\",\"score\":0.9}"))).isNull();
        assertThat(SuggestedScore.from(MAPPER.readTree("{\"ai_outcome\":\"MARCIANO\",\"score\":0.9}"))).isNull();
    }

    private static final BigDecimal TEN = new BigDecimal("10.00");
    private static final String PARTIAL = "PARTIAL_COVERAGE";

    private static BigDecimal suggested(final String detail, final String reason, final Boolean suspect,
                                        final boolean correct) {
        return SuggestedScore.points(TEN, SuggestedScore.fraction(MAPPER.readTree(detail), reason, suspect), correct);
    }

    @Test
    @DisplayName("D21 - con APPLIED la fraccion es el score, aunque el motivo sea PARTIAL_COVERAGE")
    void fractionWithAppliedIsTheScore() {
        assertThat(suggested("{\"ai_outcome\":\"APPLIED\",\"score\":0.75,\"coverage\":0.2}", "RUBRIC_NOT_MET", false,
                false)).isEqualByComparingTo("7.50");
        assertThat(suggested("{\"ai_outcome\":\"APPLIED\",\"score\":0.75,\"coverage\":0.2}", PARTIAL, false, false))
                .isEqualByComparingTo("7.50");
    }

    @Test
    @DisplayName("D21 - con APPLIED sin score no se usa la cobertura: cae en la decision binaria")
    void appliedWithoutScoreIgnoresTheCoverage() {
        assertThat(suggested("{\"ai_outcome\":\"APPLIED\",\"coverage\":0.5}", PARTIAL, false, false))
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D21 - FULL_COVERAGE (correct = true) sigue sugiriendo el maximo")
    void fullCoverageSuggestsTheMaximum() {
        assertThat(suggested("{\"coverage\":0.8}", "FULL_COVERAGE", false, true)).isEqualByComparingTo("10.00");
    }

    @ParameterizedTest(name = "detalle {0}")
    @ValueSource(strings = {"{\"coverage\":0.5}", "{\"ai_outcome\":\"NOT_APPLIED\",\"coverage\":0.5}",
        "{\"ai_outcome\":\"UNAVAILABLE\",\"coverage\":0.5}"})
    @DisplayName("Cambio D21 (2026-11-08) - una PARTIAL_COVERAGE lexica sugiere coverage x el maximo: 0,5 sobre 10 da 5,00")
    void partialCoverageWeighsTheMaximum(final String detail) {
        assertThat(suggested(detail, PARTIAL, false, false)).isEqualByComparingTo("5.00");
        assertThat(suggested(detail, PARTIAL, null, false)).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - la parcial redondea HALF_UP a 2 decimales: 0,3333 sobre 10 da 3,33")
    void partialCoverageRoundsHalfUp() {
        assertThat(suggested("{\"coverage\":0.3333}", PARTIAL, false, false)).isEqualByComparingTo("3.33");
        assertThat(suggested("{\"coverage\":0.3335}", PARTIAL, false, false)).isEqualByComparingTo("3.34");
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - la parcial se acota a [0, max] como el score")
    void partialCoverageIsBounded() {
        assertThat(suggested("{\"coverage\":1.4}", PARTIAL, false, false)).isEqualByComparingTo("10.00");
        assertThat(suggested("{\"coverage\":-0.2}", PARTIAL, false, false)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - una PARTIAL_COVERAGE sospechosa sigue sugiriendo 0")
    void aSuspectPartialSuggestsZero() {
        assertThat(suggested("{\"coverage\":0.9}", PARTIAL, true, false)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - una PARTIAL_COVERAGE sin coverage numerica (respuesta vieja) sigue sugiriendo 0")
    void aPartialWithoutCoverageSuggestsZero() {
        assertThat(suggested("{}", PARTIAL, false, false)).isEqualByComparingTo("0.00");
        assertThat(suggested("{\"coverage\":\"0.5\"}", PARTIAL, false, false)).isEqualByComparingTo("0.00");
        assertThat(suggested("{\"coverage\":null}", PARTIAL, false, false)).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest(name = "review_reason {0}")
    @ValueSource(strings = {"NO_COVERAGE", "NO_SUPPORT", "RUBRIC_NOT_MET", "SEMANTIC_UNCERTAIN", "MARCIANO"})
    @DisplayName("Cambio D21 (2026-11-08) - fuera de PARTIAL_COVERAGE la cobertura no cuenta, aunque sea alta "
            + "(NO_COVERAGE incluye respuestas de menos de 3 terminos)")
    void otherReasonsIgnoreTheCoverage(final String reason) {
        assertThat(suggested("{\"coverage\":0.9}", reason, false, false)).isEqualByComparingTo("0.00");
        assertThat(SuggestedScore.fraction(MAPPER.readTree("{\"coverage\":0.9}"), reason, false)).isNull();
    }

    @Test
    @DisplayName("Cambio D21 (2026-11-08) - sin review_reason la cobertura no cuenta")
    void withoutReasonTheCoverageDoesNotCount() {
        assertThat(SuggestedScore.fraction(MAPPER.readTree("{\"coverage\":0.9}"), null, null)).isNull();
    }
}
