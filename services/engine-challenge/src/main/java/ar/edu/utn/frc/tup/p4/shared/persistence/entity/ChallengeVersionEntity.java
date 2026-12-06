package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence scaffold for a historical version of a challenge.
 * The challenge is intentionally represented by its UUID without a relation.
 *
 * <p>Cada fila es una foto completa de la definición (G09-HU06): una versión
 * publicada no se modifica nunca, la edición crea la siguiente.
 */
@Entity
@Table(
        name = "challenge_version",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_challenge_version_number", columnNames = {"challenge_id", "version_number"}))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeVersionEntity {

    /** Total digits of the experience multiplier column. */
    private static final int XP_MULTIPLIER_PRECISION = 4;
    /** Decimal places of the experience multiplier column. */
    private static final int XP_MULTIPLIER_SCALE = 2;
    /** Length of the changed-field list, widened in V30 for the G09-HU37 options. */
    private static final int CHANGED_FIELDS_LENGTH = 1000;
    /** Length of the stored correction release enum. */
    private static final int CORRECTION_RELEASE_LENGTH = 20;

    /** Version identifier. */
    @Id
    private UUID id;

    /** Parent challenge identifier. */
    private UUID challengeId;
    /** Version number, incremented per challenge. */
    private Integer versionNumber;
    /** Challenge title in this version. */
    private String title;
    /** Challenge description in this version. */
    private String description;

    /** Difficulty in this version. */
    @Enumerated(EnumType.STRING)
    private ChallengeDifficulty difficulty;

    /** Content module reference. Null means the version is INCOMPLETE. */
    private String contentReference;

    /** Professor-configured retries, bounded by PAR-13 when the version is written. */
    private Integer retries;

    /** Approval threshold in this version (0 to 100). */
    private Integer approvalThreshold;

    /** Optional submission deadline in this version; null means no deadline (G09-HU33).
     * G09-HU39: agnostic catalog, always null on new versions, kept for history. */
    private LocalDateTime dueDate;

    /** Whether the challenge is mandatory in this version.
     * G09-HU39: agnostic catalog, always null on new versions, kept for history. */
    private Boolean mandatory;

    /** Late submission policy; null before V30. */
    @Enumerated(EnumType.STRING)
    private LatePolicy latePolicy;

    /** Late score penalty, only with a penalty policy (G09-HU37). */
    private Integer latePenaltyPercent;

    /** Maximum attempt duration in minutes; null when unlimited (G09-HU37). */
    private Integer timeLimitMinutes;

    /** Action when the time limit is reached; null without a time limit (G09-HU37). */
    @Enumerated(EnumType.STRING)
    private TimeLimitAction onTimeLimit;

    /** Minimum wait between attempts in minutes; null before V30. */
    private Integer cooldownMinutes;

    /** Grading mode; null before V30. */
    @Enumerated(EnumType.STRING)
    private GradingMode gradingMode;

    /** Top of the score scale; null before V30. */
    private Integer maxScore;

    /** Historical threshold rule used to reproduce older verdicts; null before V30. */
    private Boolean thresholdInclusive;

    /** Score rounding before the verdict; null before V30. */
    @Enumerated(EnumType.STRING)
    private ScoreRounding scoreRounding;

    /** Attempt that sets the challenge result; null before V30. */
    @Enumerated(EnumType.STRING)
    private CountedAttempt countedAttempt;

    /** Coins awarded on approval; null keeps the mandatory/optional amount (G09-HU37). */
    private Integer coins;

    /**
     * Maximum experience for MAX_PROPORTIONAL. FLAT ignores this field and resolves
     * the maximum from frozen PAR-01 difficulty or PAR-02 complexity.
     */
    private Integer xp;

    /** How {@link #xp} is interpreted; null on historical rows, which read as FLAT. */
    @Enumerated(EnumType.STRING)
    private XpSemantics xpSemantics;

    /** Legacy experience multiplier over PAR-01, superseded by {@link #xp} (G09-HU37). */
    @Column(precision = XP_MULTIPLIER_PRECISION, scale = XP_MULTIPLIER_SCALE)
    private BigDecimal xpMultiplier;

    /** Whether the PAR-04 variation applies; null before V30. */
    private Boolean qualityVariationEnabled;

    /** Whether the PAR-05 AI adjustment applies; null before V30. */
    private Boolean aiAdjustmentEnabled;

    /** Whether inventory items may be used; null before V30. */
    private Boolean itemsAllowed;

    /** Comma-separated accepted item effects; empty for every effect. */
    private String allowedItemEffects;

    /** Maximum items reserved per attempt; null for no limit (G09-HU37). */
    private Integer maxItemsPerAttempt;

    /** Whether the challenge admits an LLM variant; null before V30. */
    private Boolean llmAllowed;

    /** PAR-02 complexity of the LLM variant; null when not set (G09-HU37). */
    private String llmComplexity;

    /** Deprecated exam AI ceiling, kept readable; mirrors {@code tutorMode}. */
    @Enumerated(EnumType.STRING)
    private AiPolicy assessmentAiCeiling;

    /** AI tutor type the challenge grants by default; null when LLM is not allowed. */
    @Enumerated(EnumType.STRING)
    private AiPolicy tutorMode;

    /** When students see the score and the verdict; null before V30. */
    @Enumerated(EnumType.STRING)
    private ResultsVisibility resultsVisibility;

    /** Theoretical correction release; null on historical rows, which read as ON_PASS. */
    @Enumerated(EnumType.STRING)
    @Column(length = CORRECTION_RELEASE_LENGTH)
    private CorrectionRelease correctionRelease;

    /** Fields changed from the previous version; empty in version 1 (G09-HU06). */
    @Convert(converter = VersionedFieldsConverter.class)
    @Column(length = CHANGED_FIELDS_LENGTH)
    private Set<VersionedField> changedFields;

    /** User who created the version: the author in version 1, the editor afterwards. */
    private UUID createdBy;

    /** Version creation time. */
    private LocalDateTime createdAt;

    /** Logical deletion time, when applicable. */
    private LocalDateTime deletedAt;
}
