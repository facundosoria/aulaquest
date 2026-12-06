package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.StrategyValidationHelper;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;

import java.util.List;
import java.util.Map;

/**
 * Relational checks between the properties of a JSON structure (SL-02):
 * lives (initial_lives <= max_lives) and tolerance (average <= dimension).
 */
final class StructureRelationRules {

    /**
     * Field name used by the lives relation errors.
     */
    private static final String LIVES = "lives";

    /**
     * Field name used by the tolerance relation errors.
     */
    private static final String TOLERANCE = "tolerance";

    /**
     * Maximum percentage limit for tolerance dimension.
     */
    private static final double MAX_TOLERANCE_PERCENTAGE = 100.0;

    /**
     * Maximum allowed lives for PAR-12.
     */
    private static final double MAX_ALLOWED_LIVES = 10.0;

    /**
     * Static rules only: it must not be instantiated.
     */
    private StructureRelationRules() {
    }

    /**
     * Applies the lives and tolerance relations the rules or the map ask for.
     *
     * @param paramKey parameter identifier
     * @param map value under validation
     * @param rules declarative validation rules
     * @param errors collector of the errors found
     */
    static void validate(String paramKey, Map<?, ?> map, Map<String, Object> rules,
                         List<ValidationError> errors) {
        Object relationObj = rules.get("relation");
        String relation = relationObj instanceof String s ? s : "";

        if (relation.contains("initial_lives <= max_lives")
                || ("PAR-12".equals(paramKey) && map.containsKey("initial_lives") && map.containsKey("max_lives"))) {
            validateLivesRelation(paramKey, map, errors);
        }
        if (relation.contains("average <= dimension")
                || ("PAR-14".equals(paramKey) && map.containsKey("average") && map.containsKey("dimension"))) {
            validateToleranceRelation(paramKey, map, errors);
        }
    }

    private static void validateLivesRelation(String paramKey, Map<?, ?> map, List<ValidationError> errors) {
        Object initialObj = map.get("initial_lives");
        Object maxObj = map.get("max_lives");

        if (!(initialObj instanceof Number initialNum) || !(maxObj instanceof Number maxNum)) {
            errors.add(new ValidationError(
                    LIVES,
                    ValidationErrorCode.WRONG_TYPE,
                    "Properties initial_lives and max_lives for " + paramKey + " must be numbers"));
            return;
        }

        if (initialNum.doubleValue() != Math.floor(initialNum.doubleValue())
                || maxNum.doubleValue() != Math.floor(maxNum.doubleValue())) {
            errors.add(new ValidationError(
                    LIVES,
                    ValidationErrorCode.NOT_WHOLE_NUMBER,
                    "Properties initial_lives and max_lives for " + paramKey + " must be whole numbers"));
            return;
        }

        double initial = initialNum.doubleValue();
        double max = maxNum.doubleValue();

        if (initial < 0 || max < 0 || initial > max || max > MAX_ALLOWED_LIVES) {
            errors.add(new ValidationError(
                    LIVES,
                    ValidationErrorCode.INVALID_STRUCTURE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " must satisfy 0 <= initial_lives <= max_lives <= " + (int) MAX_ALLOWED_LIVES));
        }
    }

    private static void validateToleranceRelation(String paramKey, Map<?, ?> map, List<ValidationError> errors) {
        Object avgObj = map.get("average");
        Object dimObj = map.get("dimension");

        if (!(avgObj instanceof Number avgNum) || !(dimObj instanceof Number dimNum)) {
            errors.add(new ValidationError(
                    TOLERANCE,
                    ValidationErrorCode.WRONG_TYPE,
                    "Properties average and dimension for " + paramKey + " must be numbers"));
            return;
        }

        double average = avgNum.doubleValue();
        double dimension = dimNum.doubleValue();

        if (average <= 0 || dimension <= 0 || average > dimension || dimension > MAX_TOLERANCE_PERCENTAGE) {
            errors.add(new ValidationError(
                    TOLERANCE,
                    ValidationErrorCode.INVALID_STRUCTURE,
                    StrategyValidationHelper.VALUE_FOR + paramKey
                            + " must satisfy 0 < average <= dimension <= " + (int) MAX_TOLERANCE_PERCENTAGE));
        }
    }
}
