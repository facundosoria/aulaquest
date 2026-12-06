package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
import jakarta.validation.ConstraintViolation;
import org.springframework.validation.ObjectError;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the facts a Bean Validation violation carries and turns them into the
 * contract vocabulary: the per-field {@code code} the frontend branches on and
 * the interpolation {@code params} it feeds its messages with.
 *
 * <p>Body violations and query/path parameter violations arrive through
 * different Spring exceptions, but both expose the same constraint descriptor,
 * so they resolve to the same code and the same params.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ConstraintAnalyzer {

    /** Simple name of the constraint whose rejected length decides the code. */
    private static final String SIZE_CONSTRAINT = "Size";

    /** Constraint attributes the frontend interpolates in its messages. */
    private static final List<String> INTERPOLATED_ATTRIBUTES =
            List.of("min", "max", "value", "regexp", "integer", "fraction");

    private ConstraintAnalyzer() {
    }

    /**
     * Recovers the Bean Validation violation Spring keeps behind a body error,
     * so the body path extracts the same interpolation params the query and
     * path parameter path extracts.
     *
     * @param error the body violation
     * @return the violation behind the error, or {@code null} for binding failures
     */
    public static ConstraintViolation<?> violationOf(ObjectError error) {
        return error.contains(ConstraintViolation.class) ? error.unwrap(ConstraintViolation.class) : null;
    }

    /**
     * Names the per-field code the frontend branches on, refining
     * {@code @Size} by comparing the rejected length with the declared bounds
     * so too short and too long stop sharing a single code.
     *
     * @param constraint simple name of the constraint annotation
     * @param violation violation carrying the rejected value, may be null
     * @return the per-field validation code
     */
    public static FieldValidationErrorCodeDto codeFor(String constraint,
            ConstraintViolation<?> violation) {
        if (SIZE_CONSTRAINT.equals(constraint)) {
            return sizeCodeFor(violation);
        }
        return codeFor(constraint);
    }

    /**
     * Picks from the constraint attributes the ones the frontend interpolates
     * in its messages ({@code min}, {@code max}, {@code value}, ...), in the
     * same order every time so the payload stays deterministic.
     *
     * @param violation violation carrying the constraint descriptor, may be null
     * @return the interpolation params, empty when the constraint has none
     */
    public static Map<String, Object> paramsFor(ConstraintViolation<?> violation) {
        if (violation == null) {
            return Map.of();
        }
        Map<String, Object> attributes = violation.getConstraintDescriptor().getAttributes();
        Map<String, Object> params = new LinkedHashMap<>();
        for (String name : INTERPOLATED_ATTRIBUTES) {
            if (attributes.containsKey(name)) {
                params.put(name, attributes.get(name));
            }
        }
        return params;
    }

    private static FieldValidationErrorCodeDto codeFor(String constraint) {
        String code = constraint == null ? "" : constraint;
        switch (code) {
            case "NotNull", "NotEmpty", "NotBlank":
                return FieldValidationErrorCodeDto.REQUIRED;
            case "Size", "Min", "Max", "DecimalMin", "DecimalMax", "Positive", "PositiveOrZero",
                    "Negative", "NegativeOrZero", "Digits":
                return FieldValidationErrorCodeDto.OUT_OF_RANGE;
            case "Email", "Pattern", "URL":
                return FieldValidationErrorCodeDto.INVALID_FORMAT;
            default:
                return FieldValidationErrorCodeDto.INVALID_VALUE;
        }
    }

    /**
     * Reports a {@code @Size} violation as too short or too long depending on
     * which bound the rejected value broke.
     *
     * @param violation the size violation, may be null
     * @return too-short, too-long or the generic out-of-range fallback
     */
    private static FieldValidationErrorCodeDto sizeCodeFor(ConstraintViolation<?> violation) {
        if (violation == null) {
            return FieldValidationErrorCodeDto.OUT_OF_RANGE;
        }
        int length = lengthOf(violation.getInvalidValue());
        if (length < 0) {
            return FieldValidationErrorCodeDto.OUT_OF_RANGE;
        }
        Map<String, Object> attributes = violation.getConstraintDescriptor().getAttributes();
        if (attributes.get("min") instanceof Number min && length < min.intValue()) {
            return FieldValidationErrorCodeDto.TOO_SHORT;
        }
        if (attributes.get("max") instanceof Number max && length > max.intValue()) {
            return FieldValidationErrorCodeDto.TOO_LONG;
        }
        return FieldValidationErrorCodeDto.OUT_OF_RANGE;
    }

    /**
     * Measures the value a size constraint rejected, whatever its type.
     *
     * @param value rejected string, collection, map or array
     * @return its length, or {@code -1} when the type carries no length
     */
    private static int lengthOf(Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value != null && value.getClass().isArray()) {
            return Array.getLength(value);
        }
        return -1;
    }
}
