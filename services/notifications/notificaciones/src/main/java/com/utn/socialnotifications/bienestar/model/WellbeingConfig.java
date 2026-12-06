package com.utn.socialnotifications.bienestar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Editable parameters of the wellbeing service: weights, thresholds, windows and frequencies.
 *
 * <p>A single row whose absence would break the calculation; the seed of
 * {@code V49__create_wellbeing.sql} creates it. Reading it never locks it and updates are meant to
 * come from an admin surface, never from this service's own logic.</p>
 */
@Entity
@Table(name = "wellbeing_config")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingConfig {

    /** Fixed identifier of the single configuration row. */
    public static final short SINGLE_ROW_ID = 1;

    /** Length of the zone identifier column. */
    private static final int ZONE_ID_LENGTH = 60;

    /** Length of the editor identity column. */
    private static final int EDITOR_LENGTH = 120;

    /** Increment applied to the version on every edit. */
    private static final long VERSION_STEP = 1L;

    /** Fixed identifier of the single configuration row. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Short id;

    /** Weight of the progress component. */
    @Column(name = "weight_progress", nullable = false)
    private BigDecimal weightProgress;

    /** Weight of the experience component. */
    @Column(name = "weight_xp", nullable = false)
    private BigDecimal weightXp;

    /** Weight of the lives and constancy component. */
    @Column(name = "weight_lives_constancy", nullable = false)
    private BigDecimal weightLivesConstancy;

    /** Weight of the AI usage component. */
    @Column(name = "weight_ai", nullable = false)
    private BigDecimal weightAi;

    /** Highest score still considered sad on a first calculation. */
    @Column(name = "base_sad_max", nullable = false)
    private int baseSadMax;

    /** Lowest score already considered happy on a first calculation. */
    @Column(name = "base_happy_min", nullable = false)
    private int baseHappyMin;

    /** Score needed to move up from sad to neutral. */
    @Column(name = "hysteresis_up_to_neutral", nullable = false)
    private int hysteresisUpToNeutral;

    /** Score below which a neutral student falls back to sad. */
    @Column(name = "hysteresis_down_to_sad", nullable = false)
    private int hysteresisDownToSad;

    /** Score needed to move up from neutral to happy. */
    @Column(name = "hysteresis_up_to_happy", nullable = false)
    private int hysteresisUpToHappy;

    /** Score below which a happy student falls back to neutral. */
    @Column(name = "hysteresis_down_to_neutral", nullable = false)
    private int hysteresisDownToNeutral;

    /** Number of finished calendar weeks in the constancy window. */
    @Column(name = "constancy_weeks", nullable = false)
    private int constancyWeeks;

    /** Number of recent AI scores averaged by the AI component. */
    @Column(name = "ai_recent_scores", nullable = false)
    private int aiRecentScores;

    /** Minimum gap between the highest and lowest note to keep a specific message. */
    @Column(name = "specific_message_min_gap", nullable = false)
    private int specificMessageMinGap;

    /** Number of already shown variants excluded by the rotation. */
    @Column(name = "variants_remembered", nullable = false)
    private int variantsRemembered;

    /** Maximum notifications per week, student and course. */
    @Column(name = "max_notifications_per_week", nullable = false)
    private int maxNotificationsPerWeek;

    /** Delay used to group consecutive events before recalculating. */
    @Column(name = "recalc_debounce_seconds", nullable = false)
    private int recalcDebounceSeconds;

    /** Minimum percentile to consider the student near the top cutoff; null keeps promotion off. */
    @Column(name = "promotion_percentile_min")
    private Integer promotionPercentileMin;

    /** Time zone that defines the calendar week boundaries. */
    @Column(name = "zone_id", nullable = false, length = ZONE_ID_LENGTH)
    private String zoneId;

    /** Incremented on every edit; stamped into each result for traceability. */
    @Column(name = "version", nullable = false)
    private long version;

    /** Identity of the last editor. */
    @Column(name = "updated_by", nullable = false, length = EDITOR_LENGTH)
    private String updatedBy;

    /** Moment of the last edit. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected WellbeingConfig() {
        // Required by JPA.
    }

    /**
     * Creates the single configuration row from a params snapshot.
     *
     * @param params initial parameters.
     * @param editor identity that seeded the row.
     * @param editedAt moment of the seed.
     */
    public WellbeingConfig(final WellbeingParams params, final String editor, final Instant editedAt) {
        this.id = SINGLE_ROW_ID;
        this.version = params.version();
        apply(params, editor, editedAt);
    }

    /**
     * Applies an edit, advancing the version so traceability stays intact.
     *
     * @param params new parameters.
     * @param editor identity that edited the row.
     * @param editedAt moment of the edit.
     */
    public void update(final WellbeingParams params, final String editor, final Instant editedAt) {
        this.version = this.version + VERSION_STEP;
        apply(params, editor, editedAt);
    }

    /**
     * Copies every parameter into the row.
     *
     * @param params new parameters.
     * @param editor identity that edited the row.
     * @param editedAt moment of the edit.
     */
    private void apply(final WellbeingParams params, final String editor, final Instant editedAt) {
        Objects.requireNonNull(params, "params must not be null");
        this.weightProgress = params.weights().progress();
        this.weightXp = params.weights().xp();
        this.weightLivesConstancy = params.weights().livesConstancy();
        this.weightAi = params.weights().ai();
        this.baseSadMax = params.baseThresholds().sadMax();
        this.baseHappyMin = params.baseThresholds().happyMin();
        this.hysteresisUpToNeutral = params.hysteresis().upToNeutral();
        this.hysteresisDownToSad = params.hysteresis().downToSad();
        this.hysteresisUpToHappy = params.hysteresis().upToHappy();
        this.hysteresisDownToNeutral = params.hysteresis().downToNeutral();
        this.constancyWeeks = params.windows().constancyWeeks();
        this.aiRecentScores = params.windows().aiRecentScores();
        this.specificMessageMinGap = params.messageRules().specificMessageMinGap();
        this.variantsRemembered = params.messageRules().variantsRemembered();
        this.maxNotificationsPerWeek = params.messageRules().maxNotificationsPerWeek();
        this.recalcDebounceSeconds = params.messageRules().recalcDebounceSeconds();
        this.promotionPercentileMin = params.messageRules().promotionPercentileMin();
        this.zoneId = params.zoneId();
        this.updatedBy = Objects.requireNonNull(editor, "editor must not be null");
        this.updatedAt = Objects.requireNonNull(editedAt, "editedAt must not be null");
    }

    /**
     * Gets the fixed identifier.
     *
     * @return identifier.
     */
    public Short getId() {
        return id;
    }

    /**
     * Gets the progress weight.
     *
     * @return weight.
     */
    public BigDecimal getWeightProgress() {
        return weightProgress;
    }

    /**
     * Gets the experience weight.
     *
     * @return weight.
     */
    public BigDecimal getWeightXp() {
        return weightXp;
    }

    /**
     * Gets the lives and constancy weight.
     *
     * @return weight.
     */
    public BigDecimal getWeightLivesConstancy() {
        return weightLivesConstancy;
    }

    /**
     * Gets the AI usage weight.
     *
     * @return weight.
     */
    public BigDecimal getWeightAi() {
        return weightAi;
    }

    /**
     * Gets the first-calculation sad limit.
     *
     * @return highest sad score.
     */
    public int getBaseSadMax() {
        return baseSadMax;
    }

    /**
     * Gets the first-calculation happy limit.
     *
     * @return lowest happy score.
     */
    public int getBaseHappyMin() {
        return baseHappyMin;
    }

    /**
     * Gets the sad-to-neutral hysteresis threshold.
     *
     * @return minimum score to move up to neutral.
     */
    public int getHysteresisUpToNeutral() {
        return hysteresisUpToNeutral;
    }

    /**
     * Gets the neutral-to-sad hysteresis threshold.
     *
     * @return score below which neutral falls back to sad.
     */
    public int getHysteresisDownToSad() {
        return hysteresisDownToSad;
    }

    /**
     * Gets the neutral-to-happy hysteresis threshold.
     *
     * @return minimum score to move up to happy.
     */
    public int getHysteresisUpToHappy() {
        return hysteresisUpToHappy;
    }

    /**
     * Gets the happy-to-neutral hysteresis threshold.
     *
     * @return score below which happy falls back to neutral.
     */
    public int getHysteresisDownToNeutral() {
        return hysteresisDownToNeutral;
    }

    /**
     * Gets the constancy window size in weeks.
     *
     * @return week count.
     */
    public int getConstancyWeeks() {
        return constancyWeeks;
    }

    /**
     * Gets the number of recent AI scores averaged.
     *
     * @return score count.
     */
    public int getAiRecentScores() {
        return aiRecentScores;
    }

    /**
     * Gets the minimum gap to keep a specific message.
     *
     * @return gap in points.
     */
    public int getSpecificMessageMinGap() {
        return specificMessageMinGap;
    }

    /**
     * Gets how many shown variants the rotation remembers.
     *
     * @return variant count.
     */
    public int getVariantsRemembered() {
        return variantsRemembered;
    }

    /**
     * Gets the weekly notification cap.
     *
     * @return maximum notifications per week.
     */
    public int getMaxNotificationsPerWeek() {
        return maxNotificationsPerWeek;
    }

    /**
     * Gets the recalculation debounce.
     *
     * @return delay in seconds.
     */
    public int getRecalcDebounceSeconds() {
        return recalcDebounceSeconds;
    }

    /**
     * Gets the promotion percentile threshold.
     *
     * @return minimum percentile or null when promotion is off.
     */
    public Integer getPromotionPercentileMin() {
        return promotionPercentileMin;
    }

    /**
     * Gets the zone that defines week boundaries.
     *
     * @return zone identifier.
     */
    public String getZoneId() {
        return zoneId;
    }

    /**
     * Gets the configuration version.
     *
     * @return version.
     */
    public long getVersion() {
        return version;
    }

    /**
     * Gets the last editor identity.
     *
     * @return editor.
     */
    public String getUpdatedBy() {
        return updatedBy;
    }

    /**
     * Gets the last edit moment.
     *
     * @return last update instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
