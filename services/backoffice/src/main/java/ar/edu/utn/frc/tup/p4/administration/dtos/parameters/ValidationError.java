package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Collections;
import java.util.Map;

/**
 * Item describing a specific validation error on a parameter value (SL-02).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Validation error item")
public class ValidationError {

    /**
     * Name of the field or property that failed validation.
     */
    @Schema(description = "Field name that violated the rule", example = "value")
    private String field;

    /**
     * Stable error code (e.g. OUT_OF_RANGE, WRONG_TYPE, NOT_WHOLE_NUMBER).
     */
    @Schema(description = "Stable error code", example = "OUT_OF_RANGE")
    private String code;

    /**
     * Parameters for message interpolation.
     */
    @Schema(description = "Interpolation parameters", example = "{}")
    @Builder.Default
    private Map<String, Object> params = Collections.emptyMap();

    /**
     * Human-readable error message.
     */
    @Schema(description = "Human-readable explanation", example = "Value must be between 1 and 10")
    private String message;

    /**
     * Specific RFC 9457 domain error code, when known from business rule execution.
     */
    @JsonIgnore
    private BackofficeErrorCode domainCode;

    /**
     * Legacy constructor for 3-argument creation.
     *
     * @param fieldName field name
     * @param errorCode error code
     * @param errorMessage human readable message
     */
    public ValidationError(String fieldName, String errorCode, String errorMessage) {
        this(fieldName, errorCode, Collections.emptyMap(), errorMessage, null);
    }

    /**
     * Convenience constructor with interpolation parameters.
     *
     * @param fieldName field name
     * @param errorCode error code
     * @param errorParams parameters for message interpolation
     * @param errorMessage human readable message
     */
    public ValidationError(String fieldName, String errorCode,
                           Map<String, Object> errorParams, String errorMessage) {
        this(fieldName, errorCode, errorParams != null ? errorParams : Collections.emptyMap(),
                errorMessage, null);
    }
}
