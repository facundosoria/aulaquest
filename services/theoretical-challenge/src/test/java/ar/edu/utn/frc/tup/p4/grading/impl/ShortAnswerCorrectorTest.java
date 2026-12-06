package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * HU41, HU75 - Short answer grading (#3084, #3089, #7457).
 *
 * <p>By default, answers are compared after stripping accents, lowercasing, and trimming
 * whitespace. When fuzzy_tolerance is enabled, adaptive Levenshtein distance is applied.</p>
 */
class ShortAnswerCorrectorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String CRITERION = "{\"answers\":[\"Madrid\"]}";

    private final ShortAnswerCorrector corrector = new ShortAnswerCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    /**
     * Builds {@code {"answer": text}}.
     */
    private static JsonNode answer(final String text) {
        return MAPPER.readTree("{\"answer\":\"" + text + "\"}");
    }

    @Test
    @DisplayName("supportedType is SHORT_ANSWER")
    void supportedType_isShortAnswer() {
        assertEquals(ItemType.SHORT_ANSWER, corrector.supportedType());
    }

    @Test
    @DisplayName("BDD 1 - 'madrid ' against an accepted 'Madrid' scores 1")
    void score_bdd1LowercaseWithTrailingSpaceScoresOne() {
        assertThat(corrector.score(json(CRITERION), answer("madrid "))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Madrid", "MADRID", "madrid", "MaDrId", "  Madrid  ", "  mAdRiD ", "\\tMadrid\\n", "\\n MADRID \\t"})
    @DisplayName("Case and surrounding whitespace variations score 1")
    void score_caseAndSurroundingWhitespaceVariationsScoreOne(final String given) {
        assertThat(corrector.score(json(CRITERION), answer(given))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("Accents are ignored on the student side")
    void score_accentsIgnoredOnTheStudentSide() {
        assertThat(corrector.score(json("{\"answers\":[\"Bogota\"]}"), answer(" BOGOTÁ")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("Accents are ignored on the criterion side")
    void score_accentsIgnoredOnTheCriterionSide() {
        assertThat(corrector.score(json("{\"answers\":[\"Bogotá\"]}"), answer("bogota")))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("Any of the accepted answers scores 1, not only the first one")
    void score_anyAcceptedAnswerScoresOne() {
        final JsonNode criterion = json("{\"answers\":[\"Madrid\",\"Villa y Corte\"]}");

        assertThat(corrector.score(criterion, answer("villa y corte "))).isEqualByComparingTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Barcelona", "Madri", "Madrid, Espana", "Ma drid", "Madrid.", "", "   "})
    @DisplayName("Different, partial or blank answers score 0")
    void score_differentPartialOrBlankAnswersScoreZero(final String given) {
        assertThat(corrector.score(json(CRITERION), answer(given))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("An unanswered question scores 0 without throwing")
    void score_unansweredScoresZero() {
        assertThat(corrector.score(json(CRITERION), MissingNode.getInstance())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(json(CRITERION), null)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"answer\":7}", "{\"answer\":null}", "{\"answer\":[\"Madrid\"]}",
        "[\"Madrid\"]", "\"Madrid\""})
    @DisplayName("CA8 - a malformed answer scores 0 without throwing")
    void score_malformedScoresZero(final String response) {
        assertThat(corrector.score(json(CRITERION), json(response))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Adaptive Levenshtein allows 1 typo on medium words (5-8 chars) when fuzzy_tolerance is enabled")
    void score_hu75MediumWordTolerance() {
        final JsonNode criterion = json("{\"answers\":[\"Madrid\"],\"fuzzy_tolerance\":true}");

        // Madrid (6 letras): tolera 1 error
        assertThat(corrector.score(criterion, answer("Madri"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("Madridd"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("Madrix"))).isEqualByComparingTo(BigDecimal.ONE);

        // 2 errores en palabra de 6 letras es rechazado
        assertThat(corrector.score(criterion, answer("Madxx"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Adaptive Levenshtein allows up to 2 typos on long words (> 8 chars)")
    void score_hu75LongWordTolerance() {
        final JsonNode criterion = json("{\"answers\":[\"Algoritmo\"],\"fuzzy_tolerance\":true}");

        // Algoritmo (9 letras): tolera hasta 2 errores
        assertThat(corrector.score(criterion, answer("Algoritmo"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("algoritmo "))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("Algoritno"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("Algoritnx"))).isEqualByComparingTo(BigDecimal.ONE);

        // 3 errores es rechazado
        assertThat(corrector.score(criterion, answer("Algorixxx"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Short words (<= 4 chars) require exact match even with fuzzy_tolerance enabled")
    void score_hu75ShortWordZeroTolerance() {
        final JsonNode criterion = json("{\"answers\":[\"HTTP\"],\"fuzzy_tolerance\":true}");

        // HTTP (4 letras): tolerancia 0 (coincidencia exacta)
        assertThat(corrector.score(criterion, answer("http"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("HTTP"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("  http  "))).isEqualByComparingTo(BigDecimal.ONE);

        // Cualquier error tipográfico en siglas/palabras cortas es rechazado
        assertThat(corrector.score(criterion, answer("htp"))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(criterion, answer("httpp"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Commas are preserved and not split into multiple variants")
    void score_hu75CommasPreservedWithoutSplit() {
        final JsonNode cityCriterion = json("{\"answers\":[\"Buenos Aires, Argentina\"]}");
        assertThat(corrector.score(cityCriterion, answer("Buenos Aires, Argentina"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(cityCriterion, answer("Argentina"))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(corrector.score(cityCriterion, answer("Buenos Aires"))).isEqualByComparingTo(BigDecimal.ZERO);

        final JsonNode piCriterion = json("{\"answers\":[\"3,14\"]}");
        assertThat(corrector.score(piCriterion, answer("3,14"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(piCriterion, answer("3"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Multiple valid answers in array are evaluated individually")
    void score_hu75MultipleAcceptedAnswersInArray() {
        final JsonNode exactCriterion = json("{\"answers\":[\"PostgreSQL\", \"Postgres\"]}");
        assertThat(corrector.score(exactCriterion, answer("postgres"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(exactCriterion, answer("postgresql"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(exactCriterion, answer("postgre"))).isEqualByComparingTo(BigDecimal.ZERO);

        final JsonNode fuzzyCriterion = json("{\"answers\":[\"PostgreSQL\", \"Postgres\"],\"fuzzy_tolerance\":true}");
        assertThat(corrector.score(fuzzyCriterion, answer("postgre"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(fuzzyCriterion, answer("mysql"))).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU75 - Normalización NFD descarta marcas diacríticas aceptando respuestas sin tildes (ej. diseño y diseno equivalentes)")
    void score_hu75EnyeNormalization() {
        final JsonNode criterion = json("{\"answers\":[\"Diseño\"]}");
        assertThat(corrector.score(criterion, answer("diseno"))).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(corrector.score(criterion, answer("Diseño"))).isEqualByComparingTo(BigDecimal.ONE);
    }

    /**
     * HU41, HU75 - Casos borde de la correccion de respuesta corta: respuestas invalidas, normalizacion,
     * limites de la tolerancia de Levenshtein y la politica de la enie de Rosco.
     */
    @Nested
    @DisplayName("casos borde")
    class EdgeCases {

        private static final JsonMapper MAPPER = JsonMapper.builder().build();

        private final ShortAnswerCorrector corrector = new ShortAnswerCorrector();

        private static ObjectNode criterion(final boolean fuzzy, final String... answers) {
            final ObjectNode node = MAPPER.createObjectNode();
            final ArrayNode array = node.putArray("answers");
            for (final String answer : answers) {
                array.add(answer);
            }
            if (fuzzy) {
                node.put("fuzzy_tolerance", true);
            }
            return node;
        }

        private static ObjectNode rosco(final String... answers) {
            return criterion(false, answers).put(RoscoPolicy.PRESERVE_ENYE, true);
        }

        private static ObjectNode response(final String text) {
            return MAPPER.createObjectNode().put("answer", text);
        }

        private BigDecimal score(final JsonNode criterion, final String given) {
            return corrector.score(criterion, response(given));
        }

        @Test
        @DisplayName("soporta SHORT_ANSWER")
        void supportedType() {
            assertThat(corrector.supportedType()).isEqualTo(ItemType.SHORT_ANSWER);
        }

        @Nested
        @DisplayName("las respuestas invalidas dan cero")
        class InvalidResponses {

            @Test
            void nullResponse() {
                assertThat(corrector.score(criterion(false, "x"), null)).isEqualByComparingTo(BigDecimal.ZERO);
            }

            @Test
            void nullNodeResponse() {
                assertThat(corrector.score(criterion(false, "x"), NullNode.getInstance())).isEqualByComparingTo("0");
            }

            @Test
            void missingNodeResponse() {
                assertThat(corrector.score(criterion(false, "x"), MissingNode.getInstance())).isEqualByComparingTo("0");
            }

            @ParameterizedTest(name = "respuesta {0}")
            @ValueSource(strings = {"\"x\"", "[\"x\"]", "1", "true"})
            void nonObjectResponse(final String raw) {
                assertThat(corrector.score(criterion(false, "x"), MAPPER.readTree(raw))).isEqualByComparingTo("0");
            }

            @ParameterizedTest(name = "campo answer {0}")
            @ValueSource(strings = {"{}", "{\"answer\":null}", "{\"answer\":1}", "{\"answer\":true}",
                    "{\"answer\":[\"x\"]}", "{\"answer\":{\"v\":\"x\"}}", "{\"Answer\":\"x\"}"})
            void nonTextAnswer(final String raw) {
                assertThat(corrector.score(criterion(false, "x"), MAPPER.readTree(raw))).isEqualByComparingTo("0");
            }

            @ParameterizedTest(name = "respuesta en blanco [{0}]")
            @ValueSource(strings = {"", " ", "   ", "\t", "\n "})
            void blankAnswer(final String text) {
                assertThat(score(criterion(true, "x"), text)).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("una respuesta en blanco nunca acierta, ni contra una aceptada en blanco")
            void blankVersusBlank() {
                assertThat(score(criterion(false, ""), "")).isEqualByComparingTo("0");
                assertThat(score(criterion(false, "  "), " ")).isEqualByComparingTo("0");
            }
        }

        @Nested
        @DisplayName("forma del criterion")
        class CriterionShape {

            @Test
            @DisplayName("sin arreglo de respuestas da cero")
            void missingAnswers() {
                assertThat(corrector.score(MAPPER.createObjectNode(), response("x"))).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("un arreglo de respuestas vacio da cero")
            void emptyAnswers() {
                assertThat(score(criterion(false), "x")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("se saltean respuestas aceptadas que no son texto, una posterior igual acierta")
            void skipsNonText() {
                final ObjectNode criterion = MAPPER.createObjectNode();
                criterion.putArray("answers").add(1).addNull().add(true).add("Lima");
                assertThat(score(criterion, "lima")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("una respuesta aceptada numerica no coincide con su forma de texto")
            void numericAcceptedNotMatched() {
                final ObjectNode criterion = MAPPER.createObjectNode();
                criterion.putArray("answers").add(42);
                assertThat(score(criterion, "42")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("una respuesta aceptada en blanco se ignora, no funciona como comodin")
            void blankAcceptedIgnored() {
                assertThat(score(criterion(true, " ", "Roma"), "x")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("puede acertar la segunda de varias respuestas aceptadas")
            void matchesAnyAccepted() {
                assertThat(score(criterion(false, "Buenos Aires", "CABA", "Capital Federal"), "caba"))
                        .isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("se ignoran campos extra en la respuesta")
            void extraResponseFields() {
                final ObjectNode response = response("Roma").put("time_ms", 1000).put("other", "x");
                assertThat(corrector.score(criterion(false, "Roma"), response)).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("fuzzy_tolerance=false se comporta como ausente")
            void fuzzyFalse() {
                final ObjectNode criterion = criterion(false, "Madrid").put("fuzzy_tolerance", false);
                assertThat(score(criterion, "Madri")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("el resultado es exactamente ONE o ZERO, nunca otra escala")
            void binaryResult() {
                assertThat(score(criterion(false, "Roma"), "Roma")).isSameAs(BigDecimal.ONE);
                assertThat(score(criterion(false, "Roma"), "Paris")).isSameAs(BigDecimal.ZERO);
            }

            @Test
            @DisplayName("corregir no modifica el criterion")
            void criterionNotMutated() {
                final ObjectNode criterion = criterion(true, "Madrid");
                final JsonNode copy = criterion.deepCopy();
                score(criterion, "madri");
                assertThat(criterion).isEqualTo(copy);
            }
        }

        @Nested
        @DisplayName("normalizacion sin Rosco")
        class Normalization {

            @ParameterizedTest(name = "[{0}] coincide con [{1}]")
            @CsvSource(delimiter = '|', value = {
                    "diseno|Diseño",
                    "DISEÑO|diseño",
                    "  Madrid  |Madrid",
                    "canción|cancion",
                    "pingüino|pinguino",
                    "ÁÉÍÓÚ|aeiou",
                    "Ça va|ca va"
            })
            void matches(final String given, final String accepted) {
                assertThat(score(criterion(false, accepted), given)).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("una respuesta NFD coincide con una aceptada NFC")
            void nfdVersusNfc() {
                assertThat(score(criterion(false, "café"), "café")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("no se colapsan los espacios internos")
            void internalSpacesMatter() {
                assertThat(score(criterion(false, "new york"), "new  york")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("no se quita la puntuacion")
            void punctuationMatters() {
                assertThat(score(criterion(false, "Madrid"), "Madrid.")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("una subcadena no es acierto")
            void substringNotMatch() {
                assertThat(score(criterion(false, "Madrid"), "Mad")).isEqualByComparingTo("0");
                assertThat(score(criterion(false, "Mad"), "Madrid")).isEqualByComparingTo("0");
            }
        }

        @Nested
        @DisplayName("limites de la tolerancia")
        class Fuzzy {

            @ParameterizedTest(name = "{0} contra {1} -> {2}")
            @CsvSource({
                    "gato, gata, 0",
                    "gato, gat, 0",
                    "sol, so, 0",
                    "perro, pero, 1",
                    "perro, perros, 1",
                    "perro, perra, 1",
                    "perro, pera, 0",
                    "Madrid, Madird, 0",
                    "abcdefgh, abcdefgx, 1",
                    "abcdefgh, abcdefxx, 0",
                    "abcdefghi, abcdefgxx, 1",
                    "abcdefghi, abcdefxxx, 0",
                    "Argentina, Argnetina, 1",
                    "Argentina, Argentna, 1",
                    "Argentina, Argentinaaa, 1",
                    "Argentina, Argentinaaaa, 0",
                    "Argentina, Arg, 0"
            })
            void boundaries(final String accepted, final String given, final int expected) {
                assertThat(score(criterion(true, accepted), given)).isEqualByComparingTo(BigDecimal.valueOf(expected));
            }

            @Test
            @DisplayName("la tolerancia sigue el largo de la aceptada, no el de la dada")
            void dependsOnTargetLength() {
                assertThat(score(criterion(true, "gato"), "gatos")).isEqualByComparingTo("0");
                assertThat(score(criterion(true, "gatos"), "gato")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("la tolerancia se mide despues de normalizar (sin tildes ni mayusculas)")
            void afterNormalization() {
                assertThat(score(criterion(true, "Programación"), "PROGRAMACIN")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("un doble espacio interno es una edicion y se tolera en palabras largas")
            void doubleSpace() {
                assertThat(score(criterion(true, "new york"), "new  york")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("la tolerancia acepta cualquier respuesta aceptada dentro del margen")
            void anyAccepted() {
                assertThat(score(criterion(true, "gato", "elefante"), "elefnte")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("los textos muy largos se corrigen bien")
            void veryLongStrings() {
                final String target = "a".repeat(2000);
                assertThat(score(criterion(true, target), "b".repeat(2000))).isEqualByComparingTo("0");
                assertThat(score(criterion(true, target), "a".repeat(1998) + "bb")).isEqualByComparingTo("1");
            }
        }

        @Nested
        @DisplayName("politica de la enie de Rosco")
        class Rosco {

            @Test
            @DisplayName("con la politica, n y enie son letras distintas")
            void enieDistinct() {
                assertThat(score(rosco("Ñandú"), "nandu")).isEqualByComparingTo("0");
                assertThat(score(rosco("nandu"), "ñandu")).isEqualByComparingTo("0");
            }

            @Test
            @DisplayName("sin la politica, la enie se vuelve n")
            void enieFoldsWithoutPolicy() {
                assertThat(score(criterion(false, "Ñandú"), "nandu")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("con la politica, igual se ignoran tildes y mayusculas")
            void accentsStillIgnored() {
                assertThat(score(rosco("Ñandú"), "ÑANDU")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("una enie NFD coincide con una enie NFC")
            void nfdEnie() {
                assertThat(score(rosco("ñandu"), "ñandu")).isEqualByComparingTo("1");
                assertThat(score(rosco("Ñandu"), "ñandu")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("con la politica, se recortan los espacios de los extremos")
            void trims() {
                assertThat(score(rosco("araña"), "  araña ")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("preserve_enye=false se comporta como la respuesta corta comun")
            void policyFalse() {
                final ObjectNode criterion = criterion(false, "Ñandú").put(RoscoPolicy.PRESERVE_ENYE, false);
                assertThat(score(criterion, "nandu")).isEqualByComparingTo("1");
            }

            @Test
            @DisplayName("la tolerancia tambien aplica con la politica de Rosco")
            void fuzzyWithRosco() {
                final ObjectNode criterion = rosco("montaña").put("fuzzy_tolerance", true);
                assertThat(score(criterion, "montana")).isEqualByComparingTo("1");
                assertThat(score(criterion, "montaña")).isEqualByComparingTo("1");
            }
        }
    }
}
