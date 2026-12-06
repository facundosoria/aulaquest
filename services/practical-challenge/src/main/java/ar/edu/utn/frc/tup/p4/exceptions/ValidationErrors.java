package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import jakarta.validation.ConstraintViolation;

import org.springframework.validation.FieldError;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Translates Bean Validation field errors into the {@code errors[]} members of the
 * common error body. It never copies the rejected value into the answer.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CyclomaticComplexity"})
public final class ValidationErrors {

    private ValidationErrors() {
    }

    /**
     * Maps the field errors of a failed validation, without duplicates.
     * @param fieldErrors the field errors reported by Spring
     * @return one entry per distinct field and code
     */
    public static List<ErrorFieldApi> fields(List<FieldError> fieldErrors) {
        Set<ErrorFieldApi> mapped = new LinkedHashSet<>();
        for (FieldError error : fieldErrors) {
            mapped.add(field(error));
        }
        return List.copyOf(mapped);
    }

    private static ErrorFieldApi field(FieldError error) {
        ConstraintViolation<?> violation = violation(error);
        String constraint = violation == null
                ? String.valueOf(error.getCode())
                : violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        Map<String, Object> attributes = violation == null
                ? Map.of() : violation.getConstraintDescriptor().getAttributes();
        Map<String, Object> params = new LinkedHashMap<>();
        PracticalErrorCode code = switch (constraint) {
            case "NotBlank", "NotNull", "NotEmpty" -> PracticalErrorCode.VALIDATION_REQUIRED;
            case "Size", "Length" -> sizeCode(attributes, error.getRejectedValue(), params);
            case "Min", "DecimalMin" -> bound("min", attributes, params);
            case "Max", "DecimalMax" -> bound("max", attributes, params);
            case "Positive", "PositiveOrZero", "Negative", "NegativeOrZero", "Range" ->
                    PracticalErrorCode.VALIDATION_OUT_OF_RANGE;
            case "Pattern", "Email" -> PracticalErrorCode.VALIDATION_INVALID_FORMAT;
            default -> PracticalErrorCode.VALIDATION_INVALID_VALUE;
        };
        return ErrorFieldApi.builder().field(error.getField()).code(code.code()).params(params).build();
    }

    private static PracticalErrorCode bound(String key, Map<String, Object> attributes, Map<String, Object> params) {
        Object value = attributes.get("value");
        if (value != null) {
            params.put(key, value);
        }
        return PracticalErrorCode.VALIDATION_OUT_OF_RANGE;
    }

    private static PracticalErrorCode sizeCode(Map<String, Object> attributes, Object rejected,
            Map<String, Object> params) {
        int min = attributes.get("min") instanceof Integer value ? value : 0;
        int max = attributes.get("max") instanceof Integer value ? value : Integer.MAX_VALUE;
        if (min > 0) {
            params.put("min", min);
        }
        if (max != Integer.MAX_VALUE) {
            params.put("max", max);
        }
        int size = sizeOf(rejected);
        return size >= 0 && size < min ? PracticalErrorCode.VALIDATION_TOO_SHORT
                : PracticalErrorCode.VALIDATION_TOO_LONG;
    }

    private static int sizeOf(Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        return -1;
    }

    private static ConstraintViolation<?> violation(FieldError error) {
        try {
            return error.unwrap(ConstraintViolation.class);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
