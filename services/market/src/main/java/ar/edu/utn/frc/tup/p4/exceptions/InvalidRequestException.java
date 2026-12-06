package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Invalid client input detected by a service or a request DTO, outside Bean
 * Validation (US-9515): replaces the {@code IllegalArgumentException} those
 * checks threw, so only real input errors answer 400. Keeps the
 * {@code bad-request} type slug; the response {@code code} is
 * {@code VALIDATION_ERROR} with one {@code errors[]} entry.
 */
@Getter
public class InvalidRequestException extends MarketException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Invalid request field. */
    private final String field;

    /** Stable code of the field violation. */
    private final MarketErrorCode fieldCode;

    /** Variable data of the field message. */
    private final transient Map<String, Object> fieldParams;

    /**
     * Builds an input validation failure.
     *
     * @param fieldName invalid field
     * @param message explanation for the caller
     * @param code stable code of the field violation
     * @param codeParams variable data of the field message, may be null
     */
    public InvalidRequestException(String fieldName, String message, MarketErrorCode code,
                                   Map<String, Object> codeParams) {
        this(fieldName, message, code, codeParams, null);
    }

    /**
     * Builds a field failure while retaining its parsing or resolution cause.
     * @param fieldName invalid field
     * @param message explanation for the caller
     * @param code stable field code
     * @param codeParams variable field data
     * @param cause underlying failure
     */
    public InvalidRequestException(String fieldName, String message, MarketErrorCode code,
                                   Map<String, Object> codeParams, Throwable cause) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), message, cause);
        this.field = fieldName;
        this.fieldCode = code;
        this.fieldParams = codeParams == null ? Map.of() : Map.copyOf(codeParams);
    }
}
