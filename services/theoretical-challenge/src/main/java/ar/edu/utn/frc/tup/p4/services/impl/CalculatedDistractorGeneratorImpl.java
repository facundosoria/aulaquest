package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.services.CalculatedDistractorGenerator;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.random.RandomGenerator;

/**
 * Distractores por re-sorteo de las variables (HU38, #3073).
 *
 * <p>Las opciones se guardan con el sorteo del intento ({@code calculated_item_draw}):
 * la vista y la correccion leen las mismas, en el mismo orden, sin volver a generarlas.</p>
 */
@Service
@RequiredArgsConstructor
public final class CalculatedDistractorGeneratorImpl implements CalculatedDistractorGenerator {

    /** Sorteos por distractor antes de rendirse: acota el costo de una formula con pocos resultados. */
    private static final int ATTEMPTS_PER_DISTRACTOR = 20;

    /** Muestras que revisa el alta: alcanzan para ver si la formula da resultados variados. */
    private static final int SAMPLES_CHECKED = 10;

    /** Corrimiento del relleno, relativo al correcto: 10 %. */
    private static final BigDecimal OFFSET_RATIO = new BigDecimal("0.1");

    /** Evalua la formula con cada sorteo. */
    private final FormulaEvaluator evaluator;

    @Override
    public List<BigDecimal> options(final CalculatedDefinition definition, final Map<String, BigDecimal> values,
                                    final int distractorCount, final RandomGenerator random) {
        final BigDecimal correct = CalculatedDefinition.asOption(evaluator.result(definition.formula(), values));
        final List<BigDecimal> options = distractors(definition, correct, distractorCount, random);
        fillWithOffsets(options, correct, distractorCount);
        options.add(random.nextInt(options.size() + 1), correct);
        return options;
    }

    @Override
    public boolean canGenerate(final CalculatedDefinition definition, final int distractorCount) {
        final RandomGenerator random = CalculatedDefinition.validationRandom();
        for (final Map<String, BigDecimal> sample : definition.samples().subList(0, SAMPLES_CHECKED)) {
            final BigDecimal correct = CalculatedDefinition.asOption(evaluator.result(definition.formula(), sample));
            if (distractors(definition, correct, distractorCount, random).size() < distractorCount) {
                return false;
            }
        }
        return true;
    }

    /**
     * Busca distractores re-sorteando las variables.
     *
     * @param definition la formula y las variables
     * @param correct    el resultado correcto, ya redondeado como opcion
     * @param count      cuantos se buscan
     * @param random     la fuente de azar
     * @return hasta {@code count} resultados distintos entre si y del correcto
     */
    private List<BigDecimal> distractors(final CalculatedDefinition definition, final BigDecimal correct,
                                         final int count, final RandomGenerator random) {
        // TreeSet compara con compareTo: 12.0 y 12.00 son el mismo distractor.
        final Set<BigDecimal> found = new TreeSet<>();
        found.add(correct);
        for (int attempt = 0; attempt < count * ATTEMPTS_PER_DISTRACTOR && found.size() <= count; attempt++) {
            try {
                found.add(CalculatedDefinition.asOption(evaluator.result(definition.formula(), definition.draw(random))));
            } catch (IllegalArgumentException notANumber) {
                // Ese sorteo no da un numero (una division por cero puntual): se prueba con otro.
                continue;
            }
        }
        found.remove(correct);
        return new ArrayList<>(found);
    }

    /**
     * Completa con el correcto corrido de a 10 % (o de a 1 si es chico), alternando el signo.
     *
     * @param options las opciones encontradas, se completan en el lugar
     * @param correct el resultado correcto
     * @param count   cuantos distractores tiene que haber
     */
    private static void fillWithOffsets(final List<BigDecimal> options, final BigDecimal correct, final int count) {
        final BigDecimal step = CalculatedDefinition.asOption(correct.abs().multiply(OFFSET_RATIO).max(BigDecimal.ONE));
        for (int k = 1; options.size() < count; k++) {
            final BigDecimal candidate = correct.add(step.multiply(BigDecimal.valueOf(k % 2 == 0 ? -(k / 2) : (k + 1) / 2)));
            if (options.stream().noneMatch(option -> option.compareTo(candidate) == 0)) {
                options.add(candidate);
            }
        }
    }
}
