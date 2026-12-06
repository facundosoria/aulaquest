package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Result of a model connectivity test invocation.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestModelResponseDto {

    /**
     * Tested model identifier.
     */
    @JsonProperty("model_id")
    @JsonAlias({"modelId", "model_id"})
    private String modelId;

    /**
     * Whether the connectivity test succeeded.
     */
    private boolean success;

    /**
     * Outcome message or error description.
     */
    private String message;

    /**
     * Execution latency in milliseconds.
     */
    @JsonProperty("latency_ms")
    @JsonAlias({"latencyMs", "latency_ms"})
    private Long latencyMs;
}
