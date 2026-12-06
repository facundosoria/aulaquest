package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a collective goal's configured closing deadline exceeds the
 * maximum permitted duration from publication (D23, US-9465). The top-level
 * code is {@code VALIDATION_ERROR}; the field entry carries
 * {@link MarketErrorCode#MARKET_GOAL_DURATION_EXCEEDED} with
 * {@code maxDuration} (US-9515 decision on field-level business codes).
 */
@Getter
public class GoalDurationExceededException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Default offending field name.
     */
    public static final String DEFAULT_FIELD = "closes_at";

    /**
     * Name of the offending field.
     */
    private final String field;

    /**
     * Field-level code carried in {@code errors[]}.
     */
    private final MarketErrorCode fieldCode;

    /**
     * Variable data of the field-level message.
     */
    private final transient Map<String, Object> fieldParams;

    /**
     * Constructs the exception with a default field name of {@code closes_at}.
     *
     * @param message explanatory error message
     */
    public GoalDurationExceededException(String message) {
        this(DEFAULT_FIELD, message);
    }

    /**
     * Constructs the exception with the specified field and explanatory message.
     *
     * @param fieldName name of the offending field
     * @param message explanatory error message
     */
    public GoalDurationExceededException(String fieldName, String message) {
        this(fieldName, message, null);
    }

    /**
     * Constructs the exception with the field, the message and the maximum
     * permitted duration that was exceeded.
     *
     * @param fieldName name of the offending field
     * @param message explanatory error message
     * @param maxDuration ISO-8601 maximum duration (e.g. {@code P2M}), or null
     */
    public GoalDurationExceededException(String fieldName, String message, String maxDuration) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), message);
        this.field = fieldName != null ? fieldName : DEFAULT_FIELD;
        this.fieldCode = MarketErrorCode.MARKET_GOAL_DURATION_EXCEEDED;
        this.fieldParams = params("maxDuration", maxDuration);
    }
}
