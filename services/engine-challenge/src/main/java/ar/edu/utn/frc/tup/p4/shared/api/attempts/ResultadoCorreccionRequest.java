package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Correction callback from the corrector (matches {@code ResultadoCorreccion}
 * in the HU03 contract). Challenge computes the verdict, not the corrector.
 *
 * @param score raw score returned by the corrector
 * @param aiUsageScore AI-use score, only when the challenge type measures it
 * @param idempotencyKey idempotency key from the original correction request
 * @param evaluatedAt moment when the corrector produced the evaluation
 * @param coins coins awarded for completing the attempt
 * @param experience experience points awarded for completing the attempt
 * @param usedItems items consumed during attempt resolution
 * @param complexity optional LLM challenge complexity
 */
@SuppressWarnings("PMD.CommentSize")
public record ResultadoCorreccionRequest(
        @JsonProperty("nota")
        @NotNull
        @DecimalMin("0.00")
        @DecimalMax("100.00")
        BigDecimal score,
        @JsonProperty("score_uso_ia")
        BigDecimal aiUsageScore,
        @NotBlank
        @JsonProperty("clave_idempotencia")
        String idempotencyKey,
        @JsonProperty("evaluado_en")
        OffsetDateTime evaluatedAt,
        @DecimalMin("0.00")
        @JsonProperty("coins")
        BigDecimal coins,
        @Min(0)
        @JsonProperty("experience")
        Integer experience,
        @JsonProperty("used_items")
        String usedItems,
        @JsonProperty("complejidad")
        String complexity) {

    /**
     * Backward-compatible constructor for callbacks without complexity.
     *
     * @param scoreParam raw correction score
     * @param aiUsageScoreParam optional AI-use score
     * @param idempotencyKeyParam idempotency key
     * @param evaluatedAtParam evaluation timestamp
     * @param coinsParam coins
     * @param experienceParam experience
     * @param usedItemsParam used items
     */
    public ResultadoCorreccionRequest(
            BigDecimal scoreParam,
            BigDecimal aiUsageScoreParam,
            String idempotencyKeyParam,
            OffsetDateTime evaluatedAtParam,
            BigDecimal coinsParam,
            Integer experienceParam,
            String usedItemsParam) {
        this(scoreParam, aiUsageScoreParam, idempotencyKeyParam, evaluatedAtParam,
                coinsParam, experienceParam, usedItemsParam, null);
    }

    /**
     * Backward-compatible constructor for callbacks without reward parameters.
     *
     * @param scoreParam raw correction score
     * @param aiUsageScoreParam optional AI-use score
     * @param idempotencyKeyParam idempotency key
     * @param evaluatedAtParam evaluation timestamp
     */
    public ResultadoCorreccionRequest(
            BigDecimal scoreParam,
            BigDecimal aiUsageScoreParam,
            String idempotencyKeyParam,
            OffsetDateTime evaluatedAtParam) {
        this(scoreParam, aiUsageScoreParam, idempotencyKeyParam, evaluatedAtParam, null, null, null, null);
    }
}
