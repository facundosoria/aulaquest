package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Field-specific catalog validation failure using the standard 400 problem
 * shape. The response {@code code} is {@code VALIDATION_ERROR}; the field
 * entry carries {@code fieldCode} and {@code fieldParams} (US-9515).
 */
@Getter
public class CatalogValidationException extends MarketException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Invalid request field, including dotted configuration paths. */
    private final String field;

    /** Stable code of the field violation. */
    private final MarketErrorCode fieldCode;

    /** Variable data of the field message. */
    private final transient Map<String, Object> fieldParams;

    /**
     * Builds a catalog validation failure with the generic invalid-value code.
     *
     * @param fieldName invalid field
     * @param message explanation for the caller
     */
    public CatalogValidationException(String fieldName, String message) {
        this(fieldName, message, MarketErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    /**
     * Builds a coded catalog validation failure.
     *
     * @param fieldName invalid field
     * @param message explanation for the caller
     * @param code stable code of the field violation
     * @param codeParams variable data of the field message, may be null
     */
    public CatalogValidationException(String fieldName, String message, MarketErrorCode code,
                                      Map<String, Object> codeParams) {
        this(fieldName, message, code, codeParams, null);
    }

    /**
     * Builds a catalog validation failure that keeps its cause.
     *
     * @param fieldName invalid field
     * @param message explanation for the caller
     * @param cause the failure behind the validation error
     */
    public CatalogValidationException(String fieldName, String message, Throwable cause) {
        this(fieldName, message, MarketErrorCode.VALIDATION_INVALID_VALUE, Map.of(), cause);
    }

    private CatalogValidationException(String fieldName, String message, MarketErrorCode code,
                                       Map<String, Object> codeParams, Throwable cause) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, Map.of(), message, cause);
        this.field = fieldName;
        this.fieldCode = code;
        this.fieldParams = codeParams == null ? Map.of() : Map.copyOf(codeParams);
    }
}
