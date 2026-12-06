package ar.edu.utn.frc.tup.p4.common.exceptions;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import org.springframework.validation.FieldError;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Builds standardized validation error items for RFC 9457 errors list.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public final class ValidationErrors {

    /** Bound parameter key for minimum limit. */
    private static final String MIN = "min";

    /** Bound parameter key for maximum limit. */
    private static final String MAX = "max";

    /** Constraint attribute key for value. */
    private static final String VALUE = "value";

    /** Parameter key for unit of measurement. */
    private static final String UNIT = "unit";

    /** Measurement unit for text length. */
    private static final String UNIT_CHARACTERS = "characters";

    /** Measurement unit for collection size. */
    private static final String UNIT_ITEMS = "items";

    /** Constraint annotations indicating a required value. */
    private static final Set<String> REQUIRED_CONSTRAINTS = Set.of(
            "NotNull", "NotBlank", "NotEmpty");

    /** Constraint annotations indicating text format requirements. */
    private static final Set<String> FORMAT_CONSTRAINTS = Set.of(
            "Email", "Pattern");

    /** Constraint annotations indicating size or length restrictions. */
    private static final Set<String> SIZE_CONSTRAINTS = Set.of(
            "Size", "Length");

    /** Constraint annotations indicating lower bound restrictions. */
    private static final Set<String> LOWER_BOUND_CONSTRAINTS = Set.of(
            "Min", "DecimalMin");

    /** Constraint annotations indicating upper bound restrictions. */
    private static final Set<String> UPPER_BOUND_CONSTRAINTS = Set.of(
            "Max", "DecimalMax");

    /** Constraint annotations indicating two-sided range restrictions. */
    private static final Set<String> BOTH_BOUNDS_CONSTRAINTS = Set.of(
            "Range");

    /** Constraint name for positive values. */
    private static final String POSITIVE = "Positive";

    /** Constraint name for positive or zero values. */
    private static final String POSITIVE_OR_ZERO = "PositiveOrZero";

    /** Constraint name for negative values. */
    private static final String NEGATIVE = "Negative";

    /** Constraint name for negative or zero values. */
    private static final String NEGATIVE_OR_ZERO = "NegativeOrZero";

    /** Constraint annotations indicating sign restrictions. */
    private static final Set<String> SIGN_CONSTRAINTS = Set.of(
            POSITIVE, POSITIVE_OR_ZERO, NEGATIVE, NEGATIVE_OR_ZERO);

    /**
     * Utility constructor preventing instantiation.
     */
    private ValidationErrors() {
    }

    /**
     * Builds one item for the errors array.
     *
     * @param field field name on the wire
     * @param code error code for this field
     * @param params parameters for message interpolation
     * @return standardized map representation
     */
    public static Map<String, Object> item(String field, BackofficeErrorCode code,
                                           Map<String, Object> params) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("field", field);
        result.put("code", code != null ? code.name() : BackofficeErrorCode.VALIDATION_INVALID_VALUE.name());
        result.put("params", params != null ? params : Collections.emptyMap());
        return result;
    }

    /**
     * Maps a Spring FieldError to a standardized error item.
     *
     * @param fieldError validation error on a field
     * @return standardized item map
     */
    public static Map<String, Object> fromFieldError(FieldError fieldError) {
        return fromFieldError(fieldError, null);
    }

    /**
     * Maps a Spring FieldError using the wire name declared on the DTO.
     *
     * @param fieldError validation error on a field
     * @param targetType validated DTO class that declares {@code @JsonProperty}
     * @return standardized item map
     */
    public static Map<String, Object> fromFieldError(FieldError fieldError, Class<?> targetType) {
        if (fieldError == null) {
            return item(null, BackofficeErrorCode.VALIDATION_INVALID_VALUE, Collections.emptyMap());
        }
        String field = WireFieldNames.resolvePath(targetType, fieldError.getField());
        if (fieldError.isBindingFailure()) {
            return item(field, BackofficeErrorCode.VALIDATION_INVALID_FORMAT, Collections.emptyMap());
        }
        try {
            ConstraintViolation<?> cv = fieldError.unwrap(ConstraintViolation.class);
            if (cv != null) {
                return fromViolation(field, cv);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Cannot unwrap, fallback to code name
        }
        String constraint = fieldError.getCode();
        return fromConstraint(field, constraint, Collections.emptyMap(), fieldError.getRejectedValue());
    }

    /**
     * Maps a Bean Validation ConstraintViolation to an error item.
     *
     * @param violation violated constraint
     * @return standardized item map
     */
    public static Map<String, Object> fromConstraintViolation(ConstraintViolation<?> violation) {
        if (violation == null) {
            return item(null, BackofficeErrorCode.VALIDATION_INVALID_VALUE, Collections.emptyMap());
        }
        return fromViolation(resolveField(violation), violation);
    }

    private static Map<String, Object> fromViolation(String field, ConstraintViolation<?> violation) {
        String constraint = (violation.getConstraintDescriptor() != null
                && violation.getConstraintDescriptor().getAnnotation() != null
                && violation.getConstraintDescriptor().getAnnotation().annotationType() != null)
                ? violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()
                : "";
        Map<String, Object> attributes = violation.getConstraintDescriptor() != null
                ? violation.getConstraintDescriptor().getAttributes()
                : Collections.emptyMap();
        Object invalidValue = violation.getInvalidValue();
        return fromConstraint(field, constraint, attributes, invalidValue);
    }

    /**
     * Resolves error item from constraint metadata.
     *
     * @param field field name
     * @param constraint constraint annotation simple name
     * @param attributes annotation attributes
     * @param invalidValue value that violated constraint
     * @return standardized item map
     */
    public static Map<String, Object> fromConstraint(String field, String constraint,
                                                     Map<String, Object> attributes,
                                                     Object invalidValue) {
        String name = constraint != null ? constraint : "";
        if (REQUIRED_CONSTRAINTS.contains(name)) {
            return item(field, BackofficeErrorCode.VALIDATION_REQUIRED, Collections.emptyMap());
        }
        if (FORMAT_CONSTRAINTS.contains(name)) {
            return item(field, BackofficeErrorCode.VALIDATION_INVALID_FORMAT, Collections.emptyMap());
        }
        if (SIZE_CONSTRAINTS.contains(name)) {
            return resolveSize(field, attributes, invalidValue);
        }
        if (isRangeConstraint(name)) {
            return item(field, BackofficeErrorCode.VALIDATION_OUT_OF_RANGE, resolveBounds(name, attributes));
        }
        return item(field, BackofficeErrorCode.VALIDATION_INVALID_VALUE, Collections.emptyMap());
    }

    private static boolean isRangeConstraint(String constraint) {
        return LOWER_BOUND_CONSTRAINTS.contains(constraint)
                || UPPER_BOUND_CONSTRAINTS.contains(constraint)
                || BOTH_BOUNDS_CONSTRAINTS.contains(constraint)
                || SIGN_CONSTRAINTS.contains(constraint);
    }

    private static Map<String, Object> resolveSize(String field, Map<String, Object> attributes,
                                                   Object invalidValue) {
        Object min = attributes != null ? attributes.get(MIN) : null;
        Object max = attributes != null ? attributes.get(MAX) : null;
        String unit = (invalidValue instanceof Collection<?> || invalidValue instanceof Map<?, ?>
                || (invalidValue != null && invalidValue.getClass().isArray()))
                ? UNIT_ITEMS : UNIT_CHARACTERS;

        int length = measureLength(invalidValue);
        if (min instanceof Number minNum && length < minNum.longValue()) {
            return item(field, BackofficeErrorCode.VALIDATION_TOO_SHORT,
                    Map.of(MIN, minNum, UNIT, unit));
        }
        if (max instanceof Number maxNum && length > maxNum.longValue()) {
            return item(field, BackofficeErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX, maxNum, UNIT, unit));
        }
        Map<String, Object> params = new LinkedHashMap<>();
        if (min != null) {
            params.put(MIN, min);
        }
        if (max != null) {
            params.put(MAX, max);
        }
        params.put(UNIT, unit);
        return item(field, BackofficeErrorCode.VALIDATION_OUT_OF_RANGE, params);
    }

    private static int measureLength(Object value) {
        if (value instanceof CharSequence cs) {
            return cs.length();
        }
        if (value instanceof Collection<?> coll) {
            return coll.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value != null && value.getClass().isArray()) {
            return Array.getLength(value);
        }
        return 0;
    }

    private static Map<String, Object> resolveBounds(String constraint, Map<String, Object> attributes) {
        if (SIGN_CONSTRAINTS.contains(constraint)) {
            return resolveSignBounds(constraint);
        }
        if (attributes == null) {
            return Collections.emptyMap();
        }
        return resolveMinMaxBounds(constraint, attributes);
    }

    private static Map<String, Object> resolveMinMaxBounds(String constraint, Map<String, Object> attributes) {
        Map<String, Object> bounds = new LinkedHashMap<>();
        if (LOWER_BOUND_CONSTRAINTS.contains(constraint)) {
            putIfPresent(bounds, MIN, attributes.get(VALUE));
        } else if (UPPER_BOUND_CONSTRAINTS.contains(constraint)) {
            putIfPresent(bounds, MAX, attributes.get(VALUE));
        } else if (BOTH_BOUNDS_CONSTRAINTS.contains(constraint)) {
            putIfPresent(bounds, MIN, attributes.get(MIN));
            putIfPresent(bounds, MAX, attributes.get(MAX));
        }
        return bounds;
    }

    private static void putIfPresent(Map<String, Object> map, String key, Object val) {
        if (val != null) {
            map.put(key, val);
        }
    }

    private static Map<String, Object> resolveSignBounds(String constraint) {
        Map<String, Object> bounds = new LinkedHashMap<>();
        if (POSITIVE.equals(constraint)) {
            bounds.put(MIN, 1);
        } else if (POSITIVE_OR_ZERO.equals(constraint)) {
            bounds.put(MIN, 0);
        } else if (NEGATIVE.equals(constraint)) {
            bounds.put(MAX, -1);
        } else if (NEGATIVE_OR_ZERO.equals(constraint)) {
            bounds.put(MAX, 0);
        }
        return bounds;
    }

    private static String resolveField(ConstraintViolation<?> violation) {
        Path path = violation.getPropertyPath();
        if (path == null) {
            return null;
        }
        Path.Node leaf = null;
        for (Path.Node node : path) {
            leaf = node;
        }
        if (leaf == null) {
            return null;
        }
        Object leafBean = violation.getLeafBean();
        boolean property = leaf.getKind() == ElementKind.PROPERTY && leafBean != null;
        return property ? WireFieldNames.resolveName(leafBean.getClass(), leaf.getName()) : leaf.getName();
    }
}
