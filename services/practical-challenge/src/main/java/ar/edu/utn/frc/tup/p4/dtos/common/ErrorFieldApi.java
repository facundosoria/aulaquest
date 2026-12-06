package ar.edu.utn.frc.tup.p4.dtos.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * One invalid field of a validation error. It never carries the rejected value.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ErrorFieldApi {

    /**
     * Name of the invalid field.
     */
    @JsonProperty("field")
    private String field;

    /**
     * Stable validation code, e.g. {@code VALIDATION_REQUIRED}.
     */
    @JsonProperty("code")
    private String code;

    /**
     * Parameters of the rule, e.g. {@code min} and {@code max}. Keys are camelCase.
     */
    @JsonProperty("params")
    @Builder.Default
    private Map<String, Object> params = new HashMap<>();

    /** Position of the invalid item in an indexed request, when applicable. */
    @JsonProperty("index")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer index;

    /** Human-readable validation message, when supplied by a domain validator. */
    @JsonProperty("message")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String message;
}
