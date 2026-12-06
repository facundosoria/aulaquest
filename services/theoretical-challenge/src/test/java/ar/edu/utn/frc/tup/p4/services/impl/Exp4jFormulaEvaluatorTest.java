package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Exp4jFormulaEvaluatorTest {
    @Test
    @DisplayName("BAN-06 HU38 - validar miles de formulas no llena la cache")
    void validationDoesNotFillTheCache() {
        final Exp4jFormulaEvaluator cached = new Exp4jFormulaEvaluator();
        for (int index = 0; index < 3000; index++) {
            assertTrue(cached.isValid("x+" + index));
            assertThat(cached.extractVariables("x+" + index)).containsExactly("x");
        }
        assertThat(cached.cachedCount()).isZero();
    }

    @Test
    @DisplayName("BAN-06 HU38 - evaluar miles de formulas distintas no supera el limite de la cache")
    void evaluationKeepsTheCacheBounded() {
        final Exp4jFormulaEvaluator cached = new Exp4jFormulaEvaluator();
        for (int index = 0; index < 3000; index++) {
            assertThat(cached.evaluate("x+" + index, Map.of("x", 1.0))).isCloseTo(1.0 + index, within(1e-9));
        }
        assertThat(cached.cachedCount()).isEqualTo(Exp4jFormulaEvaluator.MAX_CACHED);
        // La mas reciente sigue y da el mismo resultado; una invalida no se guarda.
        assertThat(cached.evaluate("x+2999", Map.of("x", 2.0))).isCloseTo(3001.0, within(1e-9));
        assertThatThrownBy(() -> cached.evaluate("x+", Map.of("x", 1.0))).isInstanceOf(IllegalArgumentException.class);
        assertThat(cached.cachedCount()).isEqualTo(Exp4jFormulaEvaluator.MAX_CACHED);
    }

    @Test
    @DisplayName("BAN-06 HU38 - la misma formula se compila una vez y la validacion la reusa")
    void theSameFormulaIsReused() {
        final Exp4jFormulaEvaluator cached = new Exp4jFormulaEvaluator();
        cached.evaluate("a*b", Map.of("a", 2.0, "b", 3.0));
        cached.evaluate("a*b", Map.of("a", 4.0, "b", 5.0));
        assertThat(cached.isValid("a*b")).isTrue();
        assertThat(cached.extractVariables("a*b")).containsExactlyInAnyOrder("a", "b");
        assertThat(cached.cachedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("BAN-06 HU38 - varios hilos evaluan la misma formula cacheada sin mezclar sus variables")
    void concurrentEvaluationsDoNotShareVariables() throws Exception {
        final Exp4jFormulaEvaluator cached = new Exp4jFormulaEvaluator();
        final int threads = 8;
        final int rounds = 2000;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            final List<Future<Boolean>> results = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                final double base = thread;
                results.add(pool.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        final double x = base * rounds + round;
                        if (Math.abs(cached.evaluate("x*2+y", Map.of("x", x, "y", base)) - (x * 2 + base)) > 1e-9) {
                            return false;
                        }
                    }
                    return true;
                }));
            }
            for (final Future<Boolean> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isTrue();
            }
        }
        assertThat(cached.cachedCount()).isEqualTo(1);
    }

    private FormulaEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new Exp4jFormulaEvaluator();
    }

    @Test
    @DisplayName("Evalua correctamente operaciones aritmeticas sin variables")
    void evaluate_simpleArithmetic_returnsCorrectResult() {
        final double result = evaluator.evaluate("2 + 3 * 4", Map.of());
        assertThat(result).isCloseTo(14.0, within(1e-6));
    }

    @Test
    @DisplayName("Evalua correctamente formulas con variables")
    void evaluate_withVariables_returnsCorrectResult() {
        final Map<String, Double> vars = Map.of("x", 5.0, "y", 3.5);
        final double result = evaluator.evaluate("x * 2 + y", vars);
        assertThat(result).isCloseTo(13.5, within(1e-6));
    }

    @Test
    @DisplayName("Evalua funciones matematicas estandar (sqrt, abs)")
    void evaluate_withFunctions_returnsCorrectResult() {
        final Map<String, Double> vars = Map.of("x", 16.0, "y", -4.0);
        final double result = evaluator.evaluate("sqrt(x) + abs(y)", vars);
        assertThat(result).isCloseTo(8.0, within(1e-6));
    }

    @Test
    @DisplayName("Extrae todos los nombres de variables unicos usados en la formula")
    void extractVariables_detectsAllUsedVariables() {
        final Set<String> variables = evaluator.extractVariables("a * x^2 + b * x + c");
        assertThat(variables).containsExactlyInAnyOrder("a", "x", "b", "c");
    }

    @Test
    @DisplayName("Formula sin variables devuelve un conjunto vacio")
    void extractVariables_noVariables_returnsEmptySet() {
        final Set<String> variables = evaluator.extractVariables("100 / 4 + 5");
        assertThat(variables).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Formula nula o en blanco no es valida y devuelve variables vacias")
    void blankFormula_handledGracefully(final String formula) {
        assertFalse(evaluator.isValid(formula));
        assertThat(evaluator.extractVariables(formula)).isEmpty();
    }

    @Test
    @DisplayName("Valida correctamente formulas con sintaxis valida")
    void isValid_validFormulas_returnsTrue() {
        assertTrue(evaluator.isValid("x * 2 + y"));
        assertTrue(evaluator.isValid("sin(x) + cos(y)"));
        assertTrue(evaluator.isValid("(a + b) / (c - d)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "x * (2 +",      // Parentesis sin cerrar
            "* 5 + 2",       // Operador inicial huerfano
            "x + * y",       // Doble operador invalido (+ *)
            "x /"            // Operador final sin operando
    })
    @DisplayName("Detecta sintaxis matematica invalida")
    void isValid_invalidSyntax_returnsFalse(final String invalidFormula) {
        assertFalse(evaluator.isValid(invalidFormula));
    }

    @Test
    @DisplayName("Falla al evaluar si falta el valor de alguna variable requerida")
    void evaluate_missingVariable_throwsIllegalArgumentException() {
        final Map<String, Double> vars = Map.of("x", 5.0);
        assertThatThrownBy(() -> evaluator.evaluate("x + y", vars))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("y");
    }

    @Test
    @DisplayName("Falla al evaluar si la formula es sintacticamente invalida")
    void evaluate_invalidSyntax_throwsIllegalArgumentException() {
        final Map<String, Double> vars = Map.of("x", 5.0);
        assertThatThrownBy(() -> evaluator.evaluate("x * (2 +", vars))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Seguridad: Expresiones con intentos de scripting o RCE son rechazadas")
    void security_maliciousExpressionsRejected() {
        assertFalse(evaluator.isValid("System.exit(0)"));
        assertFalse(evaluator.isValid("Runtime.getRuntime().exec('ls')"));
        assertFalse(evaluator.isValid("import java.lang.Process"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"x > 2", "x = 2", "x == 2", "x; y", "x && y", "\"x\" + 1", "x ? 1 : 2", "new Object()"})
    @DisplayName("HU38 seguridad: un operador fuera de la whitelist aritmetica no es una formula valida")
    void operatorsOutsideTheWhitelistAreRejected(final String formula) {
        assertFalse(evaluator.isValid(formula));
    }

    @Test
    @DisplayName("HU38: una division por cero no se escapa como ArithmeticException, se informa como formula sin numero")
    void divisionByZeroIsReportedAsNotANumber() {
        assertThatThrownBy(() -> evaluator.evaluate("a / b", Map.of("a", 1.0, "b", 0.0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("HU38: NaN o infinito nunca se devuelven como resultado")
    void nonFiniteResultsAreRejected() {
        assertThatThrownBy(() -> evaluator.evaluate("sqrt(x)", Map.of("x", -4.0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evaluator.evaluate("x ^ 1000", Map.of("x", 10.0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("HU38: el resultado con BigDecimal devuelve la precision de evaluate")
    void resultReturnsEvaluatedPrecision() {
        assertThat(evaluator.result("x * 3", Map.of("x", new java.math.BigDecimal("0.1"))).doubleValue())
                .isCloseTo(0.3, within(1e-9));
    }

    @Test
    @DisplayName("HU38: las funciones y constantes del motor no pueden ser nombres de variable")
    void builtinNamesAreReserved() {
        assertTrue(evaluator.isReservedName("pi"));
        assertTrue(evaluator.isReservedName("e"));
        assertTrue(evaluator.isReservedName("sqrt"));
        assertFalse(evaluator.isReservedName("E"));
        assertFalse(evaluator.isReservedName("phi"));
        assertFalse(evaluator.isReservedName("PI"));
        assertFalse(evaluator.isReservedName("base"));
    }

    @Test
    @DisplayName("HU38 review: E y phi son variables validas en las formulas")
    void variableNamesLikeEAndPhiAreValid() {
        assertThat(evaluator.evaluate("E * 2", Map.of("E", 5.0))).isCloseTo(10.0, within(1e-9));
        assertThat(evaluator.evaluate("phi + 1", Map.of("phi", 1.618))).isCloseTo(2.618, within(1e-9));
    }
}
