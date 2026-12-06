package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Student challenge attempt mapped to the {@code attempt} table.
 *
 * <p>Pinned to the active challenge version when opened
 * ({@code challengeVersionId}) and always evaluated against that version.
 */
@Entity
@SuppressWarnings("PMD.CommentSize")
@Table(name = "attempt", uniqueConstraints = @UniqueConstraint(
        name = "uk_attempt_active_student_challenge",
        columnNames = "active_attempt_key"))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptEntity {

    /** Length of three UUIDs separated by colons. */
    private static final int ACTIVE_KEY_LENGTH = 110;
    /** Column definition for unbounded text fields. */
    private static final String TEXT_COLUMN = "TEXT";
    /** Storage length of a practical correction reason. */
    private static final int PRACTICAL_CORRECTION_REASON_LENGTH = 30;
    /** Storage length of a stable workspace provisioning error code. */
    private static final int WORKSPACE_PREPARATION_ERROR_LENGTH = 64;
    /** Storage length of the frozen technical abort reason. */
    private static final int PRACTICAL_ABORT_REASON_LENGTH = 64;
    /** Length of a SHA-256 hexadecimal representation. */
    private static final int FINGERPRINT_LENGTH = 64;
    /** Longest opaque publication reference, as the journal stores it. */
    private static final int PUBLICATION_REF_LENGTH = 255;
    /** Length of the UUID used as correction idempotency key. */
    private static final int IDEMPOTENCY_KEY_LENGTH = 36;
    /** Maximum length of the Tema 05 correction reference. */
    private static final int CORRECTION_ID_LENGTH = 100;
    /** Maximum length of the node-reported allowed item types list. */
    private static final int NODE_ALLOWED_ITEM_TYPES_LENGTH = 500;
    /** Maximum length of the node-reported AI roles list. */
    private static final int NODE_AI_ROLES_LENGTH = 100;
    /** Maximum length of an AI assistance level name. */
    private static final int AI_POLICY_LENGTH = 16;
    /** Column length for node difficulty key overrides. */
    private static final int NODE_DIFFICULTY_LENGTH = 50;
    /** Decimal precision for earned coins; 100000 base coins times the 9999.99 Accounting cap plus bonuses. */
    private static final int COINS_PRECISION = 12;
    /** Decimal scale for earned coins. */
    private static final int COINS_SCALE = 2;
    /** Maximum length of the manual results publication reason (#614). */
    private static final int RESULTS_PUBLISHED_REASON_LENGTH = 100;

    /** Identificador del intento. */
    @Id
    private UUID id;

    /** Organization of the attempt, taken from its challenge. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Alumno que hace el intento, tomado del token. */
    private UUID studentId;

    /** Desafío intentado. */
    private UUID challengeId;

    /** Versión del desafío vigente al abrir el intento; no cambia nunca. */
    private UUID challengeVersionId;

    /** Course context the student is taking the challenge in. */
    @Column(name = "course_id")
    private UUID courseId;

    /** Roadmap node the attempt was opened from, published in the closure event. */
    @Column(name = "node_id")
    private UUID nodeId;

    /** Time limit the node reported on opening, or null when the pinned version applies (#302). */
    @Column(name = "node_time_limit_minutes")
    private Integer nodeTimeLimitMinutes;

    /** Retries the node reported on opening, or null when the pinned version applies (#302). */
    @Column(name = "node_allowed_retries")
    private Integer nodeAllowedRetries;

    /** Item types the node reported on opening, comma-separated, or null for the version rules (#302). */
    @Column(name = "node_allowed_item_types", length = NODE_ALLOWED_ITEM_TYPES_LENGTH)
    private String nodeAllowedItemTypes;

    /** Whether the node configured this attempt as an exam, withholding feedback until it closes (#302). */
    @Builder.Default
    @Column(name = "node_exam_mode", nullable = false)
    private Boolean nodeExamMode = Boolean.FALSE;

    /** Exam flag reported by Roadmap, frozen when the attempt was opened. */
    @Column(name = "node_is_exam")
    private Boolean nodeIsExam;

    /** Whether the node uses AI, frozen when the attempt was opened; null when the version decides. */
    @Column(name = "node_uses_ai")
    private Boolean nodeUsesAi;

    /** AI assistance level the node granted, frozen when the attempt was opened; null when the gate reported none. */
    @Enumerated(EnumType.STRING)
    @Column(name = "node_ai_policy", length = AI_POLICY_LENGTH)
    private AiPolicy nodeAiPolicy;

    /** Effective AI assistance level frozen for practical provisioning; null when legacy or unfrozen. */
    @Enumerated(EnumType.STRING)
    @Column(name = "ai_policy", length = AI_POLICY_LENGTH)
    private AiPolicy aiPolicy;

    /** AI roles the node granted, comma-separated, or null when the challenge evaluator decides. */
    @Column(name = "node_ai_roles", length = NODE_AI_ROLES_LENGTH)
    private String nodeAiRoles;

    /** Whether the node admits items at all, frozen when the attempt was opened; null when the version applies. */
    @Column(name = "node_items_allowed")
    private Boolean nodeItemsAllowed;

    /** Course section Roadmap reported when the attempt opened (#462); null when unreported. Sent to Tema 05. */
    @Column(name = "course_section_id")
    private UUID courseSectionId;

    /**
     * Whether the attempt was opened as an exam attempt ({@code attempt_type = EXAM}).
     * An exam attempt counts as a normal attempt but never puts a life at stake.
     */
    @Column(name = "is_exam", nullable = false)
    private boolean isExam;

    /** The student started without items, so the reservation asks Accounting for none (issue #407). */
    @Builder.Default
    @Column(name = "items_declined", nullable = false)
    private Boolean itemsDeclined = Boolean.FALSE;
    /** Difficulty key the node reported on opening, or null when the pinned version applies (#403). */
    @Column(name = "node_difficulty", length = NODE_DIFFICULTY_LENGTH)
    private String nodeDifficulty;

    /** Category or origin of the attempt (NORMAL, RECOVERY, LLM). */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private ChallengeCategory category = ChallengeCategory.NORMAL;

    /** Sequential attempt number for the challenge; null for RECOVERY and LLM attempts. */
    @Column(name = "attempt_number")
    private Integer attemptNumber;

    /**
     * Frozen NORMAL-series retry allowance, fixed by its first attempt.
     * Null only on rows created before the cohort policy; consumers fail
     * explicitly instead of falling back to the version value.
     */
    @Column(name = "effective_retries")
    private Integer effectiveRetries;

    /** Whether the submission was delivered after the nominal deadline. */
    @Builder.Default
    @Column(name = "is_late", nullable = false)
    private Boolean isLate = Boolean.FALSE;

    /** Whether this attempt belongs to a mandatory challenge. */
    @Builder.Default
    @Column(name = "is_mandatory", nullable = false)
    private Boolean isMandatory = Boolean.FALSE;

    /** Estado del intento. */
    @Enumerated(EnumType.STRING)
    private AttemptStatus status;

    /** Optional reference to the authorization emitted by Roadmap. */
    @Column(name = "authorization_ref")
    private String authorizationRef;

    /** Coins awarded after attempt correction. */
    @Column(name = "coins", precision = COINS_PRECISION, scale = COINS_SCALE)
    private BigDecimal coins;

    /** Experience points awarded after attempt correction. */
    @Column(name = "experience")
    private Integer experience;

    /** Frozen exclusion from rewards when another NORMAL attempt already approved the challenge in this cohort. */
    @Column(name = "rewards_suppressed", nullable = false)
    private boolean rewardsSuppressed;

    /** Items consumed by the student during this attempt. */
    @Column(name = "used_items", columnDefinition = TEXT_COLUMN)
    private String usedItems;

    /** Item effects captured when the attempt opened to modify rewards upon completion. */
    @Column(name = "item_effects", columnDefinition = TEXT_COLUMN)
    private String itemEffects;

    /** Accounting item facts frozen at reservation; null on historical attempts. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reserved_item_snapshot", columnDefinition = "JSON")
    private List<ReservedItemSnapshot> reservedItemSnapshot;

    /** Cohort-effective Courses parameters frozen when the attempt opened. */
    @Column(name = "reward_parameters_snapshot", columnDefinition = TEXT_COLUMN)
    private String rewardParametersSnapshot;

    /** Database key present only while this attempt is active. */
    @Column(name = "active_attempt_key", length = ACTIVE_KEY_LENGTH)
    private String activeAttemptKey;

    /** Retry-budget participation: null is legacy, false means never activated. */
    @Column(name = "counts_toward_budget")
    private Boolean countsTowardBudget;

    /**
     * Whether a staff member annulled this attempt. A technical cancellation also releases the
     * budget, so this marker keeps the two apart when reporting and when describing the attempt's
     * provisioning phase.
     */
    @Builder.Default
    @Column(name = "staff_annulled", nullable = false)
    private Boolean staffAnnulled = Boolean.FALSE;

    /** Moment Tema 05 acknowledged this attempt's provisioning identity. */
    @Column(name = "provisioning_requested_at")
    private LocalDateTime provisioningRequestedAt;

    /** Moment the reservation outcome became known, including an empty result or definitive refusal. */
    @Column(name = "reservation_confirmed_at")
    private LocalDateTime reservationConfirmedAt;

    /** Exact Tema 05 deadline retained across retries and configuration changes. */
    @Column(name = "workspace_deadline")
    private Instant workspaceDeadline;

    /** Moment the workspace was first observed READY; from then on the preparation limit never applies. */
    @Column(name = "workspace_ready_at")
    private LocalDateTime workspaceReadyAt;

    /** Immutable identity of the single activation this attempt may apply remotely. */
    @Column(name = "activation_key")
    private UUID activationKey;

    /** Academic start decided before the remote activation; committed as started_at only after the ACK. */
    @Column(name = "activation_started_at")
    private LocalDateTime activationStartedAt;

    /** Academic deadline decided with the activation; committed as expires_at only after the ACK. */
    @Column(name = "activation_deadline")
    private LocalDateTime activationDeadline;

    /** Moment the reservation request was attempted, written before the HTTP call for ambiguity recovery. */
    @Column(name = "reservation_requested_at")
    private LocalDateTime reservationRequestedAt;

    /** Exact item instance IDs captured from Accounting's preview, comma-separated; empty = none. */
    @Column(name = "pinned_item_instance_ids", columnDefinition = TEXT_COLUMN)
    private String pinnedItemInstanceIds;

    /** Monotonic Accounting round of the current reservation; null on the legacy path. */
    @Column(name = "reservation_generation")
    private Integer reservationGeneration;

    /** Identity of the release decision pending acknowledgement, reused by every retry. */
    @Column(name = "release_key")
    private UUID releaseKey;

    /** Moment the release was requested, written before the HTTP call for ambiguity recovery. */
    @Column(name = "release_requested_at")
    private LocalDateTime releaseRequestedAt;

    /** Accounting requires manual reconciliation of an unattributed legacy reservation. */
    @Column(name = "release_reconciliation_required", nullable = false)
    private boolean releaseReconciliationRequired;

    /** Moment Accounting acknowledged the release of this round. */
    @Column(name = "release_confirmed_at")
    private LocalDateTime releaseConfirmedAt;

    /** Moment the technical practical abort had to be sent to Tema 05. */
    @Column(name = "practical_abort_requested_at")
    private LocalDateTime practicalAbortRequestedAt;

    /** Frozen contract reason of the technical practical abort, reused on every retry. */
    @Column(name = "practical_abort_reason", length = PRACTICAL_ABORT_REASON_LENGTH)
    private String practicalAbortReason;

    /** Moment Tema 05 acknowledged the technical practical abort. */
    @Column(name = "practical_abort_confirmed_at")
    private LocalDateTime practicalAbortConfirmedAt;

    /**
     * Effective AI tutor permission frozen for practical workspace provisioning;
     * null when legacy or unfrozen.
     */
    @Column(name = "tutor_enabled")
    private Boolean tutorEnabled;

    /** Reason returned by Tema 05 when a practical correction has no score. */
    @Column(name = "practical_review_reason", length = PRACTICAL_CORRECTION_REASON_LENGTH)
    private String practicalCorrectionReason;

    /** Whether the stored correction still awaits its AI evaluation. */
    @Builder.Default
    @Column(name = "ai_evaluation_pending", nullable = false)
    private Boolean aiEvaluationPending = Boolean.FALSE;

    /** Corrector-reported LLM complexity kept for a deferred reward finalization. */
    @Column(name = "correction_complexity")
    private String correctionComplexity;

    /** Callback AI score retained until the professor finalizes the academic grade. */
    @Column(name = "correction_ai_usage_score", columnDefinition = "NUMERIC")
    private BigDecimal correctionAiUsageScore;

    /** Stable code of the latest practical workspace provisioning failure. */
    @Column(name = "workspace_preparation_error", length = WORKSPACE_PREPARATION_ERROR_LENGTH)
    private String workspacePreparationError;

    /** When the latest practical workspace provisioning attempt failed. */
    @Column(name = "workspace_preparation_failed_at")
    private LocalDateTime workspacePreparationFailedAt;

    /** HTTP status of the Tema 05 problem behind the latest workspace failure, when it was a 4xx. */
    @Column(name = "workspace_preparation_http_status")
    private Integer workspacePreparationHttpStatus;

    /** Momento de apertura: arranca el cronómetro del lado del servidor. */
    private LocalDateTime startedAt;

    /** Effective attempt deadline frozen before external provisioning. */
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    /**
     * Closing instant of the student's exception (teacher reopening), frozen when the attempt opens.
     * When set it replaces the pinned version due date as the end of this attempt; null keeps the
     * version value, so attempts opened without an exception behave exactly as before.
     */
    @Column(name = "effective_closes_at")
    private LocalDateTime effectiveClosesAt;

    /** Whether a timeout submission still awaits the content service's
     * authoritative finalization. */
    @Builder.Default
    @Column(name = "finalization_pending", nullable = false)
    private Boolean finalizationPending = Boolean.FALSE;

    /** Momento de entrega: congela el cronómetro. */
    private LocalDateTime submittedAt;

    /** Server-calculated resolution duration in seconds, when submitted. */
    @Column(name = "resolution_duration_seconds")
    private Long resolutionDurationSeconds;

    /** SHA-256 fingerprint of the opaque resolution submitted by the student. */
    @Column(name = "resolution_fingerprint", length = FINGERPRINT_LENGTH)
    private String resolutionFingerprint;

    /** Time when the corrector accepted this attempt for asynchronous processing. */
    @Column(name = "correction_dispatched_at")
    private LocalDateTime correctionDispatchedAt;

    /** Stable key sent to the corrector and required back in its callback. */
    @Column(name = "correction_idempotency_key", nullable = false,
            unique = true, length = IDEMPOTENCY_KEY_LENGTH)
    private String correctionIdempotencyKey;

    /** Tema 05 correction that set the result, written once (#316). */
    @Column(name = "correction_id", length = CORRECTION_ID_LENGTH)
    private String correctionId;

    /** Publication freeze journal row the attempt was opened against; null when none applied. */
    @Column(name = "publication_freeze_id")
    private UUID publicationFreezeId;

    /** Opaque Tema 05 publication identity frozen at opening; null when none applied. */
    @Column(name = "publication_id", length = PUBLICATION_REF_LENGTH)
    private String publicationId;

    /** Opaque Tema 05 publication revision frozen at opening; null when none applied. */
    @Column(name = "publication_revision", length = PUBLICATION_REF_LENGTH)
    private String publicationRevision;

    /** Original practical criterion constraint; null means no explicit legacy fact. */
    @Column(name = "required_minimums_met")
    private Boolean requiredMinimumsMet;

    /** Momento de cierre, con o sin veredicto. */
    private LocalDateTime completedAt;

    /** Quien creó el registro. */
    private UUID createdBy;

    /** Momento de alta del registro. */
    private LocalDateTime createdAt;

    /** Momento de la última modificación. */
    private LocalDateTime updatedAt;

    /** Momento de baja lógica, si corresponde. */
    private LocalDateTime deletedAt;

    /** Motivo de cierre sin veredicto: vencimiento, cancelación o abandono (G09-HU10). */
    private String closureReason;

    /** Accounting life-hold identifier; null when no life was reserved on opening. */
    @Column(name = "life_hold_id", length = IDEMPOTENCY_KEY_LENGTH)
    private String lifeHoldId;

    /** Whether the closure asked Accounting for a life debit; null on rows closed before V113. */
    @Column(name = "life_debit_requested")
    private Boolean lifeDebitRequested;

    /** Depletion a RECOVERY attempt resolves, frozen on opening; null when none applied. */
    @Column(name = "depletion_id")
    private UUID depletionId;

    /** True when the opening froze the retry penalty sources; null on legacy rows. */
    @Column(name = "xp_penalty_sources_frozen")
    private Boolean xpPenaltySourcesFrozen;

    /** When a professor manually published this attempt's results before close (#614). */
    @Column(name = "results_published_at")
    private Instant resultsPublishedAt;

    /** Staff user who manually published this attempt's results (#614). */
    @Column(name = "results_published_by")
    private UUID resultsPublishedBy;

    /** Optional reason recorded when manually publishing this attempt's results (#614). */
    @Column(name = "results_published_reason", length = RESULTS_PUBLISHED_REASON_LENGTH)
    private String resultsPublishedReason;

    /** Optimistic version protecting concurrent lifecycle transitions. */
    @Version
    private Long version;

    /**
     * Returns the frozen allowance of the NORMAL series; legacy rows fail.
     * @return frozen additional attempts allowed by the series
     * @throws IllegalStateException when a legacy row has no frozen allowance
     */
    public int requireEffectiveRetries() {
        if (effectiveRetries == null) {
            throw new IllegalStateException(
                    "Attempt " + id + " has no frozen effective retry allowance; "
                            + "the cohort retry policy does not support legacy rows");
        }
        return effectiveRetries;
    }

    /**
     * Backward-compatibility getter for course cohort identifier.
     *
     * @return course identifier
     */
    public UUID getCourseCohortId() {
        return courseId;
    }

    /**
     * Backward-compatibility setter for course cohort identifier.
     *
     * @param courseCohortId course identifier
     */
    public void setCourseCohortId(UUID courseCohortId) {
        this.courseId = courseCohortId;
    }

    /**
     * Custom builder extension for backward compatibility with courseCohortId.
     */
    public static class AttemptEntityBuilder {
        /**
         * Sets courseId using the legacy courseCohortId parameter.
         *
         * @param courseCohortId course identifier
         * @return builder instance
         */
        public AttemptEntityBuilder courseCohortId(UUID courseCohortId) {
            this.courseId = courseCohortId;
            return this;
        }
    }

    /** Synchronizes the database concurrency key with the lifecycle state. */
    @PrePersist
    @PreUpdate
    void synchronizeActiveAttemptKey() {
        activeAttemptKey = activeKeyOrNull();
        if (correctionIdempotencyKey == null && id != null) {
            correctionIdempotencyKey = id.toString();
        }
        if (category == null) {
            category = ChallengeCategory.NORMAL;
        }
        if (isLate == null) {
            isLate = Boolean.FALSE;
        }
        if (aiEvaluationPending == null) {
            aiEvaluationPending = Boolean.FALSE;
        }
        if (finalizationPending == null) {
            finalizationPending = Boolean.FALSE;
        }
        if (isMandatory == null) {
            isMandatory = Boolean.FALSE;
        }
    }

    /**
     * Builds the uniqueness key for open and provisioning attempts.
     * Pending practical corrections are guarded by the start policy.
     *
     * @return the key while an attempt is open or provisioning
     */
    private String activeKeyOrNull() {
        return status == AttemptStatus.STARTED || status == AttemptStatus.PROVISIONING
                || status == AttemptStatus.PENDING_MANUAL
                ? studentId + ":" + challengeId + ":" + courseId
                : null;
    }

    /** Whether an organization owns this attempt.
     * @param organization caller organization
     * @return true when it is the owning organization
     */
    public boolean belongsTo(UUID organization) {
        return organizationId != null && organizationId.equals(organization);
    }
}
