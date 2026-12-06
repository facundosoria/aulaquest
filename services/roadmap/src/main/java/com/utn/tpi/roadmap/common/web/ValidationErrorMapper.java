package com.utn.tpi.roadmap.common.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.lang.annotation.Annotation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Traduce los errores de validación de Spring al contrato común
 * {@code {field, code, params}} con códigos {@code VALIDATION_*} (#214).
 * Nunca devuelve el valor rechazado.
 */
public final class ValidationErrorMapper {

    /** Clave del parámetro mínimo. */
    private static final String PARAM_MIN = "min";

    /** Clave del parámetro máximo. */
    private static final String PARAM_MAX = "max";

    /** Atributo {@code value} de las restricciones numéricas. */
    private static final String ATTRIBUTE_VALUE = "value";

    private ValidationErrorMapper() {
    }

    /**
     * Detalles de cada campo inválido del binding.
     * @param binding resultado con los errores de campo
     * @return un detalle por campo inválido
     */
    public static List<Map<String, Object>> details(BindingResult binding) {
        Object target = binding.getTarget();
        return binding.getFieldErrors().stream().map(err -> toDetail(err, target)).toList();
    }

    private static Map<String, Object> toDetail(FieldError err, Object target) {
        Map<String, Object> params = new LinkedHashMap<>();
        String springCode = err.getCode();
        String code;
        if (springCode == null) {
            code = ValidationErrorCode.VALIDATION_INVALID_VALUE.name();
        } else {
            code = switch (springCode) {
                case "NotBlank", "NotNull", "NotEmpty" -> ValidationErrorCode.VALIDATION_REQUIRED.name();
                case "Size", "Length" -> sizeCode(err, target, params);
                case "Min" -> outOfRange(params, PARAM_MIN,
                        constraintValue(target, err.getField(), Min.class, ATTRIBUTE_VALUE));
                case "DecimalMin" -> outOfRange(params, PARAM_MIN,
                        constraintValue(target, err.getField(), DecimalMin.class, ATTRIBUTE_VALUE));
                case "Max" -> outOfRange(params, PARAM_MAX,
                        constraintValue(target, err.getField(), Max.class, ATTRIBUTE_VALUE));
                case "DecimalMax" -> outOfRange(params, PARAM_MAX,
                        constraintValue(target, err.getField(), DecimalMax.class, ATTRIBUTE_VALUE));
                case "Positive", "PositiveOrZero" -> outOfRange(params, PARAM_MIN, 0L);
                case "Negative", "NegativeOrZero" -> outOfRange(params, PARAM_MAX, 0L);
                case "Pattern", "Email" -> ValidationErrorCode.VALIDATION_INVALID_FORMAT.name();
                default -> ValidationErrorCode.VALIDATION_INVALID_VALUE.name();
            };
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("field", err.getField());
        detail.put("code", code);
        detail.put("params", params);
        return detail;
    }

    private static String sizeCode(FieldError err, Object target, Map<String, Object> params) {
        Long min = constraintValue(target, err.getField(), Size.class, PARAM_MIN);
        Long max = constraintValue(target, err.getField(), Size.class, PARAM_MAX);
        putConstraint(params, PARAM_MIN, min);
        putConstraint(params, PARAM_MAX, max);
        int length = err.getRejectedValue() == null ? 0 : err.getRejectedValue().toString().length();
        if (min != null && length < min) {
            return ValidationErrorCode.VALIDATION_TOO_SHORT.name();
        }
        if (max != null && length > max) {
            return ValidationErrorCode.VALIDATION_TOO_LONG.name();
        }
        return ValidationErrorCode.VALIDATION_TOO_SHORT.name();
    }

    private static String outOfRange(Map<String, Object> params, String key, Long value) {
        putConstraint(params, key, value);
        return ValidationErrorCode.VALIDATION_OUT_OF_RANGE.name();
    }

    private static void putConstraint(Map<String, Object> params, String key, Long value) {
        if (value != null) {
            params.put(key, value);
        }
    }

    private static Long constraintValue(Object target, String field, Class<? extends Annotation> type,
                                        String attribute) {
        Annotation annotation = annotationOf(target, field, type);
        if (annotation == null) {
            return null;
        }
        try {
            Object value = type.getMethod(attribute).invoke(annotation);
            if (value instanceof Number number) {
                return number.longValue();
            }
            return value instanceof String text ? parseLong(text) : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Long parseLong(String text) {
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static <A extends Annotation> A annotationOf(Object target, String field, Class<A> type) {
        if (target == null || field == null) {
            return null;
        }
        String name = field;
        int bracket = name.indexOf('[');
        if (bracket >= 0) {
            name = name.substring(0, bracket);
        }
        try {
            return target.getClass().getDeclaredField(name).getAnnotation(type);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }
}
