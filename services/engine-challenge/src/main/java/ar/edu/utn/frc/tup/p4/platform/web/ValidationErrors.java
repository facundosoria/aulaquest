package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Builds the {@code errors[]} entries of the platform common error contract (issue #270):
 * one {@code {field, code, params}} per invalid field. Entries never carry the value the user
 * sent; bounds and accepted values travel as {@code params} named in camelCase.
 */
@SuppressWarnings("PMD.CommentSize")
final class ValidationErrors {

    /** Entry member with the wire name of the invalid field. */
    static final String FIELD = "field";

    /** Entry member with the field validation code. */
    static final String CODE = "code";

    /** Entry member with the variable data of the field rule. */
    static final String PARAMS = "params";

    /** Parameter with the lowest accepted value or length. */
    private static final String MIN = "min";

    /** Parameter with the highest accepted value or length. */
    private static final String MAX = "max";

    /** Constraints that report a missing value. */
    private static final Set<String> REQUIRED_CONSTRAINTS = Set.of("NotNull", "NotBlank", "NotEmpty");

    /** Constraints that report a value outside a numeric range. */
    private static final Set<String> RANGE_CONSTRAINTS = Set.of("Min", "Max", "DecimalMin", "DecimalMax", "Positive",
            "PositiveOrZero", "Negative", "NegativeOrZero", "Range", "Digits");

    /** Constraints that report a malformed value. */
    private static final Set<String> FORMAT_CONSTRAINTS = Set.of("Pattern", "Email", "typeMismatch");

    /** Constraints that bound a length. */
    private static final Set<String> LENGTH_CONSTRAINTS = Set.of("Size", "Length");

    /** Position of the first constraint attribute after the default message resolvable. */
    private static final int FIRST_ATTRIBUTE = 1;

    /** Position of the second constraint attribute after the default message resolvable. */
    private static final int SECOND_ATTRIBUTE = 2;

    private ValidationErrors() {
    }

    /**
     * Entry of a domain validation failure, or none when the failure names no field.
     *
     * @param failure domain validation failure
     * @return zero or one entry
     */
    static List<Map<String, Object>> of(ValidationException failure) {
        if (failure.getField() == null) {
            return List.of();
        }
        return List.of(entry(WireFieldNames.snakeCase(failure.getField()), failure.getFieldCode(),
                failure.getParams()));
    }

    /**
     * Entry of a bean-validation field failure.
     *
     * @param error field error
     * @param body request body type, to resolve the wire field name
     * @return entry with the field code and its bounds
     */
    static Map<String, Object> of(FieldError error, Class<?> body) {
        return rule(WireFieldNames.of(body, error.getField()), error.getCode(), error.getArguments(),
                error.getRejectedValue());
    }

    /**
     * Entry of a bean-validation failure that spans the whole body.
     *
     * @param error object error
     * @return entry with an invalid-value code
     */
    static Map<String, Object> of(ObjectError error) {
        return entry(error.getObjectName(), EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    /**
     * Entries of method parameter constraints, one per failed rule of each named parameter.
     *
     * @param exception MVC method validation failure
     * @return entries for every failed parameter rule
     */
    static List<Map<String, Object>> of(HandlerMethodValidationException exception) {
        List<Map<String, Object>> entries = new ArrayList<>();
        exception.getParameterValidationResults().forEach(result -> {
            String name = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                entries.add(rule(name == null ? "" : name, constraint(error.getCodes()), error.getArguments(),
                        result.getArgument()));
            }
        });
        return entries;
    }

    /**
     * Entry of a missing request parameter.
     *
     * @param name parameter name
     * @return entry coded {@code VALIDATION_REQUIRED}
     */
    static Map<String, Object> required(String name) {
        return entry(name, EngineErrorCode.VALIDATION_REQUIRED, Map.of());
    }

    /**
     * Entry of a request parameter that could not be converted to its type.
     *
     * @param name parameter name
     * @return entry coded {@code VALIDATION_INVALID_FORMAT}
     */
    static Map<String, Object> invalidFormat(String name) {
        return entry(name, EngineErrorCode.VALIDATION_INVALID_FORMAT, Map.of());
    }

    /**
     * Maps one constraint to its field code and bounds.
     *
     * @param field wire name of the field
     * @param constraint constraint name, such as {@code Size} or {@code NotNull}
     * @param arguments constraint arguments: the default message first, then the attributes by name
     * @param rejected value the user sent, only used to tell too long from too short
     * @return entry of the field
     */
    static Map<String, Object> rule(String field, String constraint, Object[] arguments, Object rejected) {
        if (constraint == null) {
            return entry(field, EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of());
        }
        if (REQUIRED_CONSTRAINTS.contains(constraint)) {
            return entry(field, EngineErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        if (LENGTH_CONSTRAINTS.contains(constraint)) {
            return length(field, arguments, rejected);
        }
        if (RANGE_CONSTRAINTS.contains(constraint)) {
            return entry(field, EngineErrorCode.VALIDATION_OUT_OF_RANGE, bound(constraint, arguments));
        }
        if (FORMAT_CONSTRAINTS.contains(constraint)) {
            return entry(field, EngineErrorCode.VALIDATION_INVALID_FORMAT, Map.of());
        }
        return entry(field, EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    // Size and Length name their attributes max then min, after the default message.
    private static Map<String, Object> length(String field, Object[] arguments, Object rejected) {
        Object max = argument(arguments, FIRST_ATTRIBUTE);
        Object min = argument(arguments, SECOND_ATTRIBUTE);
        Integer size = sizeOf(rejected);
        if (size != null && max instanceof Number limit && size > limit.intValue()) {
            return entry(field, EngineErrorCode.VALIDATION_TOO_LONG, Map.of(MAX, limit));
        }
        Map<String, Object> params = new LinkedHashMap<>();
        if (min instanceof Number limit) {
            params.put(MIN, limit);
        }
        return entry(field, EngineErrorCode.VALIDATION_TOO_SHORT, params);
    }

    // Min and Max carry a single value; DecimalMin and DecimalMax name inclusive before value.
    private static Map<String, Object> bound(String constraint, Object... arguments) {
        Object value = switch (constraint) {
            case "Min", "Max" -> argument(arguments, FIRST_ATTRIBUTE);
            case "DecimalMin", "DecimalMax" -> argument(arguments, SECOND_ATTRIBUTE);
            default -> null;
        };
        if (value == null) {
            return Map.of();
        }
        return Map.of(constraint.endsWith("Min") ? MIN : MAX, value instanceof Number ? value : value.toString());
    }

    // The last resolvable code is the bare constraint name, such as Size.
    private static String constraint(String... codes) {
        return codes == null || codes.length == 0 ? null : codes[codes.length - 1];
    }

    private static Object argument(Object[] arguments, int position) {
        return arguments == null || arguments.length <= position ? null : arguments[position];
    }

    private static Integer sizeOf(Object value) {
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
        return null;
    }

    private static Map<String, Object> entry(String field, EngineErrorCode code, Map<String, ?> params) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put(FIELD, field == null ? "" : field);
        entry.put(CODE, code.name());
        entry.put(PARAMS, new LinkedHashMap<>(params));
        return entry;
    }
}
