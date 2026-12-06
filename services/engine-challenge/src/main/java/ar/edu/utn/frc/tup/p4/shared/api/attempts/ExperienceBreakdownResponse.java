package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * Experience awarded by an attempt, split into the rubric rows that produced it and the modifiers
 * that moved it afterwards.
 *
 * <p>Frozen when the attempt closed, so it explains the award that was granted rather than the award
 * the current rules would produce. The identity {@code total_awarded = sum(rows) + sum(modifiers)}
 * holds for every stored breakdown.
 *
 * @param totalAwarded experience actually awarded, the same value as {@code experience}
 * @param totalCoinsAwarded coins actually awarded, matching attempt coins
 * @param rows rubric rows and the experience each one contributed
 * @param modifiers reward rules that changed the experience after the rows were split
 * @param retryPenalty retry penalty explanation; absent when the attempt has no frozen policy
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Desglose de la experiencia otorgada por el intento")
public record ExperienceBreakdownResponse(
        @Schema(description = "Experiencia efectivamente otorgada")
        @JsonProperty("total_awarded")
        int totalAwarded,

        @Schema(description = "Monedas efectivamente otorgadas")
        @JsonProperty("total_coins_awarded")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal totalCoinsAwarded,

        @Schema(description = "Filas de rubrica y la experiencia que aporto cada una")
        List<Row> rows,

        @Schema(description = "Reglas que modificaron la experiencia despues del reparto por rubrica")
        List<Modifier> modifiers,

        @Schema(description = "Penalizacion por reintentos: politica congelada al abrir, hechos contados y "
                + "aritmetica. Ausente en examenes, LLM, recuperaciones, intentos sin XP e intentos anteriores")
        @JsonProperty("retry_penalty")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        RetryPenaltyResponse retryPenalty) {

    /**
     * Creates a breakdown without a retry penalty block.
     *
     * @param awardedXp experience awarded
     * @param coins coins awarded
     * @param rubricRows rubric rows
     * @param appliedModifiers applied modifiers
     */
    public ExperienceBreakdownResponse(int awardedXp, BigDecimal coins, List<Row> rubricRows,
            List<Modifier> appliedModifiers) {
        this(awardedXp, coins, rubricRows, appliedModifiers, null);
    }

    /**
     * Backward-compatible constructor for responses without coin awards.
     *
     * @param awardedXp experience awarded
     * @param rubricRows rubric rows
     * @param appliedModifiers applied modifiers
     */
    public ExperienceBreakdownResponse(int awardedXp, List<Row> rubricRows, List<Modifier> appliedModifiers) {
        this(awardedXp, null, rubricRows, appliedModifiers);
    }

    /**
     * One rubric row and the experience it contributed.
     *
     * <p>A stored {@code base} row is published split across the rubric criteria of the same result
     * when they are known, because the award can be frozen before the correction reports them.
     *
     * @param rowId published identifier: the criterion id prefixed with {@code criterion-}, or {@code base}
     * @param xpAwarded experience contributed by the row
     */
    public record Row(
            @Schema(description = "Identificador de la fila")
            @JsonProperty("row_id")
            String rowId,

            @Schema(description = "Experiencia aportada por la fila")
            @JsonProperty("xp_awarded")
            BigDecimal xpAwarded) {
    }

    /**
     * One reward rule that changed the experience after the rows were split.
     *
     * @param type modifier type
     * @param aiUsageScore tutor usage score, published only for {@code AI_ADJUSTMENT}
     * @param effect item effect name, published only for item boosts
     * @param multiplier frozen Accounting factor, published only for item boosts
     * @param bonusXp experience the rule added, negative when it removed
     * @param streakLength length of streak or goal count at award time
     * @param bonusCoins coins added by the item boost or streak bonus
     * @param boostPercent percentage applied by the streak boost
     * @param occurrences counted facts, only for retry penalties
     * @param penaltyPercent percentage the retry penalty component applied
     * @param capped whether the maximum penalty reduced the component
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Modifier(
            @Schema(description = "Tipo de modificador")
            String type,

            @Schema(description = "Score de uso del tutor que produjo el ajuste de IA")
            @JsonProperty("ai_usage_score")
            BigDecimal aiUsageScore,

            @Schema(description = "Efecto del item que produjo el boost")
            String effect,

            @Schema(description = "Factor que aplico el efecto del item")
            BigDecimal multiplier,

            @Schema(description = "Experiencia que agrego el modificador; negativa cuando quito")
            @JsonProperty("bonus_xp")
            int bonusXp,

            @Schema(description = "Longitud de la racha al momento del calculo")
            @JsonProperty("streak_length")
            Integer streakLength,

            @Schema(description = "Additional coins awarded by an item boost or streak bonus")
            @JsonProperty("bonus_coins")
            BigDecimal bonusCoins,

            @Schema(description = "Porcentaje de boost aplicado por la racha")
            @JsonProperty("boost_percent")
            Integer boostPercent,

            @Schema(description = "Hechos contados por la penalizacion por reintentos")
            Integer occurrences,

            @Schema(description = "Porcentaje que aplico este componente de la penalizacion")
            @JsonProperty("penalty_percent")
            Integer penaltyPercent,

            @Schema(description = "Si el tope de la penalizacion redujo este componente")
            Boolean capped) {

        /**
         * Backward-compatible constructor for modifiers without streak fields.
         *
         * @param modifierType modifier type
         * @param usageScore tutor usage score
         * @param effectName item effect
         * @param itemMultiplier item multiplier
         * @param xpDelta experience added
         */
        public Modifier(String modifierType, BigDecimal usageScore, String effectName, BigDecimal itemMultiplier, int xpDelta) {
            this(modifierType, usageScore, effectName, itemMultiplier, xpDelta, null, null, null, null, null, null);
        }
    }

    /**
     * Projects a stored breakdown onto the published shape.
     *
     * @param breakdown stored breakdown
     * @return published breakdown
     */
    public static ExperienceBreakdownResponse of(ExperienceBreakdown breakdown) {
        return of(breakdown, breakdown.totalCoinsAwarded());
    }

    /**
     * Projects a stored breakdown onto the published shape with a fallback coin total.
     *
     * @param breakdown stored breakdown
     * @param fallbackCoins fallback coins when breakdown has no recorded coin total
     * @return published breakdown
     */
    public static ExperienceBreakdownResponse of(ExperienceBreakdown breakdown, BigDecimal fallbackCoins) {
        BigDecimal coins = breakdown.totalCoinsAwarded() != null ? breakdown.totalCoinsAwarded() : fallbackCoins;
        List<Row> rows = breakdown.rows().stream()
                .map(row -> new Row(row.rowId(), row.xpAwarded()))
                .toList();
        List<Modifier> modifiers = breakdown.modifiers().stream()
                .map(modifier -> new Modifier(modifier.type(), modifier.aiUsageScore(), modifier.effect(),
                        modifier.multiplier(), modifier.bonusXp(), modifier.streakLength(),
                        modifier.bonusCoins(), modifier.boostPercent(), modifier.occurrences(),
                        modifier.penaltyPercent(), modifier.capped()))
                .toList();
        return new ExperienceBreakdownResponse(breakdown.total(), coins, rows, modifiers, null);
    }

    /**
     * Returns this breakdown with the retry penalty explanation.
     *
     * @param penalty explanation, or null when none applies
     * @return breakdown carrying the block
     */
    public ExperienceBreakdownResponse withRetryPenalty(RetryPenaltyResponse penalty) {
        return new ExperienceBreakdownResponse(totalAwarded, totalCoinsAwarded, rows, modifiers, penalty);
    }
}
