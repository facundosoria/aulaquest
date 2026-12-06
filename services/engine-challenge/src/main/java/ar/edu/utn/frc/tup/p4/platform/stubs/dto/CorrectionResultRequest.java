package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * @param score raw correction score
 * @param aiUsageScore optional AI-use score
 * @param idempotencyKey request idempotency key
 * @param evaluatedAt evaluation time
 * @param coins coins awarded
 * @param experience experience points awarded
 * @param usedItems items consumed during attempt resolution
 * @param complexity optional LLM challenge complexity
 */
@SuppressWarnings("PMD.CommentSize")
public record CorrectionResultRequest(
        @JsonProperty("nota")
        BigDecimal score,
        @JsonProperty("score_uso_ia")
        BigDecimal aiUsageScore,
        @JsonProperty("clave_idempotencia")
        String idempotencyKey,
        @JsonProperty("evaluado_en")
        OffsetDateTime evaluatedAt,
        @JsonProperty("coins")
        BigDecimal coins,
        @JsonProperty("experience")
        Integer experience,
        @JsonProperty("used_items")
        String usedItems,
        @JsonProperty("complejidad")
        String complexity) {

    /**
     * Backward-compatible constructor without complexity.
     *
     * @param scoreParam raw correction score
     * @param aiUsageScoreParam optional AI-use score
     * @param idempotencyKeyParam request idempotency key
     * @param evaluatedAtParam evaluation time
     * @param coinsParam coins
     * @param experienceParam experience
     * @param usedItemsParam used items
     */
    public CorrectionResultRequest(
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
     * Backward-compatible constructor without reward parameters.
     *
     * @param scoreParam raw correction score
     * @param aiUsageScoreParam optional AI-use score
     * @param idempotencyKeyParam request idempotency key
     * @param evaluatedAtParam evaluation time
     */
    public CorrectionResultRequest(
            BigDecimal scoreParam,
            BigDecimal aiUsageScoreParam,
            String idempotencyKeyParam,
            OffsetDateTime evaluatedAtParam) {
        this(scoreParam, aiUsageScoreParam, idempotencyKeyParam, evaluatedAtParam, null, null, null, null);
    }

    /**
     * Backward-compatible constructor with score, AI usage score, idempotency key, evaluated at and complexity.
     *
     * @param scoreParam raw correction score
     * @param aiUsageScoreParam optional AI-use score
     * @param idempotencyKeyParam request idempotency key
     * @param evaluatedAtParam evaluation time
     * @param complexityParam challenge complexity
     */
    public CorrectionResultRequest(
            BigDecimal scoreParam,
            BigDecimal aiUsageScoreParam,
            String idempotencyKeyParam,
            OffsetDateTime evaluatedAtParam,
            String complexityParam) {
        this(scoreParam, aiUsageScoreParam, idempotencyKeyParam, evaluatedAtParam, null, null, null, complexityParam);
    }
}
