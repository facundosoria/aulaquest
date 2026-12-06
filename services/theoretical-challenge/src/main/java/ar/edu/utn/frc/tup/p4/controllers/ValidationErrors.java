package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.Length;
import org.hibernate.validator.constraints.CodePointLength;
import org.hibernate.validator.constraints.Range;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

import java.lang.annotation.Annotation;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Traduce una violacion de Bean Validation al {@code errors[]} del contrato comun (issue #93).
 *
 * <p>Hay dos origenes del mensaje. Las reglas de pregunta ({@code item.criterion.cloze.blanks_required}, ...)
 * ya son codigos: no pasan a ser {@code code} de primer nivel sino que van en {@code params.rule} sin
 * cambios, para que el diccionario del front siga sirviendo, y el {@code code} sale de su sufijo. En el resto
 * el codigo sale de la anotacion que fallo, no del texto en castellano, que puede cambiar.</p>
 */
final class ValidationErrors {

    /** El codigo de validacion cuando la regla no encaja en ninguno mas especifico. */
    static final String INVALID_VALUE = "VALIDATION_INVALID_VALUE";

    /** El codigo de un campo obligatorio ausente. */
    static final String REQUIRED = "VALIDATION_REQUIRED";

    /** El codigo de un valor mas corto que el minimo. */
    static final String TOO_SHORT = "VALIDATION_TOO_SHORT";

    /** El codigo de un valor mas largo que el maximo. */
    static final String TOO_LONG = "VALIDATION_TOO_LONG";

    /** El codigo de un valor fuera del rango. */
    static final String OUT_OF_RANGE = "VALIDATION_OUT_OF_RANGE";

    /** El codigo de un valor con formato incorrecto. */
    static final String INVALID_FORMAT = "VALIDATION_INVALID_FORMAT";

    /** El codigo de un valor repetido. */
    static final String DUPLICATE = "VALIDATION_DUPLICATE";

    /** El atributo de las anotaciones con piso, que se copia a {@code params}. */
    private static final String MIN = "min";

    /** El atributo de las anotaciones con tope. */
    private static final String MAX = "max";

    private ValidationErrors() {
    }

    /**
     * El error de un campo, a partir de la violacion que lo causo.
     *
     * @param field     el campo como viaja en el wire
     * @param violation la violacion de Bean Validation
     * @return el codigo compartido y sus params
     */
    static FieldErrorApi of(final String field, final ConstraintViolation<?> violation) {
        final String message = violation.getMessage();
        final Annotation annotation = violation.getConstraintDescriptor().getAnnotation();
        final Map<String, Object> attributes = violation.getConstraintDescriptor().getAttributes();
        final Map<String, Object> params = new LinkedHashMap<>();
        final String annotationCode = codeOfAnnotation(annotation, attributes, violation.getInvalidValue(), params);
        final String rule = RuleErrors.ruleOf(field, message);
        if (rule != null) {
            params.put("rule", rule);
            return new FieldErrorApi(field, codeOfRule(rule), params);
        }
        return new FieldErrorApi(field, annotationCode, params);
    }

    /**
     * El error de un campo de un binding, con el codigo de la violacion que lo causo si la hay.
     *
     * @param error el error de binding
     * @return el campo con su codigo compartido
     */
    static FieldErrorApi of(final ObjectError error) {
        final String field = error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
        if (error.contains(ConstraintViolation.class)) {
            return of(field, error.unwrap(ConstraintViolation.class));
        }
        return unknown(field);
    }

    /**
     * El error de un campo cuando no hay violacion detras (un error de binding).
     *
     * @param field el campo
     * @return {@code VALIDATION_INVALID_VALUE} sin params
     */
    static FieldErrorApi unknown(final String field) {
        return new FieldErrorApi(field, INVALID_VALUE, Map.of());
    }

    /**
     * El codigo compartido de una regla de pregunta, segun su sufijo.
     *
     * @param rule el codigo punteado, por ejemplo {@code item.criterion.cloze.blanks_required}
     * @return el codigo {@code VALIDATION_*}
     */
    static String codeOfRule(final String rule) {
        if (rule.endsWith("_required") || rule.endsWith(".required")) {
            return REQUIRED;
        }
        if (rule.contains("min_size") || rule.contains("min_options")) {
            return TOO_SHORT;
        }
        if (rule.contains("too_long")) {
            return TOO_LONG;
        }
        if (rule.contains("out_of_range") || rule.endsWith("_negative") || rule.contains("must_be_positive")
                || rule.endsWith("position.min")) {
            return OUT_OF_RANGE;
        }
        if (rule.contains("duplicate") || rule.endsWith("colliding_keys") || rule.endsWith("_repeated")) {
            return DUPLICATE;
        }
        if (rule.contains("must_be_text") || rule.contains("must_be_object") || rule.contains("must_be_array")
                || rule.contains("must_be_boolean") || rule.contains("invalid_coordinates")
                || rule.contains("image_url_invalid")) {
            return INVALID_FORMAT;
        }
        return INVALID_VALUE;
    }

    private static String codeOfAnnotation(final Annotation annotation, final Map<String, Object> attributes,
                                           final Object invalidValue, final Map<String, Object> params) {
        return switch (annotation) {
            case NotNull ignored -> REQUIRED;
            case NotBlank ignored -> REQUIRED;
            case NotEmpty ignored -> REQUIRED;
            case Size ignored -> sizeCode(attributes, invalidValue, params);
            case Length ignored -> sizeCode(attributes, invalidValue, params);
            case CodePointLength ignored -> sizeCode(attributes,
                    invalidValue instanceof String text ? text.codePointCount(0, text.length()) : 0L, params);
            case Min ignored -> bound(MIN, attributes.get("value"), params);
            case Max ignored -> bound(MAX, attributes.get("value"), params);
            case Range ignored -> range(attributes, params);
            case Positive ignored -> OUT_OF_RANGE;
            case PositiveOrZero ignored -> OUT_OF_RANGE;
            case Negative ignored -> OUT_OF_RANGE;
            case NegativeOrZero ignored -> OUT_OF_RANGE;
            case Digits ignored -> INVALID_FORMAT;
            case Pattern ignored -> INVALID_FORMAT;
            case Email ignored -> INVALID_FORMAT;
            default -> INVALID_VALUE;
        };
    }

    private static String sizeCode(final Map<String, Object> attributes, final Object invalidValue,
                                   final Map<String, Object> params) {
        return sizeCode(attributes, sizeOf(invalidValue), params);
    }

    private static String sizeCode(final Map<String, Object> attributes, final long size,
                                   final Map<String, Object> params) {
        final long min = number(attributes.get(MIN));
        final long max = number(attributes.get(MAX));
        if (min > 0) {
            params.put(MIN, min);
        }
        if (max < Integer.MAX_VALUE) {
            params.put(MAX, max);
        }
        return min > 0 && size < min ? TOO_SHORT : TOO_LONG;
    }

    private static String range(final Map<String, Object> attributes, final Map<String, Object> params) {
        params.put(MIN, number(attributes.get(MIN)));
        params.put(MAX, number(attributes.get(MAX)));
        return OUT_OF_RANGE;
    }

    private static String bound(final String name, final Object value, final Map<String, Object> params) {
        params.put(name, number(value));
        return OUT_OF_RANGE;
    }

    private static long number(final Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static long sizeOf(final Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        return 0L;
    }
}
