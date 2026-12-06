package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Explicit evaluator selection for new attempts.
 * @param evaluator INTERNAL or LLM; configuration of rubric content never selects it implicitly
 */
@Schema(name = "LlmGradingEvaluatorRequest")
@SuppressWarnings("PMD.CommentSize")
public record LlmGradingEvaluatorRequest(
        @JsonProperty("evaluator") @NotNull GradingEvaluator evaluator) {

    /**
     * Unknown options are never silently ignored by a permissive application mapper.
     * @param key unsupported option
     * @param value rejected value
     */
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        throw new IllegalArgumentException("Unsupported grading evaluator field: " + key);
    }
}
