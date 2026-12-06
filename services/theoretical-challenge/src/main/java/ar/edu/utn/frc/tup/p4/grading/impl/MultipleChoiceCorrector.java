package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Set;

/**
 * Corrige opcion multiple (HU32) segun el modo de su clave ({@code scoring.mode},
 * ver {@link ar.edu.utn.frc.tup.p4.models.ScoringMode}).
 *
 * <p>Sin {@code scoring}, una clave con {@code weights} se corrige por pesos con piso 0
 * (HU69) y una sin pesos, con su unica {@code correct_index} (HU32).</p>
 *
 * <p>La respuesta trae {@code selected_indexes} cuando la pregunta deja marcar
 * varias, o {@code selected_index} cuando es de una sola; se aceptan las dos en
 * cualquier modo. Sin nada marcado la pregunta vale 0: el piso castiga el
 * error, no la pregunta en blanco.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MultipleChoiceCorrector implements Corrector {

    /** Total de una clave sin pesos positivos: los pesos se cargan en porcentaje. */
    private static final BigDecimal PERCENT = new BigDecimal("100");

    /** Decimales de la fraccion, como los demas correctores parciales. */
    private static final int FRACTION_SCALE = 4;

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MULTIPLE_CHOICE;
    }

    /**
     * Corrige las opciones marcadas con el modo y el piso de la clave.
     *
     * @param criterion trae {@code correct_index}, y segun el modo {@code weights} o
     *                  {@code correct_indexes}, mas el {@code scoring} opcional
     * @param response  trae {@code selected_indexes} o {@code selected_index}
     * @return la fraccion obtenida, entre el piso de la pregunta y 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (response == null || !response.isObject() || criterion == null || !criterion.isObject()) {
            return BigDecimal.ZERO;
        }
        final Set<Integer> selected = selectedOf(response);
        if (selected.isEmpty()) {
            return BigDecimal.ZERO;
        }
        final BigDecimal floor = ScoringRule.floorOf(criterion);
        return switch (ScoringRule.modeOf(criterion)) {
            case SINGLE -> single(criterion, selected, floor);
            case WEIGHTED -> weighted(criterion, selected, floor);
            case ALL_OR_NOTHING -> allOrNothing(correctOf(criterion), selected, floor);
            case PARTIAL_WRONG_CANCELS -> partialWrongCancels(correctOf(criterion), selected, floor);
        };
    }

    /**
     * Una sola correcta: solo esa, y sola, vale 100 %; cualquier otra marca es un error.
     *
     * @param criterion la clave, con {@code correct_index}
     * @param selected  lo que marco el alumno, no vacio
     * @param floor     el piso de la pregunta
     * @return 1 si marco solo la correcta; el piso si no
     */
    private static BigDecimal single(final JsonNode criterion, final Set<Integer> selected, final BigDecimal floor) {
        final JsonNode correct = criterion.path("correct_index");
        if (!correct.canConvertToInt()) {
            return BigDecimal.ZERO;
        }
        return selected.equals(Set.of(correct.asInt())) ? BigDecimal.ONE : floor;
    }

    /**
     * Suma de los pesos marcados sobre la suma de los positivos de la clave, entre el piso y 100 %.
     *
     * @param criterion la clave, con un peso por opcion en {@code weights}
     * @param selected  lo que marco el alumno, no vacio
     * @param floor     el piso de la pregunta
     * @return la suma de los pesos marcados como fraccion de los positivos, recortada al piso y a 1
     */
    private static BigDecimal weighted(final JsonNode criterion, final Set<Integer> selected, final BigDecimal floor) {
        final JsonNode weights = criterion.path("weights");
        BigDecimal sum = BigDecimal.ZERO;
        for (final Integer index : selected) {
            final JsonNode weight = weights.path(index);
            if (weight.isNumber()) {
                sum = sum.add(weight.decimalValue());
            }
        }
        final BigDecimal fraction = sum.divide(positiveTotalOf(weights), FRACTION_SCALE, RoundingMode.HALF_UP);
        return fraction.max(floor).min(BigDecimal.ONE);
    }

    /**
     * La suma de los pesos positivos de la clave, que vale el 100 % de la pregunta. Con 33,33 en tres
     * correctas suma 99,99: marcarlas todas vale 1 y no 0,9999.
     *
     * @param weights los pesos de la clave
     * @return la suma de los positivos; 100 si la clave no tiene ninguno, para no dividir por cero
     */
    private static BigDecimal positiveTotalOf(final JsonNode weights) {
        if (!weights.isArray()) {
            return PERCENT;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (final JsonNode weight : weights) {
            if (weight.isNumber() && weight.decimalValue().signum() > 0) {
                total = total.add(weight.decimalValue());
            }
        }
        return total.signum() > 0 ? total : PERCENT;
    }

    /**
     * Exactamente las correctas: 100 %; una incorrecta: el piso; incompleto: 0.
     *
     * @param correct  las opciones correctas
     * @param selected lo que marco el alumno, no vacio
     * @param floor    el piso de la pregunta
     * @return 1, 0 o el piso
     */
    private static BigDecimal allOrNothing(final Set<Integer> correct, final Set<Integer> selected,
                                           final BigDecimal floor) {
        if (correct.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (!correct.containsAll(selected)) {
            return floor;
        }
        return selected.equals(correct) ? BigDecimal.ONE : BigDecimal.ZERO;
    }

    /**
     * Cada correcta marcada suma su parte; una incorrecta lleva la pregunta al piso.
     *
     * @param correct  las opciones correctas
     * @param selected lo que marco el alumno, no vacio
     * @param floor    el piso de la pregunta
     * @return la parte de las correctas que marco, o el piso si marco una incorrecta
     */
    private static BigDecimal partialWrongCancels(final Set<Integer> correct, final Set<Integer> selected,
                                                  final BigDecimal floor) {
        if (correct.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (!correct.containsAll(selected)) {
            return floor;
        }
        return BigDecimal.valueOf(selected.size())
                .divide(BigDecimal.valueOf(correct.size()), FRACTION_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Las opciones correctas de los modos que las marcan sin pesos.
     *
     * <p>Sale de {@code correct_indexes}; si una clave vieja no lo trae, de las
     * opciones con peso positivo, y si tampoco, de {@code correct_index}.</p>
     *
     * @param criterion la clave
     * @return los indices correctos, vacio si la clave no dice ninguno
     */
    private static Set<Integer> correctOf(final JsonNode criterion) {
        final Set<Integer> correct = integersOf(criterion.path("correct_indexes"));
        if (!correct.isEmpty()) {
            return correct;
        }
        final JsonNode weights = criterion.path("weights");
        for (int index = 0; index < weights.size(); index++) {
            if (weights.path(index).isNumber() && weights.path(index).decimalValue().signum() > 0) {
                correct.add(index);
            }
        }
        final JsonNode single = criterion.path("correct_index");
        if (correct.isEmpty() && single.canConvertToInt()) {
            correct.add(single.asInt());
        }
        return correct;
    }

    /**
     * Lo que marco el alumno, en cualquiera de las dos formas de la respuesta.
     *
     * @param response la respuesta, un objeto
     * @return los indices marcados, vacio si no marco nada valido
     */
    private static Set<Integer> selectedOf(final JsonNode response) {
        final JsonNode many = response.path("selected_indexes");
        if (many.isArray()) {
            return integersOf(many);
        }
        final JsonNode one = response.path("selected_index");
        final Set<Integer> selected = new HashSet<>();
        if (one.isIntegralNumber() && one.canConvertToInt()) {
            selected.add(one.asInt());
        }
        return selected;
    }

    /**
     * Los enteros de un arreglo, ignorando lo que no lo sea.
     *
     * @param array el nodo, que puede no ser un arreglo
     * @return los enteros, sin repetir
     */
    private static Set<Integer> integersOf(final JsonNode array) {
        final Set<Integer> values = new HashSet<>();
        if (array.isArray()) {
            for (final JsonNode value : array) {
                if (value.isIntegralNumber() && value.canConvertToInt()) {
                    values.add(value.asInt());
                }
            }
        }
        return values;
    }
}
