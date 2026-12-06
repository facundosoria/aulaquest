package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.services.impl.CalculatedDistractorGeneratorImpl;
import ar.edu.utn.frc.tup.p4.services.impl.Exp4jFormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * HU38, tareas de testing de los correctores. El {@code criterion} llega como lo arma
 * {@code GradingService}: la clave guardada mas el sorteo del intento en {@code values}
 * (y las opciones en {@code options}).
 *
 * <ul>
 *   <li>#3103: calculada y calculada simple, correctas e incorrectas dentro y fuera del
 *       margen de error, con los bordes exactos.</li>
 *   <li>#3104: opcion multiple con distractores, incluido uno numericamente cercano al
 *       resultado.</li>
 *   <li>#3107: una formula con un operador fuera de la whitelist se rechaza en el
 *       corrector y no se ejecuta, aunque haya llegado a la base sin pasar por el alta.</li>
 * </ul>
 */
class CalculatedCorrectionTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Exp4jFormulaEvaluator EVALUATOR = new Exp4jFormulaEvaluator();

    private static final CalculatedCorrector CALCULATED = new CalculatedCorrector(new NumericCorrector(), EVALUATOR);

    private static final CalculatedSimpleCorrector SIMPLE = new CalculatedSimpleCorrector(new NumericCorrector(), EVALUATOR);

    private static final CalculatedMultipleChoiceCorrector MULTIPLE_CHOICE = new CalculatedMultipleChoiceCorrector(EVALUATOR);

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode value(final String number) {
        return json("{\"value\": " + number + "}");
    }

    private static JsonNode selected(final int index) {
        return json("{\"selected_index\": " + index + "}");
    }

    private static JsonNode criterion(final String formula, final String tolerance, final String values) {
        return json("{\"formula\": \"" + formula + "\", \"tolerance\": " + tolerance + ", \"values\": " + values + "}");
    }

    @Nested
    @DisplayName("#3103 - Calculada y calculada simple con margen de error")
    class ToleranceCorrection {

        static Stream<Arguments> freeCorrectors() {
            return Stream.of(Arguments.of("CALCULATED", CALCULATED), Arguments.of("CALCULATED_SIMPLE", SIMPLE));
        }

        /** 3 * x + 2 con x = 4.25 da 14.75; margen 0.05: acierta en [14.70, 14.80]. */
        private final JsonNode linear = criterion("3 * x + 2", "0.05", "{\"x\": 4.25}");

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - La respuesta exacta acierta")
        void theExactAnswerIsRight(final String type, final Corrector corrector) {
            assertThat(corrector.score(linear, value("14.75"))).isEqualByComparingTo(BigDecimal.ONE);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - Dentro del margen, incluidos los dos bordes exactos, acierta")
        void insideTheToleranceIncludingTheEdgesIsRight(final String type, final Corrector corrector) {
            for (final String inside : List.of("14.70", "14.72", "14.78", "14.80")) {
                assertThat(corrector.score(linear, value(inside))).as(inside).isEqualByComparingTo(BigDecimal.ONE);
            }
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - Apenas fuera del margen, de un lado o del otro, no acierta")
        void justOutsideTheToleranceIsWrong(final String type, final Corrector corrector) {
            for (final String outside : List.of("14.699", "14.801", "15", "0", "-14.75")) {
                assertThat(corrector.score(linear, value(outside))).as(outside).isEqualByComparingTo(BigDecimal.ZERO);
            }
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - Con margen 0 solo acierta el resultado exacto")
        void withZeroToleranceOnlyTheExactResultIsRight(final String type, final Corrector corrector) {
            final JsonNode exact = criterion("2 * x", "0", "{\"x\": 7}");

            assertThat(corrector.score(exact, value("14"))).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(corrector.score(exact, value("14.0001"))).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - Resultados negativos y decimales se corrigen igual")
        void negativeAndDecimalResults(final String type, final Corrector corrector) {
            final JsonNode negative = criterion("x - 10", "0.5", "{\"x\": 3.5}");

            assertThat(corrector.score(negative, value("-6.5"))).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(corrector.score(negative, value("-6.1"))).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(corrector.score(negative, value("6.5"))).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("#3103 - Calculada con varias variables: el margen se mide contra el resultado de ese sorteo")
        void severalVariables() {
            final JsonNode area = criterion("b * h / 2", "0.1", "{\"b\": 7, \"h\": 3}");

            assertThat(CALCULATED.score(area, value("10.5"))).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(CALCULATED.score(area, value("10.6"))).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(CALCULATED.score(area, value("10.61"))).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(CALCULATED.score(area, value("21"))).as("olvidar dividir por 2").isEqualByComparingTo(BigDecimal.ZERO);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("freeCorrectors")
        @DisplayName("#3103 - Una respuesta que no es un numero no acierta y no rompe (HU32-CA8)")
        void aNonNumericAnswerIsWrong(final String type, final Corrector corrector) {
            assertThat(corrector.score(linear, json("{\"value\": \"14.75\"}"))).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(corrector.score(linear, json("{}"))).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    @Nested
    @DisplayName("#3104 - Opcion multiple con distractores, incluido uno cercano al resultado")
    class MultipleChoiceCorrection {

        /** b = 7, h = 3: el correcto es 21.00, y 20.99 y 21.01 son distractores a un centesimo. */
        private final JsonNode closeDistractors = json("""
                {"formula": "b * h", "values": {"b": 7, "h": 3}, "options": [20.99, 21.00, 12, 21.01]}
                """);

        @Test
        @DisplayName("#3104 - Elegir la correcta acierta")
        void theCorrectOptionIsRight() {
            assertThat(MULTIPLE_CHOICE.score(closeDistractors, selected(1))).isEqualByComparingTo(BigDecimal.ONE);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 3})
        @DisplayName("#3104 - Un distractor a un centesimo del resultado no acierta")
        void aDistractorOneHundredthAwayIsWrong(final int index) {
            assertThat(MULTIPLE_CHOICE.score(closeDistractors, selected(index))).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("#3104 - Un distractor lejano no acierta")
        void aFarDistractorIsWrong() {
            assertThat(MULTIPLE_CHOICE.score(closeDistractors, selected(2))).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @ParameterizedTest(name = "resultado {0}: acierta la opcion {1}")
        @CsvSource({"20.994, 0", "20.995, 1", "21.004, 1", "21.005, 2"})
        @DisplayName("#3104 - Con un resultado en el borde del redondeo, acierta la opcion que ve el alumno (HALF_UP a 2)")
        void theRoundingEdgeDecidesTheCloseOptions(final String result, final int rightIndex) {
            final JsonNode criterion = json("""
                    {"formula": "x", "values": {"x": %s}, "options": [20.99, 21.00, 21.01]}
                    """.formatted(result));

            for (int index = 0; index < 3; index++) {
                assertThat(MULTIPLE_CHOICE.score(criterion, selected(index))).as("opcion %d", index)
                        .isEqualByComparingTo(index == rightIndex ? BigDecimal.ONE : BigDecimal.ZERO);
            }
        }

        @Test
        @DisplayName("#3104 - Con opciones del generador real que caen cerca del resultado, solo la correcta acierta")
        void withGeneratedCloseDistractorsOnlyTheCorrectIsRight() {
            final CalculatedDefinition definition = CalculatedDefinition.of(json("""
                    {"variables": [{"name": "x", "min": 2000, "max": 2010, "type": "INTEGER"}]}
                    """), json("{\"formula\": \"x / 100\"}"));
            final CalculatedDistractorGeneratorImpl generator = new CalculatedDistractorGeneratorImpl(EVALUATOR);
            final SplittableRandom random = new SplittableRandom(3104);

            for (int round = 0; round < 50; round++) {
                final Map<String, BigDecimal> values = definition.draw(random);
                final List<BigDecimal> options = generator.options(definition, values, 3, random);
                final ObjectNode criterion = (ObjectNode) json("{\"formula\": \"x / 100\"}");
                criterion.putObject("values").put("x", values.get("x"));
                final ArrayNode shown = criterion.putArray("options");
                options.forEach(shown::add);

                int right = 0;
                for (int index = 0; index < options.size(); index++) {
                    right += MULTIPLE_CHOICE.score(criterion, selected(index)).intValue();
                }
                assertThat(right).as("opciones %s con x = %s", options, values.get("x")).isEqualTo(1);
            }
        }
    }

    @Nested
    @DisplayName("#3107 - Seguridad: el corrector rechaza, sin ejecutar, una formula fuera de la whitelist")
    class CorrectorSecurity {

        /**
         * Formulas que el alta rechazaria, como si hubieran llegado a la base por otro lado
         * (una migracion, una edicion a mano): el corrector no es la primera barrera, pero
         * tampoco puede ser la que las ejecute.
         */
        static Stream<String> outsideTheWhitelist() {
            return Stream.of(
                    "x > 20",
                    "x == 21",
                    "x = 21",
                    "x; 21",
                    "x && 1",
                    "x ? 21 : 0",
                    "System.exit(1)",
                    "java.lang.Runtime.getRuntime().exec('calc')",
                    "java.nio.file.Files.createFile(java.nio.file.Path.of('hu38-3107.txt'))",
                    "Thread.sleep(10000)",
                    "T(java.lang.System).exit(1)",
                    "#{21}",
                    "${21}");
        }

        @ParameterizedTest
        @MethodSource("outsideTheWhitelist")
        @DisplayName("#3107 - Calculada: da 0, no lanza y no ejecuta nada")
        void theFreeCorrectorRejectsIt(final String formula) {
            final ObjectNode criterion = (ObjectNode) json("{\"tolerance\": 1000, \"values\": {\"x\": 21}}");
            criterion.put("formula", formula);
            final long startedAt = System.nanoTime();

            assertThatCode(() -> assertThat(CALCULATED.score(criterion, value("21"))).isEqualByComparingTo(BigDecimal.ZERO))
                    .doesNotThrowAnyException();
            assertThat(SIMPLE.score(criterion, value("1"))).isEqualByComparingTo(BigDecimal.ZERO);
            assertNothingRan(startedAt);
        }

        @ParameterizedTest
        @MethodSource("outsideTheWhitelist")
        @DisplayName("#3107 - Opcion multiple: ninguna opcion acierta, no lanza y no ejecuta nada")
        void theMultipleChoiceCorrectorRejectsIt(final String formula) {
            final ObjectNode criterion = (ObjectNode) json("{\"values\": {\"x\": 21}, \"options\": [0, 1, 21]}");
            criterion.put("formula", formula);
            final long startedAt = System.nanoTime();

            for (int index = 0; index < 3; index++) {
                assertThat(MULTIPLE_CHOICE.score(criterion, selected(index))).isEqualByComparingTo(BigDecimal.ZERO);
            }
            assertNothingRan(startedAt);
        }

        @Test
        @DisplayName("#3107 - La misma pregunta con una formula aritmetica si se corrige: el 0 es por la formula")
        void theSameQuestionWithAnArithmeticFormulaIsGraded() {
            final JsonNode arithmetic = criterion("x", "0", "{\"x\": 21}");

            assertThat(CALCULATED.score(arithmetic, value("21"))).isEqualByComparingTo(BigDecimal.ONE);
        }

        /** Si algo se hubiera ejecutado: la JVM no seguiria, el archivo existiria o habria tardado el sleep. */
        private void assertNothingRan(final long startedAt) {
            assertThat(Path.of("hu38-3107.txt")).doesNotExist();
            assertThat(System.nanoTime() - startedAt).isLessThan(5_000_000_000L);
        }
    }
}
