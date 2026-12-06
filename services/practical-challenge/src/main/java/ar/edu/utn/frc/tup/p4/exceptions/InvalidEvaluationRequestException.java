package ar.edu.utn.frc.tup.p4.exceptions;

import java.util.Map;

/**
 * Thrown when an evaluation request cannot be evaluated as sent: it has
 * no code, an unsafe path, an oversized payload or a language the
 * profile does not support.
 */
@SuppressWarnings({"PMD.DataClass", "PMD.CommentSize"})
public class InvalidEvaluationRequestException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /** Limits or values that explain the rejection, such as {@code maxFiles}. */
    private final Map<String, Object> params;

    /**
     * Creates the exception with the reason the request is invalid.
     * @param message what is wrong with the request
     */
    public InvalidEvaluationRequestException(String message) {
        this(message, Map.of());
    }

    /**
     * Creates the exception with the reason and the values that explain it.
     * @param message what is wrong with the request
     * @param details the camelCase values that explain the rejection, such as the broken limit
     */
    public InvalidEvaluationRequestException(String message, Map<String, Object> details) {
        super(message);
        this.params = Map.copyOf(details);
    }

    /**
     * Creates the exception with the reason and the underlying cause.
     * @param message what is wrong with the request
     * @param cause the exception that revealed it
     */
    public InvalidEvaluationRequestException(String message, Throwable cause) {
        super(message, cause);
        this.params = Map.of();
    }

    /**
     * Gives the values that explain the rejection.
     * @return the camelCase params of the error, never null
     */
    public Map<String, Object> getParams() {
        return params;
    }
}
