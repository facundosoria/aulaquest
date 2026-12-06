package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias para {@link ClozeCorrector} (HU40).
 * Cubre las tareas de Taiga:
 * - #3131: Correccion de un item Cloze con >=2 subtipos mezclados, con acierto total.
 * - #3132: Correccion con acierto parcial (puntaje proporcional a los huecos correctos).
 * - #2792: Tests de correccion: puntaje final igual a la suma de los huecos acertados con subtipos mezclados.
 * - #3133: Fallo explicito ante un hueco con subtipo sin Corrector registrado, sin otorgar puntaje parcial.
 * - #3134: Fallo explicito ante inconsistencia entre puntajes parciales y puntaje total del criterio.
 * - #3135: Verificar que el CorrectorCloze no duplica logica de correccion propia de ningun subtipo (delega, no reimplementa).
 */
@DisplayName("ClozeCorrector Unit Tests")
class ClozeCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ClozeCorrector corrector;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        final ObjectProvider<List<Corrector>> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(List.of(
                new MultipleChoiceCorrector(),
                new ShortAnswerCorrector(),
                new NumericCorrector(),
                new TrueFalseCorrector()
        ));
        corrector = new ClozeCorrector(provider);
    }

    @Test
    @DisplayName("TIP-06: el hueco de Rosco conserva la politica al despachar su corrector")
    void roscoBlankPreservesEnye() {
        final JsonNode payload = json("{\"blanks\":[{\"payload\":{\"letter\":\"Ñ\",\"mode\":\"CONTAINS\"}}]}");
        final JsonNode criterion = json("{\"total_points\":100,\"blanks\":[{\"type\":\"SHORT_ANSWER\",\"points\":100,"
                + "\"criterion\":{\"answers\":[\"caña\"]}}]}");
        final JsonNode prepared = RoscoPolicy.forGrading("CLOZE", payload, criterion);
        assertThat(corrector.score(prepared,
                json("{\"blanks\":[{\"index\":0,\"response\":{\"answer\":\"cana\"}}]}"))).isZero();
        assertThat(corrector.score(prepared,
                json("{\"blanks\":[{\"index\":0,\"response\":{\"answer\":\"can\u0303a\"}}]}")))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(criterion.toString()).doesNotContain(RoscoPolicy.PRESERVE_ENYE);
    }

    private static JsonNode json(final String content) {
        try {
            return MAPPER.readTree(content);
        } catch (final Exception e) {
            throw new IllegalArgumentException("Invalid JSON in test: " + content, e);
        }
    }

    @Test
    @DisplayName("supportedType is CLOZE")
    void supportedType_isCloze() {
        assertEquals(ItemType.CLOZE, corrector.supportedType());
    }

    // ---------- #3131: Correccion de un item Cloze con >=2 subtipos mezclados, con acierto total ----------

    @Nested
    @DisplayName("#3131 - Full score with >= 2 distinct subtypes all answered correctly")
    class FullScoreTests {

        @Test
        @DisplayName("Scores 1.0 when student answers both MULTIPLE_CHOICE and SHORT_ANSWER correctly")
        void score_allCorrectWithTwoSubtypesScoresOne() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0, "criterion": { "correct_index": 1 } },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "answer": "Java" } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(BigDecimal.ONE);
        }

        @Test
        @DisplayName("Scores 1.0 when student answers MULTIPLE_CHOICE, TRUE_FALSE and NUMERIC all correctly")
        void score_allCorrectWithThreeSubtypesScoresOne() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.0, "criterion": { "correct_index": 2 } },
                        { "type": "TRUE_FALSE", "points": 30.0, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": 40.0, "criterion": { "expected_value": 42.0, "tolerance": 0.5 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 2 } },
                        { "index": 1, "response": { "value": true } },
                        { "index": 2, "response": { "value": 42.2 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(BigDecimal.ONE);
        }

        @Test
        @DisplayName("Scores 1.0 when criterion uses total_points in snake_case and response uses snake_case keys")
        void score_acceptsSnakeCaseKeysAndScoresOne() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 50.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 25.0, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 25.0, "criterion": { "correct_value": false } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "value": false } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(BigDecimal.ONE);
        }
    }

    // ---------- #3132: Correccion con acierto parcial (puntaje proporcional a los huecos correctos) ----------

    @Nested
    @DisplayName("#3132 - Partial score proportional to correct blanks")
    class PartialScoreTests {

        @Test
        @DisplayName("Scores 0.6 when blank 0 (60 pts) is correct and blank 1 (40 pts) is wrong")
        void score_partialScoreFirstBlankCorrect() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0, "criterion": { "correct_index": 1 } },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "answer": "Python" } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(new BigDecimal("0.6"));
        }

        @Test
        @DisplayName("Scores 0.4 when blank 0 (60 pts) is wrong and blank 1 (40 pts) is correct")
        void score_partialScoreSecondBlankCorrect() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0, "criterion": { "correct_index": 1 } },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "answer": "Java" } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(new BigDecimal("0.4"));
        }

        @Test
        @DisplayName("Three 33,33 blanks (sum 99,99) against total 100: all right scores 1, one right scores ~0.3333")
        void score_thirtyThreePointThreeBlanksNormalizeBySumOfWeights() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 33.33, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 33.33, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": 33.33, "criterion": { "expected_value": 42.0, "tolerance": 0.5 } }
                      ]
                    }
                    """);

            final JsonNode allRight = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "value": true } },
                        { "index": 2, "response": { "value": 42.0 } }
                      ]
                    }
                    """);
            assertThat(corrector.score(criterion, allRight)).isEqualByComparingTo(BigDecimal.ONE);

            final JsonNode oneRight = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "value": false } },
                        { "index": 2, "response": { "value": 0.0 } }
                      ]
                    }
                    """);
            final BigDecimal oneRightScore = corrector.score(criterion, oneRight);
            assertThat(oneRightScore.subtract(new BigDecimal("0.3333")).abs())
                    .isLessThan(new BigDecimal("0.0001"));
        }

        @Test
        @DisplayName("MC weighted blank 33,33 x3: all three marked is 1 for the blank and the total, one is 0,3333")
        void score_mcWeightedBlankNormalizesByPositiveSum() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 100.0,
                          "criterion": { "weights": [33.33, 33.33, 33.33, 0] } }
                      ]
                    }
                    """);

            final JsonNode allMarked = json("""
                    { "blanks": [ { "index": 0, "response": { "selected_indexes": [0, 1, 2] } } ] }
                    """);
            assertThat(corrector.score(criterion, allMarked)).isEqualByComparingTo(BigDecimal.ONE);

            final JsonNode oneMarked = json("""
                    { "blanks": [ { "index": 0, "response": { "selected_indexes": [0] } } ] }
                    """);
            assertThat(corrector.score(criterion, oneMarked)).isEqualByComparingTo(new BigDecimal("0.3333"));
        }

        @Test
        @DisplayName("Scores 0.0 when all blanks are answered incorrectly")
        void score_allWrongScoresZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0, "criterion": { "correct_index": 1 } },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "answer": "C++" } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    // ---------- #2792: Tests de correccion: puntaje final igual a la suma de los huecos acertados ----------

    @Nested
    @DisplayName("#2792 - Final score equals the weighted sum of correct blanks with mixed subtypes")
    class WeightedSumMixedSubtypesTests {

        @Test
        @DisplayName("Correct blanks 0 (30 pts) and 2 (45 pts) out of 100 pts yield 0.75")
        void score_weightedSumOfCorrectBlanksMatchesExpectedFraction() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.0, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 25.0, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": 45.0, "criterion": { "expected_value": 10.0, "tolerance": 0.0 } }
                      ]
                    }
                    """);

            // Student correctly answers blank 0 and blank 2, but fails blank 1
            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "value": false } },
                        { "index": 2, "response": { "value": 10.0 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            // 30 + 0 + 45 = 75 / 100 = 0.75
            assertThat(score).isEqualByComparingTo(new BigDecimal("0.75"));
        }

        @Test
        @DisplayName("Only blank 1 (25 pts) correct out of 100 pts yields 0.25")
        void score_onlyOneBlankCorrectYieldsExactWeight() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 30.0, "criterion": { "correct_index": 0 } },
                        { "type": "TRUE_FALSE", "points": 25.0, "criterion": { "correct_value": true } },
                        { "type": "NUMERIC", "points": 45.0, "criterion": { "expected_value": 10.0, "tolerance": 0.0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "value": true } },
                        { "index": 2, "response": { "value": 99.0 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(new BigDecimal("0.25"));
        }
    }

    // ---------- #3133: Fallo explicito ante un hueco con subtipo sin Corrector registrado ----------

    @Nested
    @DisplayName("#3133 - Blank with unregistered corrector scores zero without breaking others")
    class UnregisteredCorrectorTests {

        @Test
        @DisplayName("A blank with an unregistered or unknown subtype adds 0 and does not grant partial credit")
        void score_blankWithoutCorrectorScoresZeroAndDoesNotBreakOthers() {
            // Setup a restricted corrector provider without SHORT_ANSWER corrector
            @SuppressWarnings("unchecked")
            final ObjectProvider<List<Corrector>> restrictedProvider = mock(ObjectProvider.class);
            when(restrictedProvider.getObject()).thenReturn(List.of(
                    new MultipleChoiceCorrector()
            ));
            final ClozeCorrector localCorrector = new ClozeCorrector(restrictedProvider);

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "SHORT_ANSWER", "points": 50.0, "criterion": { "answers": ["Java"] } },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "answer": "Java" } },
                        { "index": 1, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);

            final BigDecimal score = localCorrector.score(criterion, response);

            // Blank 0 has no registered corrector -> earns 0.0. Blank 1 has corrector -> earns 50.0. Total = 0.5.
            assertThat(score).isEqualByComparingTo(new BigDecimal("0.5"));
        }

        @Test
        @DisplayName("A blank with a completely invalid type string scores 0 and keeps rest working")
        void score_blankWithInvalidTypeStringScoresZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "UNKNOWN_SUBTYPE", "points": 50.0, "criterion": {} },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "data": "any" } },
                        { "index": 1, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(new BigDecimal("0.5"));
        }
    }

    // ---------- #3134: Fallo explicito ante inconsistencia entre puntajes parciales y puntaje total ----------

    @Nested
    @DisplayName("#3134 - Inconsistency between partial points and total points")
    class InconsistentPointsTests {

        @Test
        @DisplayName("Returns 0 when totalPoints is missing or null")
        void score_returnsZeroWhenTotalPointsIsMissing() {
            final JsonNode criterion = json("""
                    {
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            assertThat(score).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("Returns 0 when totalPoints is zero or negative")
        void score_returnsZeroWhenTotalPointsIsZeroOrNegative() {
            final JsonNode zeroTotal = json("""
                    {
                      "total_points": 0.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode negativeTotal = json("""
                    {
                      "total_points": -100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);

            assertThat(corrector.score(zeroTotal, response)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(negativeTotal, response)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("Returns 0 when criterion blanks array is empty or not an array")
        void score_returnsZeroWhenBlanksArrayIsEmptyOrMissing() {
            final JsonNode emptyBlanks = json("{\"total_points\": 100.0, \"blanks\": []}");
            final JsonNode notArrayBlanks = json("{\"total_points\": 100.0, \"blanks\": \"invalid\"}");
            final JsonNode response = json("{\"blanks\": []}");

            assertThat(corrector.score(emptyBlanks, response)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(notArrayBlanks, response)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("Blank with non-numeric or negative points contributes zero")
        void score_blankWithNegativeOrNonNumericPointsContributesZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": -50.0, "criterion": { "correct_index": 0 } },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 0 } },
                        { "index": 1, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);

            final BigDecimal score = corrector.score(criterion, response);

            // Negative points blank contributes 0. Only valid blank 1 contributes 50. Total score = 50 / 100 = 0.5
            assertThat(score).isEqualByComparingTo(new BigDecimal("0.5"));
        }

        @Test
        @DisplayName("HU69 - a negative 5-decimal weight subtracts from its blank; the Cloze total floors at 0")
        void score_blankWithNegativeFiveDecimalWeightFloorsTotalAtZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0,
                          "criterion": { "weights": [83.33333, 16.66667, -83.33333, 0] } },
                        { "type": "MULTIPLE_CHOICE", "points": 40.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            final JsonNode onlyNegative = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_indexes": [2] } },
                        { "index": 1, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);
            // -49.998 (60 pts con -83,33333) + 40 = -9.998: el total no baja de 0
            assertThat(corrector.score(criterion, onlyNegative)).isEqualByComparingTo(BigDecimal.ZERO);

            final JsonNode allRight = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_indexes": [0, 1] } },
                        { "index": 1, "response": { "selected_index": 0 } }
                      ]
                    }
                    """);
            assertThat(corrector.score(criterion, allRight)).isEqualByComparingTo(BigDecimal.ONE);
        }

        @Test
        @DisplayName("Returns 0 when response is null or missing blanks")
        void score_returnsZeroWhenResponseIsNullOrEmpty() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 100.0, "criterion": { "correct_index": 0 } }
                      ]
                    }
                    """);

            assertThat(corrector.score(criterion, null)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(criterion, MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(criterion, json("{}"))).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    // ---------- Pesos negativos en opcion multiple (Moodle): el hueco resta, el total no baja de 0 ----------

    @Nested
    @DisplayName("Negative weights in multiple-choice blanks subtract, and the total floors at the question floor")
    class NegativeWeightTests {

        @Test
        @DisplayName("Correct blank (50 pts) plus a blank with -50 % weight (50 pts) gives the partial sum 0.25")
        void score_correctBlankPlusNegativeBlankGivesPartialSum() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "SHORT_ANSWER", "points": 50.0, "criterion": { "answers": ["Java"] } },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -50] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "answer": "Java" } },
                        { "index": 1, "response": { "selected_index": 1 } }
                      ]
                    }
                    """);

            // 50 + (50 * -0.5) = 25 / 100
            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.25"));
        }

        @Test
        @DisplayName("Un hueco MC con pesos [100, -50] que marca el -50 resta su mitad y el total queda en 0")
        void score_mcBlankWithNegativeOptionSubtractsAndTotalStaysZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 50.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -50] } }
                      ]
                    }
                    """);
            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } }
                      ]
                    }
                    """);

            // 50 * -0.5 = -25 de 50 pts, recortado al piso 0 de la pregunta
            assertThat(corrector.scoreBlanks(criterion, response).getFirst().earned())
                    .isEqualByComparingTo(new BigDecimal("-25"));
            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("Every blank negative gives a total of 0, not a negative grade")
        void score_allBlanksNegativeGivesZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -50] } },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -100] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "selected_index": 1 } }
                      ]
                    }
                    """);

            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("A blank with -100 % weight loses exactly its points, and no more")
        void scoreBlanks_fullNegativeWeightLosesExactlyThePoints() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -100] } },
                        { "type": "SHORT_ANSWER", "points": 50.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "answer": "Java" } }
                      ]
                    }
                    """);

            final List<ClozeCorrector.BlankScore> blanks = corrector.scoreBlanks(criterion, response);
            assertThat(blanks.get(0).earned()).isEqualByComparingTo(new BigDecimal("-50"));
            assertThat(blanks.get(1).earned()).isEqualByComparingTo(new BigDecimal("50"));
            // -50 + 50 = 0 de 100: el total no baja de 0 y no hay ganancia extra
            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("With scoring.floor -100 on the Cloze, every blank at -100 % scores -1 in total")
        void score_clozeFloorMinusOneAllowsNegativeTotal() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "scoring": { "floor": -100 },
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -100] } },
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -100] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_index": 1 } },
                        { "index": 1, "response": { "selected_index": 1 } }
                      ]
                    }
                    """);

            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("-1"));
        }

        @Test
        @DisplayName("Five-decimal weight -83.33333 in a 60 pts blank, plus two correct blanks, gives 0.45001 of 200")
        void score_fiveDecimalNegativeWeightInMixedCloze() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 200.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0,
                          "criterion": { "weights": [83.33333, 16.66667, -83.33333, 0] } },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": { "answers": ["Java"] } },
                        { "type": "SHORT_ANSWER", "points": 100.0, "criterion": { "answers": ["Kotlin"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": { "selected_indexes": [2] } },
                        { "index": 1, "response": { "answer": "Java" } },
                        { "index": 2, "response": { "answer": "Kotlin" } }
                      ]
                    }
                    """);

            // 60 * -0.8333 = -49.998; -49.998 + 40 + 100 = 90.002; 90.002 / 200
            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.45001"));
        }

        @Test
        @DisplayName("An unanswered multiple-choice blank with negative weights still scores 0")
        void score_unansweredNegativeBlankScoresZero() {
            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 50.0, "criterion": { "weights": [100, -100] } },
                        { "type": "SHORT_ANSWER", "points": 50.0, "criterion": { "answers": ["Java"] } }
                      ]
                    }
                    """);

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 1, "response": { "answer": "Java" } }
                      ]
                    }
                    """);

            assertThat(corrector.scoreBlanks(criterion, response).get(0).earned())
                    .isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(criterion, response)).isEqualByComparingTo(new BigDecimal("0.5"));
        }
    }

    // ---------- #3135: Verificar que CorrectorCloze delega y no reimplementa logica de subtipos ----------

    @Nested
    @DisplayName("#3135 - ClozeCorrector strictly delegates to subtype Correctors without duplicating logic")
    class DelegationTests {

        @Test
        @DisplayName("Verifies that score strictly delegates to the injected Correctors with exact parameters")
        void score_strictlyDelegatesToSubtypeCorrectors() {
            final Corrector mockMcCorrector = mock(Corrector.class);
            when(mockMcCorrector.supportedType()).thenReturn(ItemType.MULTIPLE_CHOICE);
            when(mockMcCorrector.score(any(), any())).thenReturn(new BigDecimal("0.75"));

            final Corrector mockSaCorrector = mock(Corrector.class);
            when(mockSaCorrector.supportedType()).thenReturn(ItemType.SHORT_ANSWER);
            when(mockSaCorrector.score(any(), any())).thenReturn(new BigDecimal("0.50"));

            @SuppressWarnings("unchecked")
            final ObjectProvider<List<Corrector>> mockProvider = mock(ObjectProvider.class);
            when(mockProvider.getObject()).thenReturn(List.of(mockMcCorrector, mockSaCorrector));

            final ClozeCorrector delegatingCorrector = new ClozeCorrector(mockProvider);

            final JsonNode mcCriterion = json("{\"correct_index\": 1}");
            final JsonNode saCriterion = json("{\"answers\": [\"Kotlin\"]}");

            final JsonNode criterion = json("""
                    {
                      "total_points": 100.0,
                      "blanks": [
                        { "type": "MULTIPLE_CHOICE", "points": 60.0, "criterion": %s },
                        { "type": "SHORT_ANSWER", "points": 40.0, "criterion": %s }
                      ]
                    }
                    """.formatted(mcCriterion.toString(), saCriterion.toString()));

            final JsonNode mcResponse = json("{\"selected_index\": 1}");
            final JsonNode saResponse = json("{\"text\": \"Kotlin\"}");

            final JsonNode response = json("""
                    {
                      "blanks": [
                        { "index": 0, "response": %s },
                        { "index": 1, "response": %s }
                      ]
                    }
                    """.formatted(mcResponse.toString(), saResponse.toString()));

            final BigDecimal finalScore = delegatingCorrector.score(criterion, response);

            // Verification of delegation: each mock was called exactly once with its specific blank criterion and response
            verify(mockMcCorrector, times(1)).score(eq(mcCriterion), eq(mcResponse));
            verify(mockSaCorrector, times(1)).score(eq(saCriterion), eq(saResponse));

            // Result: (60.0 * 0.75 + 40.0 * 0.50) / 100.0 = (45.0 + 20.0) / 100.0 = 0.65
            assertThat(finalScore).isEqualByComparingTo(new BigDecimal("0.65"));
        }
    }
}
