package ar.edu.utn.frc.tup.p4.dtos.common;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Field-level validation error entry, carried by {@link ErrorApi}'s errors list.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FieldErrorApi {

    /**
     * Dotted path of the invalid field (e.g. {@code configuration.charges}).
     */
    private String field;

    /**
     * Human-readable explanation of the violation.
     */
    private String message;

    /**
     * Stable field code (e.g. {@code VALIDATION_REQUIRED}) (US-9515).
     */
    @JsonProperty("code")
    @Schema(description = "Código estable de la validación del campo", example = "VALIDATION_REQUIRED")
    private MarketErrorCode code;

    /**
     * Variable data of the field message ({@code min}, {@code max},
     * {@code allowed}); {@code {}} when there is none. Never the rejected value.
     */
    @JsonProperty("params")
    @Schema(description = "Datos variables del mensaje del campo (min, max, allowed); {} si no hay")
    private Map<String, Object> params;

    /**
     * Builds a field error with the generic invalid-value code, kept for the
     * pre-US-9515 call sites.
     *
     * @param fieldName dotted path of the invalid field
     * @param text human-readable explanation
     */
    public FieldErrorApi(String fieldName, String text) {
        this(fieldName, text, MarketErrorCode.VALIDATION_INVALID_VALUE, Map.of());
    }

    /**
     * Builds a coded field error without params.
     *
     * @param fieldName dotted path of the invalid field
     * @param text human-readable explanation
     * @param fieldCode stable field code
     * @return field error with empty params
     */
    public static FieldErrorApi of(String fieldName, String text, MarketErrorCode fieldCode) {
        return of(fieldName, text, fieldCode, Map.of());
    }

    /**
     * Builds a coded field error.
     *
     * @param fieldName dotted path of the invalid field
     * @param text human-readable explanation
     * @param fieldCode stable field code
     * @param fieldParams variable data of the message, may be null
     * @return field error
     */
    public static FieldErrorApi of(String fieldName, String text, MarketErrorCode fieldCode,
                                   Map<String, Object> fieldParams) {
        return new FieldErrorApi(fieldName, text, fieldCode, fieldParams == null ? Map.of() : fieldParams);
    }
}
