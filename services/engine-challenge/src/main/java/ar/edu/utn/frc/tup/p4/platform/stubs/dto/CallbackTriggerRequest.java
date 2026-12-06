package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** @param score score to send
 * @param aiUsageScore optional AI-use score
 * @param complexity optional LLM challenge complexity
 */
public record CallbackTriggerRequest(
        @JsonProperty("nota")
        @NotNull
        @DecimalMin("0.0")
        @DecimalMax("100.0")
        BigDecimal score,
        @JsonProperty("score_uso_ia")
        @DecimalMin("0.0")
        @DecimalMax("100.0")
        BigDecimal aiUsageScore,
        @JsonProperty("complejidad")
        String complexity) {

    /**
     * Backward-compatible constructor without complexity.
     *
     * @param scoreParam score to send
     * @param aiUsageScoreParam optional AI-use score
     */
    public CallbackTriggerRequest(BigDecimal scoreParam, BigDecimal aiUsageScoreParam) {
        this(scoreParam, aiUsageScoreParam, null);
    }
}
