package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Attempt by a student on a {@link PracticalChallengeEntity}.
 *
 * <p>It implements {@link Persistable} for the same reason as
 * {@link PracticalChallengeEntity}: to distinguish "new" from "existing" so
 * that Spring Data JPA calls {@code persist()} on the first
 * {@code save()} of an {@code attemptId} that arrives from the client.
 */
@Entity
@Table(name = "attempts", uniqueConstraints = {
        @UniqueConstraint(name = "uq_attempts_attempt_ordinal",
                columnNames = {"practical_challenge_id", "student_id", "attempt_ordinal"})
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptEntity implements Persistable<String> {

    /** Suppression of the intentional transient-state clears of the cleanup lease. */
    private static final String NULL_ASSIGNMENT = "PMD.NullAssignment";

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Fixed length of a Git commit sha (sha-1, hexadecimal).
     */
    private static final int SHA_LENGTH = 40;

    /** Maximum length of the challenge commit recorded at the start (room for any hash algorithm). */
    private static final int CHALLENGE_SHA_LENGTH = 64;

    /** Maximum length of the answer source marker. */
    private static final int ANSWER_SOURCE_LENGTH = 8;

    /** Maximum length of the normalized feedback language tag. */
    private static final int FEEDBACK_LANGUAGE_LENGTH = 8;

    /** Largo de la columna del modo de clave propia del estudiante. */
    private static final int STUDENT_KEY_MODE_LENGTH = 24;

    /** Maximum length of the freeze mode and head source markers. */
    private static final int FREEZE_MODE_LENGTH = 32;

    /** Maximum length of the AI policy and attempt mode snapshots. */
    private static final int POLICY_LENGTH = 16;

    /** Maximum length of the grading mode sent by the Motor. */
    private static final int GRADING_MODE_LENGTH = 32;

    /** Freeze mode recorded when the deadline job froze the attempt (SES-015). */
    public static final String FREEZE_MODE_AUTO_DEADLINE = "AUTO_DEADLINE";

    /** Time-limit policy of Motor: the attempt closes without a delivery when the time is up. */
    public static final String TIME_LIMIT_CLOSE = "CLOSE";

    /** Time-limit policy of Motor: the current work is delivered when the time is up. */
    public static final String TIME_LIMIT_SUBMIT = "SUBMIT";

    /** Time-limit policy of Motor: the attempt stays open and a later delivery is marked late. */
    public static final String TIME_LIMIT_MARK_LATE = "MARK_LATE";

    /** The time-limit policies Motor may send; any other value is treated as absent. */
    private static final Set<String> TIME_LIMIT_POLICIES =
            Set.of(TIME_LIMIT_CLOSE, TIME_LIMIT_SUBMIT, TIME_LIMIT_MARK_LATE);

    /** Cleanup state: no repository artifact of this attempt was ever created. */
    public static final String CLEANUP_NOT_REQUIRED = "NOT_REQUIRED";

    /** Cleanup state: the owned repository still has to be removed; retried durably. */
    public static final String CLEANUP_PENDING = "PENDING";

    /** Cleanup state: the repository is absent or its delete was proven. */
    public static final String CLEANUP_CONFIRMED = "CONFIRMED";

    /** Cleanup state: terminal preservation of a repository with student work or unproven ownership. */
    public static final String CLEANUP_PRESERVED = "PRESERVED";

    /** Maximum length of the platform legajo snapshot. */
    private static final int LEGAJO_LENGTH = 64;

    /** Maximum length of the immutable readable repository name. */
    private static final int REPOSITORY_NAME_LENGTH = 100;

    /** Maximum length of the provider identity of a repository (owner/name full name). */
    private static final int REPOSITORY_PROVIDER_ID_LENGTH = 255;

    /** Highest attempt ordinal allowed for one student in one challenge. */
    private static final int MAX_ATTEMPT_ORDINAL = 999;

    /** Length of the provisioning status column. */
    private static final int PROVISIONING_STATUS_LENGTH = 16;

    /** Length of a stored programming-language token. */
    private static final int LANGUAGE_LENGTH = 32;

    /** Length of the stored grading-evaluator token. */
    private static final int EVALUATOR_LENGTH = 16;

    /** Length of the provisioning error code column. */
    private static final int ERROR_CODE_LENGTH = 64;

    /** Length of the stored names of the facts that changed in a context conflict. */
    private static final int FIELDS_LENGTH = 255;

    /** Length of the Motor challenge id column. */
    private static final int MOTOR_CHALLENGE_ID_LENGTH = 255;

    /**
     * Digits of an inline quality, up to 100.00.
     */
    private static final int QUALITY_PRECISION = 5;

    /**
     * Decimals of an inline quality.
     */
    private static final int QUALITY_SCALE = 2;

    /**
     * Attempt identifier, provided by the client (not generated here).
     */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    @Getter(AccessLevel.NONE)
    private String id;

    /** Organization copied from the persisted challenge when this attempt is created. */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    /**
     * Marks whether the entity has not been persisted yet, for
     * {@link Persistable} semantics. See the class Javadoc.
     */
    @Transient
    @Getter(AccessLevel.NONE)
    @Builder.Default
    private boolean isNewEntity = true;

    /**
     * Practical challenge on which this attempt was made.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "practical_challenge_id", nullable = false)
    private PracticalChallengeEntity practicalChallenge;

    /** Exact rubric fixed at creation or once for a legacy attempt. */
    @Column(name = "evaluation_profile_id")
    private UUID evaluationProfileId;

    /** LLM rubric captured at insertion; null remains null for existing or unconfigured attempts. */
    @Column(name = "llm_grading_version_id", updatable = false)
    private UUID llmGradingVersionId;

    /**
     * Evaluator fixed when this attempt was inserted. Later authoring or permission
     * changes never reselect it, and legacy rows remain INTERNAL.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "grading_evaluator", nullable = false, updatable = false, length = EVALUATOR_LENGTH,
            columnDefinition = "varchar(16) default 'INTERNAL'")
    @Builder.Default
    private GradingEvaluator gradingEvaluator =
            GradingEvaluator.INTERNAL;

    /**
     * Durable marker of an attempt whose criteria are owned by its original plan version instead of
     * the challenge-wide legacy rubric (V97). The marker is written in the attempt's own insert,
     * because the plan pin references the attempt and a {@code CHECK} cannot read another table.
     * Legacy attempts keep {@code false}, so an LLM attempt without a rubric and without a plan is
     * still rejected by {@code ck_attempt_llm_evaluator_rubric}.
     */
    @ColumnDefault("false")
    @Column(name = "plan_owned", nullable = false, updatable = false)
    private boolean planOwned;

    /**
     * URL of the Git repository containing the code submitted by the
     * student for this attempt. Null for an inline attempt, which has no
     * repository: its answer is stored in this row.
     */
    @Column(name = "repository_url")
    private String repositoryUrl;

    /**
     * Grading configuration pinned when an inline attempt starts. Null for a
     * workspace attempt; its presence is what makes the attempt inline.
     */
    @Column(name = "inline_grading_version_id")
    private UUID inlineGradingVersionId;

    /** VPCR content version fixed when the inline attempt starts. */
    @Column(name = "vpcr_content_version_id", updatable = false)
    private UUID vpcrContentVersionId;

    /**
     * Where the official answer lives. Fixed when the attempt is created: an inline attempt keeps it in this row, a
     * workspace attempt in its repository. Left unset in a builder, it is derived from the pinned grading version.
     */
    @Enumerated(EnumType.STRING)
    @ColumnDefault("'GIT'")
    @Column(name = "answer_source", nullable = false, updatable = false, length = ANSWER_SOURCE_LENGTH)
    private AttemptAnswerSource answerSource;

    /**
     * Answer of an inline attempt, as JSON. Null before the first save.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "answer_json")
    private String answerJson;

    /**
     * Revision of the stored answer: every save increments it, so a save
     * made from a stale copy is detected. Null before the first save.
     */
    @Column(name = "answer_revision")
    private Integer answerRevision;

    /**
     * Instant of the last save of the answer.
     */
    @Column(name = "answer_saved_at")
    private Instant answerSavedAt;

    /**
     * Quality of a graded inline attempt, from 0 to 100.
     */
    @Column(name = "inline_quality", precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal inlineQuality;

    /** GitHub login captured from the student identity lookup at attempt creation. */
    @Column(name = "author_login")
    private String authorLogin;

    /** GitHub email captured from the student identity lookup at attempt creation. */
    @Column(name = "author_email")
    private String authorEmail;

    /** Authoritative platform legajo used in the immutable attempt repository name. */
    @Column(name = "student_legajo", updatable = false, length = LEGAJO_LENGTH)
    private String studentLegajo;

    /**
     * Immutable readable name reserved for the student repository of this
     * attempt. Null on legacy attempts created before readable names.
     */
    @Column(name = "repository_name", updatable = false, length = REPOSITORY_NAME_LENGTH)
    private String repositoryName;

    /**
     * Ordinal of this attempt among the attempts of the same student in the same
     * challenge. It is fixed with the repository name and allows exact replay.
     */
    @Column(name = "attempt_ordinal", updatable = false)
    private Integer attemptOrdinal;

    /**
     * Creation date and time of the attempt.
     */
    @Column(name = "creation_datetime", nullable = false)
    private Instant creationDatetime;

    /**
     * Last commit of the attempt branch. It moves on every save, with the
     * commit sha the provider returns.
     */
    @Column(name = "head_sha", length = SHA_LENGTH)
    private String headSha;

    /**
     * Commit of the delivery, frozen. It is written only on submit and never
     * moves again, so the evaluation always runs the delivered commit.
     */
    @Column(name = "submitted_sha", length = SHA_LENGTH)
    private String submittedSha;

    /**
     * Statement the student was given when the attempt started. Null means "version not recorded"
     * (an attempt that predates the snapshot); it is never filled with the current text.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "statement_at_start", updatable = false)
    private String statementAtStart;

    /** Commit of the challenge when the attempt started; null when it was not recorded or does not apply. */
    @Column(name = "challenge_sha_at_start", updatable = false, length = CHALLENGE_SHA_LENGTH)
    private String challengeShaAtStart;

    /** Requirement text frozen with the delivery; null for attempts that predate the snapshot. */
    @Column(name = "frozen_statement")
    private String frozenStatement;

    /** Programming language frozen with the delivery; null when it was never captured. */
    @Column(name = "frozen_language", length = LANGUAGE_LENGTH)
    private String frozenLanguage;

    /**
     * Submission date and time of the attempt. Null while the attempt is
     * still in progress.
     */
    @Column(name = "submission_datetime")
    private Instant submissionDatetime;

    /**
     * Human feedback language ({@code es}, {@code en} or {@code pt}) captured when the attempt
     * was submitted or closed; {@code null} for legacy attempts.
     */
    @Column(name = "feedback_language", length = FEEDBACK_LANGUAGE_LENGTH)
    private String feedbackLanguage;

    /**
     * Identifier of the LLM conversation associated with the attempt.
     */
    @Column(name = "llm_conversation_id")
    private String llmConversationId;

    /**
     * Immutable permission of the attempt for the tutor and the AI evaluation,
     * captured when the attempt opens. Legacy rows are backfilled as allowed by
     * V65. Persisted new attempts are fail-closed: both production creation
     * paths set the effective request value and the database default is false.
     * The builder keeps the historical in-memory default for non-persisting
     * callers, which never changes a stored row.
     */
    @Column(name = "llm_allowed", nullable = false, updatable = false)
    @Builder.Default
    private boolean llmAllowed = true;

    /**
     * Effective AI policy frozen when the attempt opened ({@code NONE}, {@code SOCRATIC_TUTOR},
     * {@code ASSISTED} or {@code AGENT}, V187). Never updated. A null in-memory value is filled on persist
     * from {@code llm_allowed}; readers go through {@code AiPolicy#fromAttempt}, which also caps it to
     * {@code NONE} when the attempt does not allow the LLM.
     */
    @Column(name = "ai_policy", nullable = false, length = POLICY_LENGTH, updatable = false,
            columnDefinition = "varchar(16) not null default 'NONE'")
    private String aiPolicy;

    /**
     * Mode frozen when the attempt opened: {@code PRACTICE} or {@code ASSESSMENT} (V187). Never updated.
     */
    @Column(name = "attempt_mode", nullable = false, length = POLICY_LENGTH, updatable = false,
            columnDefinition = "varchar(16) not null default 'PRACTICE'")
    private String attemptMode;

    /**
     * Modo de clave propia del estudiante que el curso tenia habilitado al abrir el intento
     * ({@code SYSTEM_ONLY}, {@code STUDENT_THEN_SYSTEM} o {@code STUDENT_ONLY}, V200). Nunca se actualiza.
     */
    @Column(name = "student_key_mode", nullable = false, length = STUDENT_KEY_MODE_LENGTH, updatable = false,
            columnDefinition = "varchar(24) not null default 'SYSTEM_ONLY'")
    @Builder.Default
    private String studentKeyMode = "SYSTEM_ONLY";

    /** Token cap of the socratic tutor level, captured when the attempt opens; null for none. */
    @Column(name = "socratic_tutor_max_tokens", updatable = false)
    private Integer socraticTutorMaxTokens;

    /** Token cap of the assisted level, captured when the attempt opens; null for none. */
    @Column(name = "assisted_max_tokens", updatable = false)
    private Integer assistedMaxTokens;

    /** Token cap of the agent level, captured when the attempt opens; null for none. */
    @Column(name = "agent_max_tokens", updatable = false)
    private Integer agentMaxTokens;

    /** Most student turns the assistant answers, captured when the attempt opens; null for unlimited. */
    @Column(name = "assistant_max_turns", updatable = false)
    private Integer assistantMaxTurns;

    /**
     * Current step of the tutor hint ladder: 1 idea, 2 strategy, 3 pseudocode, 4 skeleton with gaps (V190).
     * Changed only through the repository update that raises it.
     */
    @Column(name = "tutor_hint_step", nullable = false, updatable = false,
            columnDefinition = "integer not null default 1")
    @Builder.Default
    private int tutorHintStep = 1;

    /** Moment the current tutor hint step was reached (V190), or null before the first raise. */
    @Column(name = "tutor_hint_step_since", insertable = false, updatable = false)
    private Instant tutorHintStepSince;

    /**
     * How the Motor grades the attempt ({@code AUTOMATIC}, {@code MANUAL} or {@code MIXED}), taken from the
     * challenge version it pinned when the attempt opened. Null means unknown: the attempt predates the
     * column or the Motor did not send it. Never updated.
     */
    @Column(name = "grading_mode", length = GRADING_MODE_LENGTH, updatable = false)
    private String gradingMode;

    /**
     * Identifier of the student who owns the attempt. It can be null if no
     * identity is available.
     */
    @Column(name = "student_id")
    private String studentId;

    /**
     * Motor challenge id of the pool this attempt was drawn from. The attempt is bound to
     * the variant row it was drawn to; this field keeps the Motor id that was requested.
     * Null when no draw happened (single-row challenge, variant requested by its row id,
     * or a Sokoban challenge). Fixed when the attempt is created.
     */
    @Column(name = "drawn_from_challenge_id", updatable = false, length = MOTOR_CHALLENGE_ID_LENGTH)
    private String drawnFromChallengeId;

    /**
     * Instant of the draw of the variant. Null when no draw happened. Fixed when the attempt is created.
     */
    @Column(name = "drawn_at", updatable = false)
    private Instant drawnAt;

    /**
     * Sorted, comma-separated ids of the variant rows the draw picked from. It records the
     * candidate set at draw time, so the draw can be audited. Null when no draw happened.
     * Fixed when the attempt is created.
     */
    @Column(name = "pool_revision", updatable = false)
    private String poolRevision;

    /**
     * Identifier of the course cohort that owns the attempt context.
     */
    @Column(name = "course_cohort_id", length = ID_LENGTH)
    private String courseCohortId;

    /**
     * Publication revision the Motor named when it opened the attempt, null for a challenge that was never
     * published and for attempts opened before revisions. The provisioning builds the repository from it.
     */
    @Column(name = "requested_publication_id", updatable = false)
    private UUID requestedPublicationId;

    /**
     * Course section (unit or sub-unit) the attempt was opened from, as sent by Motor. Stored per attempt
     * because the same challenge can sit in several courses or sections; null for attempts without one.
     */
    @Column(name = "course_section_id", length = ID_LENGTH)
    private String courseSectionId;

    /**
     * Course id the caller (Motor) resolved on its own side when it
     * requested this attempt. Purely traceability: recorded as-is, never used
     * to resolve the template.
     */
    @Column(name = "requested_course_id", length = ID_LENGTH)
    private String requestedCourseId;

    /**
     * Template commit sha the caller (Motor) resolved on its own side when it
     * requested this attempt. Recorded as-is so it can later be compared
     * against {@link PracticalChallengeEntity#getVersionCommitSha()} to
     * detect drift; GitHub's template generate call cannot pin a ref, so it
     * is never used to resolve the template itself.
     */
    @Column(name = "requested_template_commit_sha", length = SHA_LENGTH)
    private String requestedTemplateCommitSha;

    /**
     * Deadline of the attempt as Motor (T03) sent it when it opened the
     * attempt; null when Motor did not send one. The assessment session reads
     * it through {@code RecordedAttemptDeadlineAdapter}; nothing here moves it.
     */
    @Column(name = "deadline")
    private Instant deadline;

    /**
     * How the attempt was frozen: {@code AUTO_DEADLINE} when the deadline job froze it
     * (SES-015); null for a freeze made by a submit, which is the manual path (CON-208).
     */
    @Column(name = "freeze_mode", length = FREEZE_MODE_LENGTH)
    private String freezeMode;

    /**
     * Where the frozen sha came from when the deadline job froze the attempt: the provider
     * head, the cached {@code head_sha}, or nothing. Null for a freeze made by a submit.
     */
    @Column(name = "freeze_head_source", length = FREEZE_MODE_LENGTH)
    private String freezeHeadSource;

    /**
     * Durable intent to send the frozen delivery to the Sandbox (SES-015, GIT-014). It is set in the
     * same transaction as the freeze, whether made by the deadline job or by a submit, only when there
     * is a commit to evaluate, and cleared once the engine acknowledged the hand-over by storing the
     * attempt's evaluation (the asynchronous path stores it before reaching the Sandbox). The deadline
     * sweep retries every frozen attempt that still carries it, covering the hand-over that threw or
     * was interrupted; the Sandbox hand-off the engine stored but never reached is recovered by the
     * partial correction through the partial-correction sweeper.
     */
    @ColumnDefault("false")
    @Column(name = "dispatch_pending", nullable = false)
    private boolean dispatchPending;

    /**
     * Where the student workspace of the attempt stands. Rows that predate
     * asynchronous provisioning, and every row created with the feature off,
     * are READY; an inline attempt never has a repository but is READY too.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "provisioning_status", nullable = false, length = PROVISIONING_STATUS_LENGTH)
    @Builder.Default
    private ProvisioningStatus provisioningStatus = ProvisioningStatus.READY;

    /** Stable code of the failure that left the provisioning FAILED, or of the last retried one. */
    @Column(name = "provisioning_error_code", length = ERROR_CODE_LENGTH)
    private String provisioningErrorCode;

    /** Bounded names of the facts that changed, stored with the code of a context conflict. */
    @Column(name = "provisioning_error_fields", length = FIELDS_LENGTH)
    private String provisioningErrorFields;

    /** Instant the provisioning state last changed. */
    @Column(name = "provisioning_updated_at")
    private Instant provisioningUpdatedAt;

    /**
     * Number of background attempts claimed since the row was queued. It bounds
     * the automatic retries; a new queued flow would reset it.
     */
    @Column(name = "provisioning_attempts", nullable = false)
    private int provisioningAttempts;

    /**
     * Lease of the attempt working on the row; also the instant before which no
     * other attempt may start, so it expresses the retry backoff.
     */
    @Column(name = "provisioning_claimed_until")
    private Instant provisioningClaimedUntil;

    /**
     * Token of the run that holds the lease. Every state or terminal write of the
     * provisioning requires it to match, so a stale run whose lease expired can
     * never overwrite the work of a live run.
     */
    @Column(name = "provisioning_claim_token", length = ID_LENGTH)
    private String provisioningClaimToken;

    /**
     * Opt-in marker of the activation lifecycle. A legacy attempt never requires
     * activation: its data plane opens at READY exactly as before.
     */
    @ColumnDefault("false")
    @Column(name = "activation_required", nullable = false)
    @Builder.Default
    @SuppressWarnings("PMD.RedundantFieldInitializer")
    private boolean activationRequired = false;

    /** Instant the authoritative activation was applied; null while the attempt is not active. */
    @Column(name = "activated_at")
    private Instant activatedAt;

    /** Immutable identity of the activation applied by the Motor. */
    @Column(name = "activation_key", length = ERROR_CODE_LENGTH)
    private String activationKey;

    /** Authoritative academic start supplied by the Motor at activation. */
    @Column(name = "activation_started_at")
    private Instant activationStartedAt;

    /** Authoritative academic deadline supplied by the Motor at activation. */
    @Column(name = "activation_deadline")
    private Instant activationDeadline;

    /** Session that proved the connected desktop when the activation was applied. */
    @Column(name = "desktop_session_id", length = ID_LENGTH)
    private String desktopSessionId;

    /**
     * What Motor does when the time limit passes ({@code CLOSE}, {@code SUBMIT} or {@code MARK_LATE}), as sent
     * at activation; null when Motor did not send it or sent an unknown value.
     */
    @Column(name = "on_time_limit", length = POLICY_LENGTH)
    private String onTimeLimit;

    /** Until when Motor accepts a late delivery, as sent at activation; null without a late window. */
    @Column(name = "late_until")
    private Instant lateUntil;

    /**
     * Instant this service closes a desktop attempt that accepts a late delivery: the late window of Motor minus a
     * safety margin. Null when the attempt closes at its academic deadline.
     */
    @Column(name = "late_close_at")
    private Instant lateCloseAt;

    /**
     * Wall-clock instant the deadline job made the freeze. The submission instant of a deadline freeze is the
     * close that passed, which can be long before the job ran (after an outage); the dispatch retry window is
     * measured from this one. Null for a submit, whose submission instant is already the wall clock.
     */
    @Column(name = "frozen_recorded_at")
    private Instant frozenRecordedAt;

    /** Absolute availability cap sent at creation, distinct from the academic deadline. */
    @Column(name = "absolute_deadline")
    private Instant absoluteDeadline;

    /** Instant the attempt was technically aborted; null while it may still progress. */
    @Column(name = "technical_aborted_at")
    private Instant technicalAbortedAt;

    /** Stable reason of the technical abort. */
    @Column(name = "technical_abort_reason", length = ERROR_CODE_LENGTH)
    private String technicalAbortReason;

    /** Idempotency identity of the technical abort. */
    @Column(name = "technical_abort_key", length = ERROR_CODE_LENGTH)
    private String technicalAbortKey;

    /** Provider full name (owner/name) of the student repository, stored at READY for cleanup proof. */
    @Column(name = "repository_provider_id", length = REPOSITORY_PROVIDER_ID_LENGTH)
    private String repositoryProviderId;

    /** Exact head the provisioning run generated, checkpointed before the binding for cleanup proof. */
    @Column(name = "repository_generated_head", length = CHALLENGE_SHA_LENGTH)
    private String repositoryGeneratedHead;

    /** Instant the generated head was checkpointed. */
    @Column(name = "repository_generated_at")
    private Instant repositoryGeneratedAt;

    /** Durable cleanup phase of the attempt-owned repository. */
    @ColumnDefault("'NOT_REQUIRED'")
    @Column(name = "cleanup_state", nullable = false, length = PROVISIONING_STATUS_LENGTH)
    @Builder.Default
    private String cleanupState = CLEANUP_NOT_REQUIRED;

    /** Stable reason of a preserved repository or a pending cleanup retry. */
    @Column(name = "cleanup_reason", length = ERROR_CODE_LENGTH)
    private String cleanupReason;

    /** Earliest instant the cleanup may run; protects an in-flight provisioning run. */
    @Column(name = "cleanup_not_before")
    private Instant cleanupNotBefore;

    /** Cleanup runs already attempted, used for the capped backoff. */
    @ColumnDefault("0")
    @Column(name = "cleanup_attempts", nullable = false)
    @Builder.Default
    @SuppressWarnings("PMD.RedundantFieldInitializer")
    private int cleanupAttempts = 0;

    /** Lease of the cleanup run that currently owns the row. */
    @Column(name = "cleanup_claimed_until")
    private Instant cleanupClaimedUntil;

    /** Token that fences the writes of the cleanup run holding the lease. */
    @Column(name = "cleanup_claim_token", length = ID_LENGTH)
    private String cleanupClaimToken;

    /**
     * Tells whether the student workspace exists and the row points at it. A row
     * without an explicit status, like an in-memory instance built by a test or a
     * legacy row, counts as READY.
     * @return {@code true} unless the provisioning is being created or failed
     */
    public boolean isWorkspaceReady() {
        return provisioningStatus == null || provisioningStatus == ProvisioningStatus.READY;
    }

    /**
     * Records the outcome of a successful provisioning: the student repository,
     * its head commit and READY. It runs inside the transaction that also writes
     * the immutable template binding, so a READY row is always bound.
     * @param providerUrl the provider URL of the generated student repository
     * @param headCommitSha the head commit of the generated student repository
     * @param now the instant of the transition
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void completeProvisioning(String providerUrl, String headCommitSha, Instant now) {
        completeProvisioning(providerUrl, headCommitSha, null, now);
    }

    /**
     * Records the outcome of a successful provisioning, including the provider
     * identifier used later as cleanup proof.
     * @param providerUrl the provider URL of the generated student repository
     * @param headCommitSha the head commit of the generated student repository
     * @param providerRepositoryId the provider identifier of the repository, may be null
     * @param now the instant of the transition
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void completeProvisioning(String providerUrl, String headCommitSha, String providerRepositoryId,
            Instant now) {
        this.repositoryUrl = providerUrl;
        this.headSha = headCommitSha;
        this.repositoryProviderId = providerRepositoryId;
        this.provisioningStatus = ProvisioningStatus.READY;
        this.provisioningErrorCode = null;
        this.provisioningErrorFields = null;
        this.provisioningClaimedUntil = null;
        this.provisioningClaimToken = null;
        this.provisioningUpdatedAt = now;
    }

    /**
     * Tells whether the attempt opted into the activation lifecycle.
     * @return true when activation is required before the data plane opens
     */
    public boolean requiresActivation() {
        return activationRequired;
    }

    /**
     * Tells whether the authoritative activation was already applied.
     * @return true once activated_at was recorded
     */
    public boolean isActivated() {
        return activatedAt != null;
    }

    /**
     * Tells whether the attempt opted into the activation lifecycle and the Motor has
     * not activated it yet: its academic clock is not running, so the student cannot
     * read or change it. An attempt that never opted in never waits.
     * @return true while an opted-in attempt is pending its activation
     */
    public boolean awaitsActivation() {
        return activationRequired && activatedAt == null;
    }

    /**
     * Tells whether the attempt was technically aborted.
     * @return true once the terminal technical abort was recorded
     */
    public boolean isTechnicallyAborted() {
        return technicalAbortedAt != null;
    }

    /**
     * Applies the authoritative activation exactly once. The academic start and
     * deadline are those of the Motor; this row never moves them later.
     * @param key immutable activation identity of the Motor
     * @param startedAt authoritative academic start
     * @param appliedAt server instant the activation was applied
     * @param academicDeadline authoritative academic deadline, null when unlimited
     * @param sessionId session that proved the connected desktop, null for inline
     * @throws IllegalStateException when the attempt is aborted or already activated
     */
    public void applyActivation(String key, Instant startedAt, Instant appliedAt, Instant academicDeadline,
            String sessionId) {
        if (technicalAbortedAt != null) {
            throw new IllegalStateException("A technically aborted attempt cannot activate");
        }
        if (activatedAt != null) {
            throw new IllegalStateException("The attempt is already activated");
        }
        if (key == null || key.isBlank() || startedAt == null || appliedAt == null) {
            throw new IllegalArgumentException("The activation identity and start are required");
        }
        this.activationKey = key;
        this.activationStartedAt = startedAt;
        this.activatedAt = appliedAt;
        this.activationDeadline = academicDeadline;
        this.desktopSessionId = sessionId;
        this.deadline = academicDeadline;
        this.activationRequired = true;
    }

    /**
     * Records the time-limit policy Motor sent at activation and derives the late close of a desktop attempt.
     * It is called after {@link #applyActivation}, once the academic deadline is set. An unknown policy is
     * stored as absent, so the attempt closes at its deadline as before.
     * @param policy {@code CLOSE}, {@code SUBMIT} or {@code MARK_LATE}; anything else counts as absent
     * @param lateUntilInstant until when Motor accepts a late delivery, null without a late window
     * @param lateCloseMargin how long before {@code lateUntilInstant} this service closes the attempt
     */
    public void recordTimeLimitPolicy(String policy, Instant lateUntilInstant, Duration lateCloseMargin) {
        recordTimeLimitPolicy(policy, lateUntilInstant, lateCloseMargin, null);
    }

    /**
     * Records the time-limit policy like {@link #recordTimeLimitPolicy(String, Instant, Duration)}, never
     * granting more than {@code maxLateWindow} after the academic deadline.
     * @param policy {@code CLOSE}, {@code SUBMIT} or {@code MARK_LATE}; anything else counts as absent
     * @param lateUntilInstant until when Motor accepts a late delivery, null without a late window
     * @param lateCloseMargin how long before {@code lateUntilInstant} this service closes the attempt
     * @param maxLateWindow the longest late window granted after the deadline, null for no cap
     */
    public void recordTimeLimitPolicy(String policy, Instant lateUntilInstant, Duration lateCloseMargin,
            Duration maxLateWindow) {
        this.onTimeLimit = knownTimeLimitPolicy(policy);
        this.lateUntil = lateUntilInstant;
        this.lateCloseAt = lateCloseAtFor(this, deadline, onTimeLimit, lateUntilInstant, lateCloseMargin,
                maxLateWindow);
    }

    /**
     * Gives the late close an attempt would get with a policy, before or after it is persisted: only a desktop
     * attempt with {@code MARK_LATE}, an academic deadline and a late window longer than the margin has one.
     * @param attempt the attempt, to tell a desktop attempt from a browser or SQL one
     * @param academicDeadline the academic deadline, null when the attempt is unlimited
     * @param policy the time-limit policy sent by Motor
     * @param lateUntilInstant until when Motor accepts a late delivery
     * @param lateCloseMargin how long before {@code lateUntilInstant} the attempt closes
     * @return the late close, or null when the attempt closes at its academic deadline
     */
    public static Instant lateCloseAtFor(AttemptEntity attempt, Instant academicDeadline, String policy,
            Instant lateUntilInstant, Duration lateCloseMargin) {
        return lateCloseAtFor(attempt, academicDeadline, policy, lateUntilInstant, lateCloseMargin, null);
    }

    /**
     * Gives the late close like {@link #lateCloseAtFor(AttemptEntity, Instant, String, Instant, Duration)},
     * capped at {@code maxLateWindow} after the academic deadline so a long abandonment setting in Motor never
     * grants days of access on its own.
     * @param attempt the attempt, to tell a desktop attempt from a browser or SQL one
     * @param academicDeadline the academic deadline, null when the attempt is unlimited
     * @param policy the time-limit policy sent by Motor
     * @param lateUntilInstant until when Motor accepts a late delivery
     * @param lateCloseMargin how long before {@code lateUntilInstant} the attempt closes
     * @param maxLateWindow the longest late window granted after the deadline, null for no cap
     * @return the late close, or null when the attempt closes at its academic deadline
     */
    public static Instant lateCloseAtFor(AttemptEntity attempt, Instant academicDeadline, String policy,
            Instant lateUntilInstant, Duration lateCloseMargin, Duration maxLateWindow) {
        if (!TIME_LIMIT_MARK_LATE.equals(knownTimeLimitPolicy(policy)) || academicDeadline == null
                || lateUntilInstant == null || attempt.solvedInBrowser() || attempt.answersInGitWithPinnedKey()) {
            return null;
        }
        Instant close = lateUntilInstant.minus(lateCloseMargin);
        if (maxLateWindow != null && close.isAfter(academicDeadline.plus(maxLateWindow))) {
            close = academicDeadline.plus(maxLateWindow);
        }
        return close.isAfter(academicDeadline) ? close : null;
    }

    /**
     * Normalizes a time-limit policy sent by Motor.
     * @param policy the received value
     * @return the policy when it is a known one, null otherwise
     */
    public static String knownTimeLimitPolicy(String policy) {
        return policy != null && TIME_LIMIT_POLICIES.contains(policy) ? policy : null;
    }

    /**
     * Tells whether the attempt stays open past its academic deadline for a late delivery.
     * @return true when the attempt has a late close
     */
    public boolean acceptsLateDelivery() {
        return lateCloseAt != null;
    }

    /**
     * Tells whether the attempt closes without a delivery when its time is up ({@code CLOSE} policy).
     * @return true for the {@code CLOSE} policy
     */
    public boolean closesWithoutDeliveryAtLimit() {
        return TIME_LIMIT_CLOSE.equals(onTimeLimit);
    }

    /**
     * Tells whether the deadline job closed this attempt without a delivery because its policy is
     * {@code CLOSE}: Motor must not see it as finalized, or it would take it for an on-time delivery.
     * @return true for a {@code CLOSE} attempt frozen by the deadline job without a commit
     */
    public boolean isClosedWithoutDeliveryByPolicy() {
        return closesWithoutDeliveryAtLimit() && isFrozenByDeadline() && submittedSha == null;
    }

    /**
     * Gives the instant the attempt stops accepting work: its late close when it accepts a late delivery,
     * otherwise its academic deadline.
     * @return the effective close, or null when the attempt is unlimited
     */
    public Instant effectiveCloseAt() {
        return lateCloseAt != null ? lateCloseAt : deadline;
    }

    /**
     * Records a terminal technical abort exactly once. It keeps the stored
     * provisioning failure code when the provider already gave one.
     * @param key idempotency identity of the abort
     * @param reason stable technical reason
     * @param now instant of the abort
     * @param failureCode code to store when the row has none
     * @throws IllegalStateException when the attempt is already activated
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void recordTechnicalAbort(String key, String reason, Instant now, String failureCode) {
        if (activatedAt != null) {
            throw new IllegalStateException("An activated attempt cannot be technically aborted");
        }
        if (technicalAbortedAt != null) {
            throw new IllegalStateException("The attempt is already technically aborted");
        }
        if (key == null || key.isBlank() || reason == null || reason.isBlank() || now == null) {
            throw new IllegalArgumentException("The abort identity and reason are required");
        }
        this.technicalAbortKey = key;
        this.technicalAbortReason = reason;
        this.technicalAbortedAt = now;
        this.provisioningStatus = ProvisioningStatus.FAILED;
        if (this.provisioningErrorCode == null || this.provisioningErrorCode.isBlank()) {
            this.provisioningErrorCode = failureCode;
        }
        this.provisioningErrorFields = null;
        this.provisioningClaimedUntil = null;
        this.provisioningClaimToken = null;
        this.provisioningUpdatedAt = now;
    }

    /**
     * Enqueues the durable cleanup of the attempt-owned repository.
     * @param notBefore earliest instant a cleanup run may probe the provider
     * @param reason initial reason shown while the cleanup is pending, may be null
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void enqueueCleanup(Instant notBefore, String reason) {
        if (this.repositoryName == null && this.repositoryUrl == null) {
            this.cleanupState = CLEANUP_NOT_REQUIRED;
            return;
        }
        this.cleanupState = CLEANUP_PENDING;
        this.cleanupReason = reason;
        this.cleanupNotBefore = notBefore;
        this.cleanupAttempts = 0;
        this.cleanupClaimedUntil = null;
        this.cleanupClaimToken = null;
    }

    /**
     * Checkpoints the exact head the provisioning run generated, once. It is the
     * proof a late unbound repository is deleted against; a repeated run cannot
     * replace it.
     * @param providerRepositoryId provider identifier observed, may be null
     * @param generatedHeadSha exact generated head
     * @param now checkpoint instant
     */
    public void recordGeneratedRepository(String providerRepositoryId, String generatedHeadSha, Instant now) {
        if (this.repositoryGeneratedHead != null || generatedHeadSha == null || generatedHeadSha.isBlank()) {
            return;
        }
        if (this.repositoryProviderId == null || this.repositoryProviderId.isBlank()) {
            this.repositoryProviderId = providerRepositoryId;
        }
        this.repositoryGeneratedHead = generatedHeadSha;
        this.repositoryGeneratedAt = now;
    }

    /**
     * Marks the cleanup as terminally preserved, never to be retried automatically.
     * @param reason stable preservation reason
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void preserveCleanup(String reason) {
        this.cleanupState = CLEANUP_PRESERVED;
        this.cleanupReason = reason;
        this.cleanupClaimedUntil = null;
        this.cleanupClaimToken = null;
    }

    /**
     * Marks the cleanup as confirmed and releases its lease.
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void confirmCleanup() {
        this.cleanupState = CLEANUP_CONFIRMED;
        this.cleanupReason = null;
        this.cleanupClaimedUntil = null;
        this.cleanupClaimToken = null;
    }

    /**
     * Reschedules a failed cleanup with a capped backoff.
     * @param nextAttempt earliest instant of the next run
     * @param reason stable pending reason
     */
    @SuppressWarnings(NULL_ASSIGNMENT)
    public void rescheduleCleanup(Instant nextAttempt, String reason) {
        this.cleanupState = CLEANUP_PENDING;
        this.cleanupReason = reason;
        this.cleanupNotBefore = nextAttempt;
        this.cleanupClaimedUntil = null;
        this.cleanupClaimToken = null;
    }

    /**
     * Pins the rubric once, refusing later substitutions.
     * @param profileId the rubric to pin
     */
    public void pinEvaluationProfile(UUID profileId) {
        java.util.Objects.requireNonNull(profileId, "The evaluation profile is required");
        if (evaluationProfileId != null && !evaluationProfileId.equals(profileId)) {
            throw new IllegalStateException("The attempt evaluation profile is immutable");
        }
        this.evaluationProfileId = profileId;
    }

    /**
     * Returns the attempt identifier.
     * @return the attempt id
     */
    @Override
    public String getId() {
        return id;
    }

    /**
     * Indicates whether the entity has not been persisted yet.
     * @return {@code true} if it is new
     */
    @Override
    public boolean isNew() {
        return isNewEntity;
    }

    /**
     * Marks the entity as existing after persisting or loading it.
     */
    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNewEntity = false;
    }

    /**
     * Records the readable repository name and its ordinal exactly once, before
     * the row is inserted.
     * @param name the reserved repository name
     * @param ordinal the attempt ordinal among the student's attempts
     * @throws IllegalStateException when the name was already fixed
     * @throws IllegalArgumentException when the name or ordinal is invalid
     */
    public void recordRepositoryName(String name, int ordinal) {
        if (this.repositoryName != null || this.attemptOrdinal != null) {
            throw new IllegalStateException("The attempt repository name is immutable");
        }
        if (name == null || name.isBlank()
                || name.length() > REPOSITORY_NAME_LENGTH
                || ordinal < 1 || ordinal > MAX_ATTEMPT_ORDINAL) {
            throw new IllegalArgumentException("The attempt repository name is invalid");
        }
        this.repositoryName = name;
        this.attemptOrdinal = ordinal;
    }

    /**
     * Records the new head of the attempt branch after a save. The head is a
     * moving reference: every save replaces the previous sha.
     * @param commitSha the sha of the commit the save produced
     */
    public void recordNewHead(String commitSha) {
        this.headSha = commitSha;
    }

    /**
     * Records the frozen commit of the delivery and the submission instant.
     * The submission is immutable, so an attempt that was already frozen
     * refuses to overwrite it, regardless of which pathway froze it first.
     * @param commitSha the sha of the commit that was delivered, may be null
     * @throws IllegalStateException when the submission was already recorded
     */
    public void recordSubmission(String commitSha) {
        if (this.submissionDatetime != null) {
            throw new IllegalStateException("The submission of an attempt is immutable");
        }
        this.submittedSha = commitSha;
        this.submissionDatetime = Instant.now();
    }

    /**
     * Records the normalized feedback language ({@code es}, {@code en} or {@code pt}) captured at submit/close.
     * The first captured value is kept: a later freeze path never overwrites it, so the language the student
     * submitted with stays the language of the whole evaluation.
     * @param language normalized supported language code
     */
    public void recordFeedbackLanguage(String language) {
        if (!"es".equals(language) && !"en".equals(language) && !"pt".equals(language)) {
            throw new IllegalArgumentException("Unsupported feedback language: " + language);
        }
        if (this.feedbackLanguage == null) {
            this.feedbackLanguage = language;
        }
    }

    /**
     * Freezes the requirement text and language the delivery will be graded against.
     * Later authoring edits never change them, and legacy attempts keep null. A challenge
     * without a statement freezes an empty text: the language is what the grading plan and
     * the inference compare, so an absent statement must not leave the language unknown.
     * @param statement requirement text as it was when the attempt froze, blank when the
     *        challenge has no statement
     * @param language programming language of the challenge
     */
    public void freezeRequirements(String statement, String language) {
        if (this.submissionDatetime != null) {
            throw new IllegalStateException("The requirements of a frozen attempt are immutable");
        }
        if (language == null || language.isBlank()) {
            throw new IllegalArgumentException("Frozen language is required");
        }
        this.frozenStatement = statement == null ? "" : statement;
        this.frozenLanguage = language;
    }

    /**
     * Records the freeze made by the deadline job (SES-015). Like {@link #recordSubmission} it is
     * immutable once made, and it leaves the same submission marker, so every consumer of the
     * submission sees a frozen attempt; the extra markers tell it apart from a submit.
     * @param commitSha the sha of the frozen head, null when the attempt is closed without one
     * @param headSource where the sha came from, for the audit trail
     * @param frozenAt the instant the job froze the attempt
     * @throws IllegalStateException when the attempt was already frozen
     */
    public void recordDeadlineFreeze(String commitSha, String headSource, Instant frozenAt) {
        if (this.submissionDatetime != null) {
            throw new IllegalStateException("The submission of an attempt is immutable");
        }
        this.submittedSha = commitSha;
        this.submissionDatetime = frozenAt;
        this.freezeMode = FREEZE_MODE_AUTO_DEADLINE;
        this.freezeHeadSource = headSource;
        this.dispatchPending = commitSha != null;
    }

    /**
     * Records the wall-clock instant the deadline job froze the attempt.
     * @param recordedAt the instant the freeze was made
     */
    public void recordFrozenAt(Instant recordedAt) {
        this.frozenRecordedAt = recordedAt;
    }

    /**
     * Leaves the durable intent to send the frozen delivery to the Sandbox, the same one the deadline
     * freeze leaves. It is called by the freeze made by a submit, in its own transaction, so a hand-over
     * that fails or is interrupted is retried by the sweep. It only applies when the attempt has a
     * delivery commit.
     */
    public void recordDispatchIntent() {
        this.dispatchPending = this.submittedSha != null;
    }

    /**
     * Drops the intent to send the frozen delivery to the Sandbox. An SQL attempt answered in Git is corrected
     * from the snapshot of its answer, not by running its repository, so it has nothing to hand over.
     */
    public void clearDispatchIntent() {
        this.dispatchPending = false;
    }

    /**
     * Tells whether the deadline job, and not a submit, froze this attempt.
     * @return true for a freeze made by the deadline job
     */
    public boolean isFrozenByDeadline() {
        return FREEZE_MODE_AUTO_DEADLINE.equals(freezeMode);
    }

    /**
     * Associates the tutor conversation session identifier to this attempt.
     * @param conversationId the tutor conversation identifier
     * @throws IllegalStateException when the attempt is already submitted
     *         or has a different session
     * @throws IllegalArgumentException when the conversationId is null or blank
     */
    public void recordTutorSession(String conversationId) {
        if (this.submissionDatetime != null) {
            throw new IllegalStateException("Cannot associate a tutor session to a submitted attempt");
        }
        if (conversationId == null || conversationId.isBlank()) {
            throw new IllegalArgumentException("The conversation id cannot be blank");
        }
        if (this.llmConversationId != null && !this.llmConversationId.equals(conversationId)) {
            throw new IllegalStateException("The tutor session of an attempt is already established");
        }
        this.llmConversationId = conversationId;
    }

    /**
     * Fills the answer source of a row that did not choose one, and the AI snapshot of a row that was built
     * without it: the policy derives from {@code llm_allowed} (today's behaviour) and the mode is practice.
     */
    @PrePersist
    void resolveAnswerSource() {
        this.answerSource = getAnswerSource();
        if (aiPolicy == null) {
            this.aiPolicy = llmAllowed ? "SOCRATIC_TUTOR" : "NONE";
        }
        if (attemptMode == null) {
            this.attemptMode = "PRACTICE";
        }
        if (studentKeyMode == null) {
            this.studentKeyMode = "SYSTEM_ONLY";
        }
    }

    /**
     * Tells where the official answer lives.
     * @return the stored source, or the one the pinned grading version implies when none was chosen
     */
    public AttemptAnswerSource getAnswerSource() {
        if (answerSource != null) {
            return answerSource;
        }
        return inlineGradingVersionId == null ? AttemptAnswerSource.GIT : AttemptAnswerSource.INLINE;
    }

    /**
     * Tells whether the attempt is corrected against a grading version pinned at its creation (the answer key).
     * @return true when a grading version is pinned, whatever the source of the answer
     */
    public boolean pinsAnswerKey() {
        return inlineGradingVersionId != null;
    }

    /**
     * Returns the challenge identifier Motor and the Engine know for this attempt,
     * which may differ from the id of the variant row it was made on.
     * @return the Motor challenge id of the attempt's practical challenge
     */
    public String motorChallengeId() {
        return practicalChallenge.motorChallengeId();
    }

    /**
     * Tells whether the answer is stored in this row, edited and submitted through the inline endpoints.
     * @return true for an inline attempt solved in the browser
     */
    public boolean answersInDatabase() {
        return pinsAnswerKey() && getAnswerSource() == AttemptAnswerSource.INLINE;
    }

    /**
     * Tells whether the attempt is solved in the browser, without a student repository: an inline
     * attempt answered in this row or a virtual peer code review pinned to its content version.
     * @return true for an attempt that never needs the desktop app
     */
    public boolean solvedInBrowser() {
        return answersInDatabase() || vpcrContentVersionId != null;
    }

    /**
     * Tells whether the answer is a file of the student repository that is corrected against a pinned key.
     * @return true for an attempt whose official answer is Git and that pins an answer key
     */
    public boolean answersInGitWithPinnedKey() {
        return pinsAnswerKey() && getAnswerSource() == AttemptAnswerSource.GIT;
    }

    /**
     * Returns the revision of the stored answer.
     * @return the revision, 0 before the first save
     */
    public int currentAnswerRevision() {
        return answerRevision == null ? 0 : answerRevision;
    }

    /**
     * Stores a new answer of an inline attempt and increments its revision.
     * @param json the answer, as JSON
     * @param savedAt the instant of the save
     * @throws IllegalStateException when the attempt is already frozen
     */
    public void saveAnswer(String json, Instant savedAt) {
        if (this.submissionDatetime != null) {
            throw new IllegalStateException("Cannot save the answer of a frozen attempt");
        }
        this.answerJson = json;
        this.answerRevision = currentAnswerRevision() + 1;
        this.answerSavedAt = savedAt;
    }

    /**
     * Records the quality of a graded inline attempt.
     * @param quality the quality, from 0 to 100
     */
    public void recordInlineQuality(BigDecimal quality) {
        this.inlineQuality = quality;
    }

    /**
     * Derives the lifecycle status of the attempt from its submission
     * marker. {@link AttemptStatus#EXECUTED} is never returned yet: nothing
     * records the sandbox result on this entity so far.
     * @return the current status of the attempt
     */
    public AttemptStatus getStatus() {
        return submissionDatetime == null ? AttemptStatus.IN_PROGRESS : AttemptStatus.SUBMITTED;
    }

    /**
     * Captures configuration on a new row only, never at submission or provisioning completion.
     * @param versionId exact version selected under the owning challenge lock
     */
    public void pinLlmGradingVersion(UUID versionId) {
        java.util.Objects.requireNonNull(versionId, "The LLM grading version is required");
        if (!isNewEntity || llmGradingVersionId != null && !llmGradingVersionId.equals(versionId)) {
            throw new IllegalStateException("The attempt LLM grading version is fixed at creation");
        }
        this.llmGradingVersionId = versionId;
    }

    /**
     * Fixes the evaluator of a new attempt exactly once, before provisioning is dispatched.
     * @param evaluator evaluator configured on the challenge at insertion time
     */
    public void pinGradingEvaluator(GradingEvaluator evaluator) {
        java.util.Objects.requireNonNull(evaluator, "The attempt grading evaluator is required");
        if (!isNewEntity) {
            throw new IllegalStateException("The attempt grading evaluator is fixed at creation");
        }
        if (evaluator == GradingEvaluator.LLM && llmGradingVersionId == null) {
            throw new IllegalStateException("LLM grading requires a pinned rubric");
        }
        this.gradingEvaluator = evaluator;
    }

    /**
     * Fixes a plan-owned attempt to the model evaluator without the legacy rubric selection.
     *
     * <p>The active canonical plan owns the rubric content of each of its criteria through its own
     * immutable projections, so there is no single attempt-wide prompt to pin: the plan pin written
     * in the same transaction is the content owner of every model operation. The durable
     * {@code plan_owned} marker also travels in this row's insert, so the catalog invariant
     * ({@code ck_attempt_llm_evaluator_rubric}) can accept the model evaluator without the legacy
     * rubric while still rejecting a legacy LLM attempt that has neither.
     * @param evaluator evaluator the pinned plan requires
     */
    public void pinPlanGradingEvaluator(GradingEvaluator evaluator) {
        java.util.Objects.requireNonNull(evaluator, "The attempt grading evaluator is required");
        if (!isNewEntity) {
            throw new IllegalStateException("The attempt grading evaluator is fixed at creation");
        }
        if (evaluator != GradingEvaluator.LLM) {
            throw new IllegalStateException("A plan-owned attempt is graded by the model criteria of its plan");
        }
        if (llmGradingVersionId != null) {
            throw new IllegalStateException("A plan-owned attempt never pins the legacy rubric selection");
        }
        this.planOwned = true;
        this.gradingEvaluator = evaluator;
    }
}
