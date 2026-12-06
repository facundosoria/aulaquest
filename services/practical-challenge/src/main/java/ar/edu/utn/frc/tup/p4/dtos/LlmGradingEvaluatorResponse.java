package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Effective evaluator configured for new attempts of a challenge.
 * @param challengeId owning challenge
 * @param evaluator evaluator new attempts will pin
 */
public record LlmGradingEvaluatorResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("evaluator") GradingEvaluator evaluator) {
}
