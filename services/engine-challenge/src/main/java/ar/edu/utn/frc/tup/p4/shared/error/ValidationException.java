package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Un campo del request no cumple una validación de negocio.
 * Besides the readable message, it carries the codes of the platform common error contract
 * (issue #270): the problem {@code code} and, for the failing field, its {@code errors[]} code
 * and {@code params}. The rejected value is kept only for logs and never reaches the response.
 */
@SuppressWarnings("PMD.CommentSize")
public class ValidationException extends RuntimeException {

    /** Id de serialización de la excepción. */
    private static final long serialVersionUID = 1L;

    /** Parameter with the lowest accepted value. */
    private static final String MIN = "min";

    /** Parameter with the highest accepted value. */
    private static final String MAX = "max";

    /** Request field that failed validation, or null when not field-specific. */
    private final String field;

    /** Value that failed validation, or null when not available. */
    private final transient Object rejectedValue;

    /** Problem code: {@code VALIDATION_ERROR}, or an engine rule with its own meaning. */
    private final EngineErrorCode code;

    /** Code of the failing field inside {@code errors[]}. */
    private final EngineErrorCode fieldCode;

    /** Variable data of the field rule, named in camelCase. */
    private final transient Map<String, Object> params;

    /**
     * Crea la excepción con el campo y el valor rechazado para incluirlos en
     * la respuesta de validación.
     *
     * @param message detalle legible del rechazo
     * @param validationField campo del request que falló
     * @param value valor que no pasó la validación
     */
    public ValidationException(String message, String validationField, Object value) {
        this(message, null, validationField, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    /**
     * Full constructor behind the named factories.
     *
     * @param message readable detail, kept for logs
     * @param cause original failure, or null
     * @param validationField failing request field, or null
     * @param value rejected value, kept for logs only
     * @param problemCode problem code
     * @param ruleCode code of the field inside {@code errors[]}
     * @param ruleParams variable data of the field rule
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    protected ValidationException(String message, Throwable cause, String validationField, Object value,
            EngineErrorCode problemCode, EngineErrorCode ruleCode, Map<String, ?> ruleParams) {
        super(message, cause);
        this.field = validationField;
        this.rejectedValue = value;
        this.code = problemCode;
        this.fieldCode = ruleCode;
        this.params = new LinkedHashMap<>(ruleParams);
    }

    /**
     * A required field is missing.
     *
     * @param message readable detail
     * @param field failing request field
     * @return validation failure coded {@code VALIDATION_REQUIRED}
     */
    public static ValidationException required(String message, String field) {
        return new ValidationException(message, null, field, null, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_REQUIRED, Map.of());
    }

    /**
     * A text is longer than allowed.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @param max highest accepted length
     * @return validation failure coded {@code VALIDATION_TOO_LONG}
     */
    public static ValidationException tooLong(String message, String field, Object value, int max) {
        return new ValidationException(message, null, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_TOO_LONG, Map.of(MAX, max));
    }

    /**
     * A number lies outside its accepted range; a missing bound is left out of the params.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @param min lowest accepted value, or null when unbounded
     * @param max highest accepted value, or null when unbounded
     * @return validation failure coded {@code VALIDATION_OUT_OF_RANGE}
     */
    public static ValidationException outOfRange(String message, String field, Object value, Number min, Number max) {
        Map<String, Object> bounds = new LinkedHashMap<>();
        if (min != null) {
            bounds.put(MIN, min);
        }
        if (max != null) {
            bounds.put(MAX, max);
        }
        return new ValidationException(message, null, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_OUT_OF_RANGE, bounds);
    }

    /**
     * A value that is not one of the accepted ones.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @param allowed accepted values
     * @return validation failure coded {@code VALIDATION_INVALID_VALUE} with {@code params.allowed}
     */
    public static ValidationException notAllowed(String message, String field, Object value, List<String> allowed) {
        return new ValidationException(message, null, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of("allowed", List.copyOf(allowed)));
    }

    /**
     * A value that is not one of the accepted ones, keeping the parsing failure as its cause.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @param allowed accepted values
     * @param cause parsing failure
     * @return validation failure coded {@code VALIDATION_INVALID_VALUE} with {@code params.allowed}
     */
    public static ValidationException notAllowed(String message, String field, Object value, List<String> allowed,
            Throwable cause) {
        return new ValidationException(message, cause, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of("allowed", List.copyOf(allowed)));
    }

    /**
     * A value that is only valid together with another field.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @param requires field this one depends on
     * @return validation failure coded {@code VALIDATION_INVALID_VALUE} with {@code params.requires}
     */
    public static ValidationException requires(String message, String field, Object value, String requires) {
        return new ValidationException(message, null, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of("requires", requires));
    }

    /**
     * A value that breaks a rule without a more specific field code.
     *
     * @param message readable detail
     * @param field failing request field
     * @param value rejected value, for logs only
     * @return validation failure coded {@code VALIDATION_INVALID_VALUE}
     */
    public static ValidationException invalidValue(String message, String field, Object value) {
        return new ValidationException(message, null, field, value, EngineErrorCode.VALIDATION_ERROR,
                EngineErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    /**
     * A field that breaks an engine business rule with its own problem code.
     *
     * @param businessCode problem code of the rule
     * @param message readable detail
     * @param field failing request field, or null
     * @param value rejected value, for logs only
     * @param ruleParams variable data of the rule
     * @return validation failure carrying the business code
     */
    public static ValidationException business(EngineErrorCode businessCode, String message, String field,
            Object value, Map<String, ?> ruleParams) {
        return new ValidationException(message, null, field, value, businessCode,
                EngineErrorCode.VALIDATION_INVALID_VALUE, ruleParams);
    }

    /**
     * Request field that failed validation.
     *
     * @return the failing field name, null when not field-specific
     */
    public String getField() {
        return field;
    }

    /**
     * Value that failed validation.
     *
     * @return the rejected value, null when not available
     */
    public Object getRejectedValue() {
        return rejectedValue;
    }

    /**
     * Problem code of the failure.
     *
     * @return {@code VALIDATION_ERROR}, or an engine rule code
     */
    public EngineErrorCode getCode() {
        return code;
    }

    /**
     * Code of the failing field inside {@code errors[]}.
     *
     * @return field validation code
     */
    public EngineErrorCode getFieldCode() {
        return fieldCode;
    }

    /**
     * Variable data of the field rule.
     *
     * @return parameters named in camelCase, possibly empty
     */
    public Map<String, Object> getParams() {
        return Map.copyOf(params);
    }
}
