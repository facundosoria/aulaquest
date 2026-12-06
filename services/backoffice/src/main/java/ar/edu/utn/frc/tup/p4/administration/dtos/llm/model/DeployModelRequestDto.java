package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Request to deploy a new evaluator model on the LLM service through a credential.
 * T07 only receives the model id and the candidate slot: the version and the
 * inference settings are optional and, when sent, only checked for range.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeployModelRequestDto {

    /** Maximum number of tokens a model may be configured for. */
    private static final int MAX_TOKENS_PER_CALL = 100000;

    /** Credential used to deploy the model. */
    @NotNull(message = "credential_id is required")
    @JsonProperty("credential_id")
    private UUID credentialId;

    /** Model name, e.g. "claude-sonnet". */
    @NotBlank(message = "model_name cannot be blank")
    @JsonProperty("model_name")
    private String modelName;

    /** Model version, e.g. "2026-06"; optional, T07 does not receive it. */
    @JsonProperty("model_version")
    private String modelVersion;

    /** Function this model is configured for. */
    @NotNull(message = "function is required")
    private LlmFunction function;

    /** Sampling temperature between 0 and 2; optional, T07 does not receive it. */
    @DecimalMin(value = "0.0", message = "temperature must be between 0.0 and 2.0")
    @DecimalMax(value = "2.0", message = "temperature must be between 0.0 and 2.0")
    private BigDecimal temperature;

    /** Maximum tokens per call; optional, T07 does not receive it. */
    @Min(value = 1, message = "max_tokens must be between 1 and 100000")
    @Max(value = MAX_TOKENS_PER_CALL, message = "max_tokens must be between 1 and 100000")
    @JsonProperty("max_tokens")
    private Integer maxTokens;
}
