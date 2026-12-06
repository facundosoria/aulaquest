package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse.CriterionScore;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse.PenaltyScore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D24 T-R3 (review PR #165): el desglose por criterio se guarda solo con {@code ai_outcome = APPLIED} y solo si
 * todas las entradas cumplen {@code OpenAnswerCriterionScore} (4.36.0). Si una no cumple, no se guarda ninguna.
 */
class SuggestionDetailWriterTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** Un caracter fuera del BMP: un code point, dos unidades UTF-16. */
    private static final String EMOJI = new String(Character.toChars(0x1F600));
    private static final CriterionScore VALID = new CriterionScore("concepto", "Concepto", new BigDecimal("60"), 1.0,
            "Explica bien el concepto");

    private static OpenAnswerCorrectionResponse answer(final String aiOutcome, final List<CriterionScore> scores) {
        return new OpenAnswerCorrectionResponse(false, true, "RUBRIC_NOT_MET", "AI", "RUBRIC", null, List.of(),
                List.of(), false, "open-answer-ai-v3", aiOutcome, 0.4, "Cumple a medias", "open-answer-rubric-v2",
                "modelo-r1", scores, null, null, null);
    }

    private static JsonNode criteriaScoresOf(final OpenAnswerCorrectionResponse answer) {
        return MAPPER.readTree(SuggestionDetailWriter.toJson(MAPPER, answer)).path("criteria_scores");
    }

    @Test
    @DisplayName("D24 T-R3 / review PR #165 I2: con APPLIED y todas las entradas validas se guarda el desglose, en orden")
    void anAppliedValidBreakdownIsStored() {
        final CriterionScore bounds = new CriterionScore("ejemplo", "Ejemplo", new BigDecimal("40"), 0.0,
                "x".repeat(SuggestionDetailWriter.MAX_JUSTIFICATION_LENGTH));

        final JsonNode scores = criteriaScoresOf(answer("APPLIED", List.of(VALID, bounds)));

        assertThat(scores.size()).isEqualTo(2);
        assertThat(scores.get(0).path("key").stringValue()).isEqualTo("concepto");
        assertThat(scores.get(0).path("score").doubleValue()).isEqualTo(1.0);
        assertThat(scores.get(1).path("score").doubleValue()).isEqualTo(0.0);
        assertThat(scores.get(1).path("justification").stringValue()).hasSize(SuggestionDetailWriter.MAX_JUSTIFICATION_LENGTH);
    }

    @Test
    @DisplayName("D24 T-R3 / review PR #165 I3: el limite de justification se cuenta en code points: 1000 emojis se guardan")
    void aJustificationOfAThousandSupplementaryCodePointsIsStored() {
        final CriterionScore emojis = new CriterionScore("ejemplo", "Ejemplo", new BigDecimal("40"), 0.5,
                EMOJI.repeat(SuggestionDetailWriter.MAX_JUSTIFICATION_LENGTH));

        final JsonNode scores = criteriaScoresOf(answer("APPLIED", List.of(VALID, emojis)));

        assertThat(scores.size()).isEqualTo(2);
        assertThat(scores.get(1).path("justification").stringValue()).isEqualTo(emojis.justification());
    }

    @ParameterizedTest(name = "ai_outcome {0}")
    @MethodSource("notApplied")
    @DisplayName("D24 T-R3 / review PR #165 I1: sin ai_outcome APPLIED no se guarda un desglose residual")
    void aBreakdownWithoutAppliedIsNotStored(final String aiOutcome) {
        assertThat(criteriaScoresOf(answer(aiOutcome, List.of(VALID))).isMissingNode()).isTrue();
    }

    static Stream<String> notApplied() {
        return Stream.of("NOT_APPLIED", "UNAVAILABLE", "OTRO_VALOR", null);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidEntries")
    @DisplayName("D24 T-R3 / review PR #165 I2: una entrada fuera del contrato descarta todo el desglose")
    void oneInvalidEntryDropsTheWholeBreakdown(final String why, final CriterionScore invalid) {
        final JsonNode scores = criteriaScoresOf(answer("APPLIED", Arrays.asList(VALID, invalid, VALID)));

        assertThat(scores.isMissingNode()).as(why).isTrue();
    }

    static Stream<Arguments> invalidEntries() {
        final BigDecimal weight = new BigDecimal("40");
        return Stream.of(
                Arguments.of("entrada nula", null),
                Arguments.of("sin key", new CriterionScore(null, "Ejemplo", weight, 0.5, "Flojo")),
                Arguments.of("sin name", new CriterionScore("ejemplo", null, weight, 0.5, "Flojo")),
                Arguments.of("sin weight", new CriterionScore("ejemplo", "Ejemplo", null, 0.5, "Flojo")),
                Arguments.of("sin score", new CriterionScore("ejemplo", "Ejemplo", weight, null, "Flojo")),
                Arguments.of("score mayor a 1", new CriterionScore("ejemplo", "Ejemplo", weight, 1.5, "Flojo")),
                Arguments.of("score negativo", new CriterionScore("ejemplo", "Ejemplo", weight, -0.2, "Flojo")),
                Arguments.of("sin justification", new CriterionScore("ejemplo", "Ejemplo", weight, 0.5, null)),
                Arguments.of("justification de mas de 1000", new CriterionScore("ejemplo", "Ejemplo", weight, 0.5,
                        "x".repeat(SuggestionDetailWriter.MAX_JUSTIFICATION_LENGTH + 1))),
                Arguments.of("justification de 1001 emojis", new CriterionScore("ejemplo", "Ejemplo", weight, 0.5,
                        EMOJI.repeat(SuggestionDetailWriter.MAX_JUSTIFICATION_LENGTH + 1))));
    }

    @Test
    @DisplayName("D24 T-R3: descartar el desglose no toca el resto del detalle (score y justification de la sugerencia)")
    void droppingTheBreakdownKeepsTheRestOfTheDetail() {
        final CriterionScore outOfRange = new CriterionScore("ejemplo", "Ejemplo", BigDecimal.ONE, 2.0, "Flojo");

        final JsonNode detail = MAPPER.readTree(SuggestionDetailWriter.toJson(MAPPER,
                answer("APPLIED", List.of(VALID, outOfRange))));

        assertThat(detail.path("criteria_scores").isMissingNode()).isTrue();
        assertThat(detail.path("score").doubleValue()).isEqualTo(0.4);
        assertThat(detail.path("justification").stringValue()).isEqualTo("Cumple a medias");
    }

    private static final PenaltyScore PENALTY = new PenaltyScore("sin_ejemplo", "Sin ejemplo", new BigDecimal("30"),
            0.5, 0.15, "El ejemplo esta incompleto");

    private static OpenAnswerCorrectionResponse penalized(final String aiOutcome, final Double rubricScore,
                                                          final List<PenaltyScore> penalties) {
        return new OpenAnswerCorrectionResponse(false, true, "RUBRIC_NOT_MET", "AI", "RUBRIC", null, List.of(),
                List.of(), false, "open-answer-ai-v3", aiOutcome, 0.65, "Cumple a medias", "open-answer-rubric-v1-p1",
                "modelo-r1", null, rubricScore, penalties, null);
    }

    @Test
    @DisplayName("Penalizaciones: con APPLIED se guardan rubric_score y el desglose; score sigue siendo el neto")
    void anAppliedPenaltyBreakdownIsStored() {
        final JsonNode detail = MAPPER.readTree(SuggestionDetailWriter.toJson(MAPPER,
                penalized("APPLIED", 0.8, List.of(PENALTY))));

        assertThat(detail.path("score").doubleValue()).isEqualTo(0.65);
        assertThat(detail.path("rubric_score").doubleValue()).isEqualTo(0.8);
        final JsonNode stored = detail.path("penalty_scores").get(0);
        assertThat(stored.path("key").stringValue()).isEqualTo("sin_ejemplo");
        assertThat(stored.path("weight").decimalValue()).isEqualByComparingTo("30");
        assertThat(stored.path("breach").doubleValue()).isEqualTo(0.5);
        assertThat(stored.path("deduction").doubleValue()).isEqualTo(0.15);
        assertThat(stored.path("justification").stringValue()).isEqualTo("El ejemplo esta incompleto");
    }

    static Stream<Arguments> droppedPenaltyBreakdowns() {
        final BigDecimal weight = BigDecimal.TEN;
        return Stream.of(
                Arguments.of("sin APPLIED", penalized("NOT_APPLIED", 0.8, List.of(PENALTY))),
                Arguments.of("sin rubric_score", penalized("APPLIED", null, List.of(PENALTY))),
                Arguments.of("rubric_score fuera de rango", penalized("APPLIED", 1.2, List.of(PENALTY))),
                Arguments.of("breach fuera de rango", penalized("APPLIED", 0.8, List.of(PENALTY,
                        new PenaltyScore("formato", "Formato", weight, 1.5, 0.1, "Mal")))),
                Arguments.of("deduction sin valor", penalized("APPLIED", 0.8, List.of(PENALTY,
                        new PenaltyScore("formato", "Formato", weight, 1.0, null, "Mal")))),
                Arguments.of("sin justification", penalized("APPLIED", 0.8, List.of(PENALTY,
                        new PenaltyScore("formato", "Formato", weight, 1.0, 0.1, null)))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("droppedPenaltyBreakdowns")
    @DisplayName("Penalizaciones: el desglose es todo o nada, como el de criterios; el resto del detalle queda")
    void anInvalidPenaltyBreakdownIsDropped(final String why, final OpenAnswerCorrectionResponse answer) {
        final JsonNode detail = MAPPER.readTree(SuggestionDetailWriter.toJson(MAPPER, answer));

        assertThat(detail.path("penalty_scores").isMissingNode()).isTrue();
        assertThat(detail.path("rubric_score").isMissingNode()).isTrue();
        assertThat(detail.path("score").doubleValue()).isEqualTo(0.65);
    }
}
