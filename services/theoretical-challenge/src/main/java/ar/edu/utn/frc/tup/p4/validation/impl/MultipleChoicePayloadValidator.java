package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Valida opcion multiple (HU12): {@code payload.options} trae al menos dos
 * opciones, y el criterio dice cuales son correctas segun como se corrige la
 * pregunta (ver {@link ar.edu.utn.frc.tup.p4.models.ScoringMode}).
 *
 * <p>Sin {@code scoring.mode}, una clave con {@code weights} se valida por pesos
 * (HU69) y una sin pesos, por su {@code correct_index} (HU12). Con modo, pesos
 * para {@code WEIGHTED}, {@code correct_indexes} para {@code ALL_OR_NOTHING} y
 * {@code PARTIAL_WRONG_CANCELS}, y {@code correct_index} para {@code SINGLE}. El
 * piso ({@code scoring.floor}) solo puede ser 0 o -100.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MultipleChoicePayloadValidator implements PayloadValidator {

    /** Cantidad minima de opciones para que la pregunta tenga sentido. */
    private static final int MIN_OPTIONS = 2;

    /** Peso maximo admitido para una opcion. */
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("100");

    /** Peso minimo admitido para una opcion (puede restar). */
    private static final BigDecimal MIN_WEIGHT = new BigDecimal("-100");

    /** Decimales maximos de un peso: 33,33333 se admite (la lista de Moodle), 33,333333 no. */
    private static final int MAX_WEIGHT_DECIMALS = 5;

    /** Suma requerida para los pesos positivos. */
    private static final BigDecimal REQUIRED_POSITIVE_SUM = new BigDecimal("100");

    /** Desvio admitido de la suma de los positivos frente a 100: tres 33,33 suman 99,99 y se aceptan; 99,94 no. */
    private static final BigDecimal POSITIVE_SUM_TOLERANCE = new BigDecimal("0.05");

    /** El campo que senalan las violaciones del criterio de pesos de esta clase. */
    private static final String CRITERION_WEIGHTS_FIELD = "criterion.weights";

    /** El campo de las correctas sin peso, para los mensajes. */
    private static final String CORRECT_INDEXES_FIELD = "criterion.correct_indexes";

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#MULTIPLE_CHOICE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MULTIPLE_CHOICE;
    }

    /**
     * Valida las opciones del payload y el criterio que pide el modo de correccion.
     *
     * @param payload  debe traer {@code options}, un array con al menos {@value MIN_OPTIONS} elementos
     * @param criterion trae {@code weights} (HU69), {@code correct_indexes} o el legado
     *                  {@code correct_index}, y opcionalmente {@code scoring}
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final JsonNode options = payload.path("options");
        final boolean optionsValid = options.isArray() && options.size() >= MIN_OPTIONS;
        if (!optionsValid) {
            violations.add(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_min_size"));
        } else if (!JsonArrays.isTextArray(options)) {
            violations.add(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_must_be_text"));
        } else {
            final List<String> optionValues = JsonArrays.textValuesOf(options);
            if (optionValues.stream().distinct().count() != optionValues.size()) {
                violations.add(new PayloadViolation("payload.options", "item.payload.multiple_choice.options_duplicated"));
            }
        }

        if (!validateScoring(criterion, violations)) {
            return violations;
        }
        switch (ScoringRule.modeOf(criterion)) {
            case WEIGHTED -> validateWeights(criterion.path("weights"), options,
                    optionsValid, violations);
            case ALL_OR_NOTHING, PARTIAL_WRONG_CANCELS -> validateCorrectIndexes(
                    criterion.path("correct_indexes"),
                    optionsValid ? options.size() : -1, violations);
            default -> validateLegacyCorrectIndex(criterion, options, optionsValid, violations);
        }
        return violations;
    }

    /**
     * La forma del {@code scoring}, si viene: un objeto, con un modo conocido y un piso admitido.
     *
     * @param criterion  la clave
     * @param violations donde se agregan los problemas
     * @return {@code false} si el {@code scoring} es tan invalido que no se puede saber que validar despues
     */
    private boolean validateScoring(final JsonNode criterion, final List<PayloadViolation> violations) {
        final JsonNode scoring = criterion.path("scoring");
        if (scoring.isMissingNode() || scoring.isNull()) {
            return true;
        }
        if (!scoring.isObject()) {
            violations.add(new PayloadViolation("criterion.scoring", "item.criterion.scoring.must_be_object"));
            return false;
        }
        if (!ScoringRule.hasValidFloor(criterion)) {
            violations.add(new PayloadViolation("criterion.scoring.floor", "item.criterion.scoring.floor_invalid"));
        }
        if (!scoring.path("mode").isMissingNode() && ScoringRule.declaredModeOf(criterion).isEmpty()) {
            violations.add(new PayloadViolation("criterion.scoring.mode", "item.criterion.multiple_choice.scoring_mode_invalid"));
            return false;
        }
        return true;
    }

    private void validateWeights(final JsonNode weights, final JsonNode options,
            final boolean optionsValid, final List<PayloadViolation> violations) {
        if (!weights.isArray()) {
            violations.add(new PayloadViolation(CRITERION_WEIGHTS_FIELD, "item.criterion.multiple_choice.weights_must_be_array"));
            return;
        }
        if (optionsValid && weights.size() != options.size()) {
            violations.add(new PayloadViolation(CRITERION_WEIGHTS_FIELD, "item.criterion.multiple_choice.weights_count_mismatch"));
            return;
        }
        validateWeightElements(weights, violations);
    }

    private void validateWeightElements(final JsonNode weights, final List<PayloadViolation> violations) {
        BigDecimal positiveSum = BigDecimal.ZERO;
        boolean hasPositive = false;
        for (final JsonNode weight : weights) {
            if (!isValidWeight(weight)) {
                violations.add(new PayloadViolation(CRITERION_WEIGHTS_FIELD, "item.criterion.multiple_choice.weights_out_of_range"));
                return;
            }
            final BigDecimal val = weight.decimalValue();
            if (val.signum() > 0) {
                positiveSum = positiveSum.add(val);
                hasPositive = true;
            }
        }
        if (!hasPositive || positiveSum.subtract(REQUIRED_POSITIVE_SUM).abs().compareTo(POSITIVE_SUM_TOLERANCE) > 0) {
            violations.add(new PayloadViolation(CRITERION_WEIGHTS_FIELD, "item.criterion.multiple_choice.positive_weights_must_sum_100"));
        }
    }

    /**
     * Un peso es un numero entre -100 y 100 con como maximo 5 decimales.
     *
     * @param weight el peso de una opcion
     * @return {@code true} si el peso se puede usar
     */
    private boolean isValidWeight(final JsonNode weight) {
        if (!weight.isNumber()) {
            return false;
        }
        final BigDecimal val = weight.decimalValue();
        return val.compareTo(MIN_WEIGHT) >= 0 && val.compareTo(MAX_WEIGHT) <= 0
                && val.stripTrailingZeros().scale() <= MAX_WEIGHT_DECIMALS;
    }

    /**
     * Al menos una correcta, sin repetir y dentro de las opciones.
     *
     * @param correctIndexes el {@code criterion.correct_indexes}
     * @param optionCount    la cantidad de opciones, o -1 si las opciones ya son invalidas
     * @param violations     donde se agrega el primer problema
     */
    private void validateCorrectIndexes(final JsonNode correctIndexes, final int optionCount,
            final List<PayloadViolation> violations) {
        if (!correctIndexes.isArray() || correctIndexes.isEmpty()) {
            violations.add(new PayloadViolation(CORRECT_INDEXES_FIELD, "item.criterion.multiple_choice.correct_indexes_required"));
            return;
        }
        final Set<Integer> seen = new HashSet<>();
        for (final JsonNode index : correctIndexes) {
            final boolean inRange = index.isIntegralNumber() && index.canConvertToInt() && index.asInt() >= 0
                    && (optionCount < 0 || index.asInt() < optionCount);
            if (!inRange || !seen.add(index.asInt())) {
                violations.add(new PayloadViolation(CORRECT_INDEXES_FIELD, "item.criterion.multiple_choice.correct_indexes_out_of_range"));
                return;
            }
        }
    }

    private void validateLegacyCorrectIndex(final JsonNode criterion, final JsonNode options,
            final boolean optionsValid, final List<PayloadViolation> violations) {
        // La entrada ya esta normalizada a snake_case.
        final JsonNode correctIndex = criterion.path("correct_index");
        if (!correctIndex.isIntegralNumber() || !correctIndex.canConvertToInt()) {
            violations.add(new PayloadViolation("criterion.correct_index", "item.criterion.multiple_choice.correct_index_required"));
        } else if (optionsValid && (correctIndex.asInt() < 0 || correctIndex.asInt() >= options.size())) {
            violations.add(new PayloadViolation("criterion.correct_index", "item.criterion.multiple_choice.correct_index_out_of_range"));
        }
    }
}
