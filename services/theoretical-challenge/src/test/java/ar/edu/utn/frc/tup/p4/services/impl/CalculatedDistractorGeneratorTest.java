package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.CalculatedVariable;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU38-CA4: las opciones de una calculada de opcion multiple son todas distintas. */
class CalculatedDistractorGeneratorTest {

    private final CalculatedDistractorGeneratorImpl generator =
            new CalculatedDistractorGeneratorImpl(new Exp4jFormulaEvaluator());

    private static CalculatedDefinition integers(final String formula, final int min, final int max) {
        return new CalculatedDefinition(formula, List.of(
                new CalculatedVariable("x", BigDecimal.valueOf(min), BigDecimal.valueOf(max), CalculatedVariable.Kind.INTEGER)));
    }

    @RepeatedTest(20)
    @DisplayName("HU38-CA4: los distractores son distintos entre si y del correcto, y el correcto esta una sola vez")
    void optionsAreDistinctAndContainTheCorrectOnce() {
        final List<BigDecimal> options = generator.options(integers("x * 3", 1, 50),
                Map.of("x", new BigDecimal("7")), 3, new SplittableRandom());

        assertThat(options).hasSize(4);
        assertThat(new TreeSet<>(options)).hasSize(4);
        assertThat(options.stream().filter(option -> option.compareTo(new BigDecimal("21")) == 0)).hasSize(1);
    }

    @Test
    @DisplayName("HU38-CA4: distintos significa distintos como los ve el alumno, con 2 decimales")
    void optionsAreDistinctAtTwoDecimals() {
        final CalculatedDefinition tiny = new CalculatedDefinition("x / 1000", List.of(
                new CalculatedVariable("x", new BigDecimal("1"), new BigDecimal("9000"), CalculatedVariable.Kind.INTEGER)));

        final List<BigDecimal> options = generator.options(tiny, Map.of("x", new BigDecimal("1234")), 3,
                new SplittableRandom(1));

        assertThat(options).allSatisfy(option -> assertThat(option.scale()).isEqualTo(2));
        assertThat(new TreeSet<>(options)).hasSize(4);
    }

    @Test
    @DisplayName("HU38: si los re-sorteos no alcanzan, el intento igual recibe opciones distintas (relleno)")
    void aFormulaWithFewResultsIsFilledWithOffsets() {
        final List<BigDecimal> options = generator.options(integers("x", 1, 2), Map.of("x", BigDecimal.ONE), 3,
                new SplittableRandom(5));

        assertThat(new TreeSet<>(options)).hasSize(4);
    }

    @Test
    @DisplayName("HU38: la posicion de la correcta varia entre intentos (no es siempre la misma)")
    void theCorrectPositionVaries() {
        final TreeSet<Integer> positions = new TreeSet<>();
        final SplittableRandom random = new SplittableRandom(3);
        for (int i = 0; i < 40; i++) {
            final List<BigDecimal> options = generator.options(integers("x * 3", 1, 50),
                    Map.of("x", new BigDecimal("7")), 3, random);
            positions.add(indexOf(options, new BigDecimal("21")));
        }
        assertThat(positions).containsExactly(0, 1, 2, 3);
    }

    @Test
    @DisplayName("HU38 escenario 4: canGenerate distingue una formula con resultados variados de una constante")
    void canGenerateDetectsConstantFormulas() {
        assertThat(generator.canGenerate(integers("x * 3", 1, 50), 3)).isTrue();
        assertThat(generator.canGenerate(integers("0 * x + 5", 1, 50), 2)).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU38: un sorteo que no da numero (division por cero puntual) se descarta y se sigue buscando")
    void aDrawThatIsNotANumberIsSkipped() {
        final FormulaEvaluator evaluator = mock(FormulaEvaluator.class);
        when(evaluator.result(eq("x"), any()))
                .thenReturn(new BigDecimal("10"))
                .thenThrow(new IllegalArgumentException("el resultado no es finito"))
                .thenReturn(new BigDecimal("20"), new BigDecimal("30"), new BigDecimal("40"));
        final CalculatedDistractorGeneratorImpl scripted = new CalculatedDistractorGeneratorImpl(evaluator);

        final List<BigDecimal> options = scripted.options(integers("x", 1, 1000), Map.of("x", BigDecimal.ONE), 3,
                new SplittableRandom(1));

        assertThat(options).extracting(option -> option.stripTrailingZeros().toPlainString())
                .containsExactlyInAnyOrder("10", "20", "30", "40");
        // 1 del correcto + 1 sorteo descartado + 3 distractores: el error no cuenta como distractor ni corta la busqueda.
        verify(evaluator, times(5)).result(eq("x"), any());
    }

    private static int indexOf(final List<BigDecimal> options, final BigDecimal value) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).compareTo(value) == 0) {
                return i;
            }
        }
        return -1;
    }
}
