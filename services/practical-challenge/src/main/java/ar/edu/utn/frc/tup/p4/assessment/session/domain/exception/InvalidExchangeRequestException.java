package ar.edu.utn.frc.tup.p4.assessment.session.domain.exception;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.Map;

/**
 * Thrown when the exchange body is incomplete or a field is not valid (a bad device key, an installId that is not a UUID).
 * It may name the offending wire field and its validation code, so the answer lists it in {@code errors[]}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.DataClass"})
public class InvalidExchangeRequestException extends RuntimeException {

    /** Serial version identifier. */
    private static final long serialVersionUID = 1L;

    /** Wire name of the invalid field, or null when the failure is not about one field. */
    private final String field;

    /** Validation code of the invalid field, or null together with the field. */
    private final PracticalErrorCode fieldCode;

    /** Limits of the validation code, such as {@code min} and {@code max}. */
    private final Map<String, Object> fieldParams;

    /**
     * Creates the exception.
     * @param message what is wrong, without echoing any value the caller sent
     */
    public InvalidExchangeRequestException(String message) {
        this(message, null, null, null, Map.of());
    }

    /**
     * Creates the exception while preserving the parsing cause.
     * @param message what is wrong, without echoing the caller's value
     * @param cause underlying parse failure
     */
    public InvalidExchangeRequestException(String message, Throwable cause) {
        this(message, cause, null, null, Map.of());
    }

    /**
     * Creates the exception for one invalid field.
     * @param message what is wrong, without echoing any value the caller sent
     * @param wireField the wire name of the invalid field
     * @param code the validation code of the field
     */
    public InvalidExchangeRequestException(String message, String wireField, PracticalErrorCode code) {
        this(message, null, wireField, code, Map.of());
    }

    /**
     * Creates the exception for one invalid field, with the limits it broke.
     * @param message what is wrong, without echoing any value the caller sent
     * @param wireField the wire name of the invalid field
     * @param code the validation code of the field
     * @param params the limits of the code, such as {@code min} and {@code max}
     */
    public InvalidExchangeRequestException(String message, String wireField, PracticalErrorCode code,
            Map<String, Object> params) {
        this(message, null, wireField, code, params);
    }

    /**
     * Creates the exception for one invalid field while preserving the parsing cause.
     * @param message what is wrong, without echoing the caller's value
     * @param cause underlying parse failure
     * @param wireField the wire name of the invalid field
     * @param code the validation code of the field
     */
    public InvalidExchangeRequestException(String message, Throwable cause, String wireField,
            PracticalErrorCode code) {
        this(message, cause, wireField, code, Map.of());
    }

    private InvalidExchangeRequestException(String message, Throwable cause, String wireField,
            PracticalErrorCode code, Map<String, Object> params) {
        super(message, cause);
        this.field = wireField;
        this.fieldCode = code;
        this.fieldParams = Map.copyOf(params);
    }

    /**
     * Gives the invalid field.
     * @return the wire name of the field, or {@code null} when none is named
     */
    public String getField() {
        return field;
    }

    /**
     * Gives the validation code of the invalid field.
     * @return the code, or {@code null} when no field is named
     */
    public PracticalErrorCode getFieldCode() {
        return fieldCode;
    }

    /**
     * Gives the limits of the validation code.
     * @return the params of the code, never null
     */
    public Map<String, Object> getFieldParams() {
        return fieldParams;
    }
}
