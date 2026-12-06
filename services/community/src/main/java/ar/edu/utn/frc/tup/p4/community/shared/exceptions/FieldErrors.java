package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import jakarta.validation.ConstraintViolation;
import java.lang.reflect.Array;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.validation.ObjectError;

/**
 * Turns one failed bean-validation constraint into the {@code errors[]} entry of
 * a validation problem: the field, a stable {@link ErrorCode}, the limits the
 * message interpolates and, for compatibility, the framework message. The value
 * the client sent is read only to decide between "too long" and "too short" and
 * is never copied into the response.
 */
// A pure mapping table from constraint to code: splitting it would scatter one decision.
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
final class FieldErrors {

    /** Name of the lower limit in the constraint attributes and in {@code params}. */
    private static final String MIN = "min";

    /** Name of the upper limit in the constraint attributes and in {@code params}. */
    private static final String MAX = "max";

    /** Name of the single limit of {@code Min}, {@code Max} and their decimal variants. */
    private static final String VALUE = "value";

    /** Arguments Bean Validation hands over: the field plus at least one limit. */
    private static final int MIN_ARGUMENTS = 2;

    private FieldErrors() {
    }

    /**
     * Code of a field error and the limits its message interpolates.
     *
     * @param code   stable code of the field error
     * @param params limits to expose, empty when there are none
     */
    private record Classified(ErrorCode code, Map<String, Object> params) {
    }

    /**
     * Builds the entry of one field error.
     *
     * @param field name the client knows the field by
     * @param error the failed constraint
     * @return an ordered map with {@code field}, {@code code}, {@code params} and {@code message}
     */
    static Map<String, Object> of(final String field, final MessageSourceResolvable error) {
        return of(field, error, null);
    }

    /**
     * Builds the entry of one field error of a validated method parameter, where the framework
     * hands over the failed constraint without its descriptor and the value comes with the result.
     *
     * @param field    name the client knows the field by
     * @param error    the failed constraint
     * @param argument value of the validated parameter, used only to tell "too long" from "too short"
     * @return an ordered map with {@code field}, {@code code}, {@code params} and {@code message}
     */
    static Map<String, Object> of(final String field, final MessageSourceResolvable error,
            final Object argument) {
        final ConstraintViolation<?> violation = violationOf(error);
        final String constraint = violation == null ? fallbackConstraint(error)
                : violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        final Map<String, Object> attributes = violation == null ? attributesFromArguments(constraint, error)
                : violation.getConstraintDescriptor().getAttributes();
        final Object invalid = violation == null ? argument : violation.getInvalidValue();

        final Classified classified = classify(constraint, attributes, invalid);
        final Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("field", field);
        entry.put("code", classified.code().name());
        entry.put("params", classified.params());
        entry.put("message", error.getDefaultMessage() == null ? "invalid" : error.getDefaultMessage());
        return entry;
    }

    private static Classified classify(final String constraint, final Map<String, Object> attributes,
            final Object invalid) {
        return switch (constraint) {
            case "NotNull", "NotBlank", "NotEmpty" -> new Classified(ErrorCode.VALIDATION_REQUIRED, Map.of());
            case "Size", "Length" -> sized(attributes, invalid);
            case "Min", "DecimalMin" -> range(MIN, attributes.get(VALUE));
            case "Max", "DecimalMax" -> range(MAX, attributes.get(VALUE));
            case "PositiveOrZero" -> range(MIN, 0);
            case "Positive", "Negative", "NegativeOrZero" ->
                    new Classified(ErrorCode.VALIDATION_OUT_OF_RANGE, Map.of());
            case "Range" -> {
                final Map<String, Object> params = new LinkedHashMap<>();
                params.put(MIN, attributes.get(MIN));
                params.put(MAX, attributes.get(MAX));
                yield new Classified(ErrorCode.VALIDATION_OUT_OF_RANGE, params);
            }
            case "Pattern", "Email" -> new Classified(ErrorCode.VALIDATION_INVALID_FORMAT, Map.of());
            default -> new Classified(ErrorCode.VALIDATION_INVALID, Map.of());
        };
    }

    private static Classified range(final String limit, final Object value) {
        final Map<String, Object> params = new LinkedHashMap<>();
        if (value != null) {
            params.put(limit, value);
        }
        return new Classified(ErrorCode.VALIDATION_OUT_OF_RANGE, params);
    }

    private static Classified sized(final Map<String, Object> attributes, final Object invalid) {
        final int max = attributes.get(MAX) instanceof Integer value ? value : Integer.MAX_VALUE;
        final int min = attributes.get(MIN) instanceof Integer value ? value : 0;
        final int size = sizeOf(invalid);
        if (size > max) {
            return new Classified(ErrorCode.VALIDATION_TOO_LONG, Map.of(MAX, max));
        }
        if (size < min) {
            return new Classified(ErrorCode.VALIDATION_TOO_SHORT, Map.of(MIN, min));
        }
        return new Classified(ErrorCode.VALIDATION_INVALID, Map.of());
    }

    private static int sizeOf(final Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value != null && value.getClass().isArray()) {
            return Array.getLength(value);
        }
        return 0;
    }

    // Bean Validation hands the limits over after the field, sorted by attribute name: max then
    // min for size and range, and value for the single-limit constraints.
    private static Map<String, Object> attributesFromArguments(final String constraint,
            final MessageSourceResolvable error) {
        final Object[] arguments = error.getArguments();
        if (arguments == null || arguments.length < MIN_ARGUMENTS) {
            return Map.of();
        }
        final Map<String, Object> attributes = new LinkedHashMap<>();
        switch (constraint) {
            case "Size", "Length", "Range" -> {
                attributes.put(MAX, arguments[1]);
                if (arguments.length > MIN_ARGUMENTS) {
                    attributes.put(MIN, arguments[MIN_ARGUMENTS]);
                }
            }
            case "Min", "Max", "DecimalMin", "DecimalMax" -> attributes.put(VALUE, arguments[1]);
            default -> {
                // no limit to expose
            }
        }
        return attributes;
    }

    private static ConstraintViolation<?> violationOf(final MessageSourceResolvable error) {
        if (error instanceof ObjectError objectError && objectError.contains(ConstraintViolation.class)) {
            return objectError.unwrap(ConstraintViolation.class);
        }
        return null;
    }

    private static String fallbackConstraint(final MessageSourceResolvable error) {
        if (error instanceof ObjectError objectError && objectError.getCode() != null) {
            return objectError.getCode();
        }
        final String[] codes = error.getCodes();
        return codes == null || codes.length == 0 ? "" : codes[codes.length - 1];
    }
}
