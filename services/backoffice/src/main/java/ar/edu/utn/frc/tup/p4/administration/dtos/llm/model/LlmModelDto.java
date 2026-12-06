package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Evaluator model as exposed by the LLM service (T07) through the admin facade.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmModelDto {

    /** Model id. */
    private UUID id;

    /** Provider display name. */
    private String provider;

    /** Model name, e.g. "claude-sonnet". */
    @JsonProperty("model_name")
    private String modelName;

    /** Model version, e.g. "2026-06". */
    @JsonProperty("model_version")
    private String modelVersion;

    /** Function this model is configured for. */
    private LlmFunction function;

    /** Lifecycle status. */
    private LlmModelStatus status;

    /** Sampling temperature. */
    private BigDecimal temperature;

    /** Maximum tokens per call. */
    @JsonProperty("max_tokens")
    private Integer maxTokens;
}
