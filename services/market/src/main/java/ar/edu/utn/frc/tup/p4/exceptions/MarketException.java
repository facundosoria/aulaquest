package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base of Mercado's domain exceptions (US-9515): carries the HTTP status,
 * the stable {@link MarketErrorCode} and the {@code params} of the message,
 * so the advice never parses the detail text to tell causes apart.
 */
public class MarketException extends RuntimeException implements CodedError {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** HTTP status of the problem. */
    private final HttpStatus status;

    /** Stable error code. */
    private final MarketErrorCode code;

    /** Variable data of the message, keyed in camelCase. */
    private final transient Map<String, Object> paramValues;

    /**
     * Builds a coded domain failure.
     *
     * @param httpStatus HTTP status of the problem
     * @param errorCode stable error code
     * @param messageParams variable data of the message, may be null
     * @param detail human-readable explanation
     */
    public MarketException(HttpStatus httpStatus, MarketErrorCode errorCode, Map<String, Object> messageParams,
                           String detail) {
        this(httpStatus, errorCode, messageParams, detail, null);
    }

    /**
     * Builds a coded domain failure with its cause.
     *
     * @param httpStatus HTTP status of the problem
     * @param errorCode stable error code
     * @param messageParams variable data of the message, may be null
     * @param detail human-readable explanation
     * @param cause underlying cause, may be null
     */
    public MarketException(HttpStatus httpStatus, MarketErrorCode errorCode, Map<String, Object> messageParams,
                           String detail, Throwable cause) {
        super(detail, cause);
        this.status = httpStatus;
        this.code = errorCode;
        this.paramValues = messageParams == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(messageParams));
    }

    /**
     * Builds an ordered params map from key/value pairs, skipping null values.
     *
     * @param keyValues alternating String keys and values
     * @return ordered, unmodifiable params map
     */
    public static Map<String, Object> params(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Returns the HTTP status of the problem.
     *
     * @return HTTP status
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public MarketErrorCode getCode() {
        return code;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> getParams() {
        return paramValues;
    }
}
