package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Campos de la definición de un desafío que generan una versión nueva al
 * editarse un desafío publicado (G09-HU06). Son exactamente los campos de
 * {@code challenge_version}; ver {@code docs/G09-HU06-VERSIONADO.md}.
 */
public enum VersionedField {
    /** Título del desafío. */
    TITLE,
    /** Consigna del desafío. */
    DESCRIPTION,
    /** Dificultad. */
    DIFFICULTY,
    /** Legacy obligatoriness, kept for history (G09-HU39). */
    @Deprecated
    MANDATORY,
    /** Reintentos permitidos. */
    RETRIES,
    /** Umbral de aprobación. */
    APPROVAL_THRESHOLD,
    /** Submission deadline for attempts. */
    DUE_DATE,
    /** Referencia al material en el módulo de contenido. */
    CONTENT_REFERENCE,
    /** Late submission policy (G09-HU37). */
    LATE_POLICY,
    /** Score penalty for a late submission (G09-HU37). */
    LATE_PENALTY_PERCENT,
    /** Maximum attempt duration (G09-HU37). */
    TIME_LIMIT_MINUTES,
    /** Action when the attempt time limit is reached (G09-HU37). */
    ON_TIME_LIMIT,
    /** Minimum wait between attempts (G09-HU37). */
    COOLDOWN_MINUTES,
    /** Grading mode (G09-HU37). */
    GRADING_MODE,
    /** Maximum score of the scale (G09-HU37). */
    MAX_SCORE,
    /** Historical changes to threshold inclusivity (G09-HU37). */
    THRESHOLD_INCLUSIVE,
    /** Score rounding before the verdict (G09-HU37). */
    SCORE_ROUNDING,
    /** Attempt that sets the challenge result (G09-HU37). */
    COUNTED_ATTEMPT,
    /** Coins awarded by the challenge (G09-HU37). */
    COINS,
    /** Legacy experience multiplier superseded by {@link #XP} (G09-HU37). */
    XP_MULTIPLIER,
    /** Experience on the version, applied per {@link #XP_SEMANTICS}. */
    XP,
    /** How the configured experience is interpreted: flat or proportional maximum. */
    XP_SEMANTICS,
    /** Whether the PAR-04 quality and time variation applies (G09-HU37). */
    QUALITY_VARIATION_ENABLED,
    /** Whether the PAR-05 AI bonus or penalty applies (G09-HU37). */
    AI_ADJUSTMENT_ENABLED,
    /** Whether inventory items may be used (G09-HU37). */
    ITEMS_ALLOWED,
    /** Item effects accepted by the challenge (G09-HU37). */
    ALLOWED_ITEM_EFFECTS,
    /** Maximum items reserved per attempt (G09-HU37). */
    MAX_ITEMS_PER_ATTEMPT,
    /** Whether the challenge admits an LLM variant (G09-HU37). */
    LLM_ALLOWED,
    /** PAR-02 complexity of the LLM variant (G09-HU37). */
    LLM_COMPLEXITY,
    /** Highest AI level an exam may reach (superseded by TUTOR_MODE). */
    ASSESSMENT_AI_CEILING,
    /** AI tutor type the challenge grants by default. */
    TUTOR_MODE,
    /** When students see the score and the verdict (G09-HU37). */
    RESULTS_VISIBILITY,
    /** When students see the correction of a theoretical attempt. */
    CORRECTION_RELEASE,
    /** First instant when attempts may open (deprecated). */
    @Deprecated
    OPENS_AT,
    /** Last instant when attempts may open (deprecated). */
    @Deprecated
    CLOSES_AT,
    /** When a failed attempt subtracts a life (deprecated). */
    @Deprecated
    LIFE_AT_STAKE_POLICY,
    /** Whether attempts may be used to recover a life (deprecated). */
    @Deprecated
    RECOVERY_ALLOWED,
    /** Whether students see the challenge before it opens (deprecated). */
    @Deprecated
    VISIBLE_BEFORE_OPEN
}
