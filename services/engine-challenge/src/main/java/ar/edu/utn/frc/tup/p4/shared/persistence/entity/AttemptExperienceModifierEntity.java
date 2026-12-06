package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One reward rule that moved the experience of a closed attempt after its rubric rows were split.
 * The applied amount is frozen at closure, so it never follows a later rule change.
 */
@Entity
@Table(
        name = "attempt_experience_modifier",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_attempt_experience_modifier_position",
                        columnNames = {"attempt_id", "position"})
        })
@Data
@Builder
@SuppressWarnings("PMD.CommentSize")
@NoArgsConstructor
@AllArgsConstructor
public class AttemptExperienceModifierEntity {

    /** Maximum length of the modifier type. */
    private static final int TYPE_LENGTH = 30;

    /** Maximum length of the item effect name. */
    private static final int EFFECT_LENGTH = 40;

    /** Exact numeric column definition of the tutor usage score. */
    private static final String SCORE_COLUMN = "NUMERIC(5,2)";

    /** Exact numeric column definition of the item multiplier. */
    private static final String MULTIPLIER_COLUMN = "NUMERIC(6,2)";

    /** Exact numeric column definition of a coin bonus. */
    private static final String BONUS_COINS_COLUMN = "NUMERIC(12,2)";

    /** Modifier row identifier. */
    @Id
    private UUID id;

    /** Attempt the breakdown belongs to. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Modifier type: AI adjustment, cap, item boost, streak boost or streak bonus. */
    @Column(name = "type", nullable = false, length = TYPE_LENGTH)
    private String type;

    /** Tutor usage score that produced the AI adjustment, absent for the other types. */
    @Column(name = "ai_usage_score", columnDefinition = SCORE_COLUMN)
    private BigDecimal aiUsageScore;

    /** Item effect that produced the boost, absent for the other types. */
    @Column(name = "effect", length = EFFECT_LENGTH)
    private String effect;

    /** Factor the item effect applied, absent for the other types. */
    @Column(name = "multiplier", columnDefinition = MULTIPLIER_COLUMN)
    private BigDecimal multiplier;

    /** Experience this modifier added, negative when it removed. */
    @Column(name = "bonus_xp", nullable = false)
    private Integer bonusXp;

    /** Streak length behind a streak boost or bonus, absent for the other types. */
    @Column(name = "streak_length")
    private Integer streakLength;

    /** Coins this modifier added, for item boosts and streak bonuses. */
    @Column(name = "bonus_coins", columnDefinition = BONUS_COINS_COLUMN)
    private BigDecimal bonusCoins;

    /** Percentage a streak boost applied, only for streak boosts. */
    @Column(name = "boost_percent")
    private Integer boostPercent;

    /** Counted facts, only for retry penalties. */
    @Column(name = "occurrences")
    private Integer occurrences;

    /** Percentage the retry penalty applied, only for retry penalties. */
    @Column(name = "penalty_percent")
    private Integer penaltyPercent;

    /** Whether the maximum reduced the retry penalty component. */
    @Column(name = "capped")
    private Boolean capped;

    /** Application order of the modifier inside the pipeline. */
    @Column(name = "position", nullable = false)
    private Integer position;
}
