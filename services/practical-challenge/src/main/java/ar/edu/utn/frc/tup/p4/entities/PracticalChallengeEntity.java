package ar.edu.utn.frc.tup.p4.entities;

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
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Practical challenge created by a teacher: the statement, and a
 * reference (repo + commit) to the base code and test cases, which no
 * longer live in the database but in an external Git repository.
 * Implements {@link Persistable} to force {@code persist()} on the first
 * {@code save()} of a client-supplied {@code challengeId}.
 */
@Entity
@Table(name = "practical_challenges")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class PracticalChallengeEntity implements Persistable<String> {

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Longest name a pool variant may have, as the migration declares the column.
     */
    private static final int VARIANT_NAME_LENGTH = 60;

    /**
     * Length of a full Git commit sha.
     */
    private static final int SHA_LENGTH = 40;

    /**
     * Length of a SHA-256 identity hash.
     */
    private static final int SOURCE_HASH_LENGTH = 64;

    /**
     * Maximum length of the immutable readable repository slug.
     */
    private static final int REPOSITORY_SLUG_LENGTH = 75;

    /**
     * Length of the provisioning status column.
     */
    private static final int PROVISIONING_STATUS_LENGTH = 16;

    /** Length of the stored grading-evaluator token. */
    private static final int EVALUATOR_LENGTH = 16;

    /**
     * Length of the provisioning error code column.
     */
    private static final int ERROR_CODE_LENGTH = 64;

    /** Length of the creation request fingerprint, a SHA-256 hex digest. */
    private static final int CREATION_REQUEST_HASH_LENGTH = 64;

    /** Length of the stored execution-function token. */
    private static final int EXECUTION_FUNCTION_LENGTH = 16;

    /** Length of the user identifier that removes a variant. */
    private static final int REMOVED_BY_LENGTH = 255;

    /**
     * Longest stack id the migration declares.
     */
    private static final int STACK_ID_LENGTH = 64;

    /**
     * Challenge identifier, provided by the Engine (not generated here).
     */
    @Id
    @Column(name = "practical_challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    @Getter(AccessLevel.NONE)
    private String id;

    /** Organization assigned from the trusted gateway identity at creation. */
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
     * Identifier of the challenge on the Engine's side. It matches
     * {@link #id} today, but is modeled as a separate column because the
     * diagram distinguishes them explicitly.
     */
    @Column(name = "challenge_id")
    private String challengeId;

    /**
     * Evaluation type/profile configured for this challenge.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "challenge_type_id", nullable = false)
    private ChallengeTypeEntity challengeType;

    /**
     * Challenge statement as written by the teacher. Mapped as a long
     * varchar so the column is text, never a PostgreSQL large object: a
     * large object cannot be read outside a transaction and the read
     * paths run in autocommit.
     */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String statement;

    /**
     * URL of the Git repository containing the challenge's own authored
     * template: the statement's starter code and test cases. It is the
     * template the student repository of an attempt is generated from. The
     * base scaffolding this template was generated from is decided by the
     * template columns of {@link ChallengeTypeEntity}, which are shared by
     * every challenge of the same (type, language) pair.
     */
    @Column(name = "repository_url", nullable = false)
    private String repositoryUrl;

    /**
     * Readable slug reserved for the repositories generated from this
     * challenge. It is stored before any provider effect so a collision retry
     * never renames a repository that already exists.
     */
    @Column(name = "repository_slug", length = REPOSITORY_SLUG_LENGTH)
    private String repositorySlug;

    /**
     * Commit of the repository that fixes the current version of the
     * challenge's own template. It is updated after every template sync, so
     * it points at the last authored version. Null only while the template
     * repository is still being provisioned; a READY row always carries it.
     */
    @Column(name = "version_commit_sha")
    private String versionCommitSha;

    /**
     * Commit of the test branch of the template that fixes the tests the sandbox
     * runs for this challenge. It is pinned after every template save, so the
     * evaluation never reads the tests from the head of a branch that may move.
     * Null on challenges whose template was never saved since this column exists.
     */
    @Column(name = "tests_version_commit_sha", length = SHA_LENGTH)
    private String testsVersionCommitSha;

    /** Main-branch version certified by provider readback to exclude protected paths. */
    @Column(name = "sanitized_template_commit_sha", length = SHA_LENGTH)
    private String sanitizedTemplateCommitSha;

    /** Identity hash of the refactorable starter, used to reuse a baseline across statement-only commits. */
    @Column(name = "refactoring_source_hash", length = SOURCE_HASH_LENGTH)
    private String refactoringSourceHash;

    /**
     * Identifier of the course the challenge belongs to. It drives the Git
     * configuration (organization, provider) used to provision workspaces.
     */
    @Column(name = "course_id", length = ID_LENGTH)
    private String courseId;

    /**
     * Identifier of the course cohort the challenge belongs to. It is the reference
     * of the assessment environment (U20): the Git configuration (organization,
     * provider) is resolved per cohort. Null on rows created before the contract, so
     * resolution falls back to {@link #courseId}.
     */
    @Column(name = "course_cohort_id", length = ID_LENGTH)
    private String courseCohortId;

    /**
     * Whether this is the IDE tutorial: the desktop opens its wizard mode. It is only an interface signal;
     * the engine (Motor) is the one that guarantees the tutorial never grants rewards.
     */
    @Column(name = "ide_tutorial", nullable = false, updatable = false, columnDefinition = "boolean default false")
    private boolean ideTutorial;

    /**
     * Version of the execution composition the challenge was published with, set once at creation.
     * Null for every row created before the column: that is the legacy composition, with no
     * explicit execution function. Version 1 fixes only the meaning of {@link #executionFunction};
     * the layout derived from the language and the frontend stays in source-controlled definitions.
     */
    @Column(name = "composition_version")
    private Integer compositionVersion;

    /**
     * What a standalone JavaScript challenge executes as, set once at creation. Null when it was
     * never declared, which is the legacy state of every row created before the column.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "execution_function", length = EXECUTION_FUNCTION_LENGTH)
    private ar.edu.utn.frc.tup.p4.enums.ExecutionFunction executionFunction;

    /**
     * Application persistence of the challenge, set once at creation. Null means none, which is the
     * state of every row created before the column.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "persistence_kind", length = EXECUTION_FUNCTION_LENGTH)
    private ar.edu.utn.frc.tup.p4.enums.PersistenceKind persistenceKind;

    /**
     * Web stack of the stack contract the challenge was created with, set once at creation. Null means the
     * challenge named no stack and keeps the base template its challenge type and the deployment select. The
     * choice belongs to this row: the type row is shared by every challenge of its (type, language, frontend)
     * pair, so recording it there would decide for the others.
     */
    @Column(name = "stack_id", length = STACK_ID_LENGTH)
    private String stackId;

    /**
     * SHA-256 fingerprint (hex) of the creation request that inserted the row, set once at creation. Null for rows
     * that predate it and for rows created from a Motor hand-off without challenge data; a replay of those is
     * answered as before.
     */
    @Column(name = "creation_request_hash", length = CREATION_REQUEST_HASH_LENGTH)
    private String creationRequestHash;

    /**
     * Whether the provisioning laid the project of a challenge created with a web stack under the root of its
     * backend component ({@code components/api}) instead of the repository root. The exchange reads it to give the
     * toolchain the folder the project really lives in: a challenge provisioned before that move keeps the project
     * at the workdir the deployment configures, and this flag is what tells the two apart, because the pairing
     * reads no repository tree.
     */
    @Column(name = "components_layout", nullable = false, columnDefinition = "boolean default false")
    private boolean componentsLayout;

    /**
     * Identifier of the teacher who created the challenge. Can be null if
     * no identity is available.
     */
    @Column(name = "user_creator_id")
    private String userCreatorId;

    /**
     * Name the teacher gave the row when adding it as a pool variant. Null for the base and for a variant
     * added without a name.
     */
    @Column(name = "variant_name", length = VARIANT_NAME_LENGTH)
    private String variantName;

    /**
     * Date and time the challenge was created.
     */
    @Column(name = "creation_datetime", nullable = false)
    private Instant creationDatetime;

    /**
     * Version number of the challenge.
     */
    @Column(nullable = false)
    private int version;

    /**
     * Name of the evaluation profile (the rubric) the attempts of this challenge
     * are scored with. Retained for legacy resolution only; new selections use
     * evaluationProfileId. Null on legacy rows means the default profile.
     */
    @Column(name = "evaluation_profile_name")
    private String evaluationProfileName;

    /** Exact rubric selected in authoring; null only for legacy challenges. */
    @Column(name = "evaluation_profile_id")
    private UUID evaluationProfileId;

    /** Assistant token limit of the socratic tutor level; null for none. */
    @Column(name = "socratic_tutor_max_tokens")
    private Integer socraticTutorMaxTokens;

    /** Assistant token limit of the assisted level; null for none. */
    @Column(name = "assisted_max_tokens")
    private Integer assistedMaxTokens;

    /** Assistant token limit of the agent level; null for none. */
    @Column(name = "agent_max_tokens")
    private Integer agentMaxTokens;

    /** When the assistant limits were last replaced. */
    @Column(name = "assistant_token_caps_updated_at")
    private Instant assistantTokenCapsUpdatedAt;

    /** Who last replaced the assistant limits. */
    @Column(name = "assistant_token_caps_updated_by")
    private String assistantTokenCapsUpdatedBy;

    /** Most student turns the assistant answers in one attempt; null for unlimited. */
    @Column(name = "assistant_max_turns")
    private Integer assistantMaxTurns;

    /** When the assistant usage budget was last replaced. */
    @Column(name = "assistant_budget_updated_at")
    private Instant assistantBudgetUpdatedAt;

    /** Who last replaced the assistant usage budget. */
    @Column(name = "assistant_budget_updated_by")
    private String assistantBudgetUpdatedBy;

    /** Current LLM rubric content; null until configured, independent of engine grading mode. */
    @Column(name = "llm_grading_version_id")
    private UUID llmGradingVersionId;

    /**
     * Evaluator the creator selected for new attempts. Configuration of a rubric never
     * changes it by itself, and changing it never reselects an attempt already inserted.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "grading_evaluator", nullable = false, length = EVALUATOR_LENGTH, columnDefinition = "varchar(16) default 'INTERNAL'")
    @Builder.Default
    private ar.edu.utn.frc.tup.p4.enums.GradingEvaluator gradingEvaluator =
            ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL;

    /**
     * Where the template repository stands. Rows that predate asynchronous
     * provisioning, and every row created with the feature off, are READY.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "provisioning_status", nullable = false, length = PROVISIONING_STATUS_LENGTH)
    @Builder.Default
    private ProvisioningStatus provisioningStatus = ProvisioningStatus.READY;

    /**
     * Stable code of the failure that left the provisioning FAILED, or of the
     * last attempt that could not finish while another one is being waited.
     */
    @Column(name = "provisioning_error_code", length = ERROR_CODE_LENGTH)
    private String provisioningErrorCode;

    /**
     * Instant the provisioning state last changed.
     */
    @Column(name = "provisioning_updated_at")
    private Instant provisioningUpdatedAt;

    /**
     * Number of background attempts claimed since the row was queued. It bounds
     * the automatic retries; a manual retry resets it.
     */
    @Column(name = "provisioning_attempts", nullable = false)
    private int provisioningAttempts;

    /**
     * Lease of the attempt working on the row. It doubles as the instant before
     * which the next automatic attempt must not start, so it is also how a
     * retry backoff is expressed.
     */
    @Column(name = "provisioning_claimed_until")
    private Instant provisioningClaimedUntil;

    /**
     * Token of the run that holds the lease. Every state or terminal write of the
     * provisioning requires it to match, so a stale run whose lease expired can
     * never flip a row that a live run is working on.
     */
    @Column(name = "provisioning_claim_token", length = ID_LENGTH)
    private String provisioningClaimToken;

    /**
     * Whether the generated repository has the same tree as the template snapshot
     * the editor was seeded from. Null until the tree could be compared (no
     * snapshot, or a READY row that predates this column).
     */
    @Column(name = "provisioning_baseline_matches")
    private Boolean provisioningBaselineMatches;

    /** When the variant was logically removed from its pool, or null while it is part of it. */
    @Column(name = "removed_at")
    private Instant removedAt;

    /** Who removed the variant, kept for audit. */
    @Column(name = "removed_by", length = REMOVED_BY_LENGTH)
    private String removedBy;

    /**
     * Tells whether the template repository of the challenge exists and the row
     * points at its version commit. A row without an explicit status, like an
     * in-memory instance of a legacy challenge, counts as READY.
     * @return {@code true} unless the provisioning is being created or failed
     */
    public boolean isReady() {
        return provisioningStatus == null || provisioningStatus == ProvisioningStatus.READY;
    }

    /**
     * Replaces the content pointers of a challenge with the template a copy
     * produced. The commit author is the professor the copy is attributed to;
     * the previous creator is replaced only when the copy names one.
     * @param newRepositoryUrl the new repository
     * @param newRepositorySlug the readable name reserved for it
     * @param newVersionCommitSha the main commit of the copied content
     * @param newTestsVersionCommitSha the tests commit of the copied content
     * @param authorId the professor the copy is attributed to
     * @param at the instant the copy completed
     */
    public void recordCopiedTemplate(String newRepositoryUrl, String newRepositorySlug, String newVersionCommitSha,
            String newTestsVersionCommitSha, String authorId, Instant at) {
        recordRepositorySlug(newRepositorySlug);
        this.repositoryUrl = Objects.requireNonNull(newRepositoryUrl, "The copied repository is required");
        this.versionCommitSha = Objects.requireNonNull(newVersionCommitSha, "The copied main commit is required");
        this.testsVersionCommitSha = newTestsVersionCommitSha;
        this.sanitizedTemplateCommitSha = null;
        this.refactoringSourceHash = null;
        this.provisioningStatus = ProvisioningStatus.READY;
        this.provisioningErrorCode = null;
        this.provisioningClaimedUntil = null;
        this.provisioningClaimToken = null;
        this.provisioningUpdatedAt = at;
        if (authorId != null && !authorId.isBlank()) {
            this.userCreatorId = authorId;
        }
    }

    /**
     * Assigns the cohort of a copied challenge, so the teachers of that
     * cohort can edit it.
     * @param cohortId the destination cohort
     */
    public void assignCourseCohort(String cohortId) {
        this.courseCohortId = cohortId;
    }

    /**
     * Records the readable repository slug reserved for this challenge. The
     * caller fixes it before provisioning, so it is never derived again from a
     * mutable title.
     * @param slug the reserved repository slug
     * @throws IllegalArgumentException when the slug is blank or too long
     */
    public void recordRepositorySlug(String slug) {
        if (slug == null || slug.isBlank() || slug.length() > REPOSITORY_SLUG_LENGTH) {
            throw new IllegalArgumentException("The repository slug is invalid");
        }
        this.repositorySlug = slug;
    }

    /**
     * Selects an immutable rubric without modifying any published profile.
     * @param profile the rubric selected in authoring
     */
    public void selectEvaluationProfile(EvaluationProfileEntity profile) {
        this.evaluationProfileId = profile.getId();
        this.evaluationProfileName = profile.getName();
    }

    /**
     * Returns the challenge identifier.
     * @return the challenge id
     */
    @Override
    public String getId() {
        return id;
    }

    /**
     * Returns the identifier this row uses on the Motor and Engine side. The row
     * id ({@link #id}, the variant) identifies this row in the platform, while
     * the Motor id ({@link #challengeId}, X) is the one Motor and the Engine know.
     * Several variant rows may share one Motor id; a row without a
     * {@link #challengeId} (legacy rows) falls back to its own id.
     * @return the Motor challenge id, never derived from a mutable field
     */
    public String motorChallengeId() {
        return challengeId != null ? challengeId : id;
    }

    /**
     * Tells whether this row is the original one Motor registered, that is,
     * the row whose id is the Motor id. Only that row's content is published
     * to Motor.
     * @return {@code true} if the row id equals its Motor challenge id
     */
    public boolean isPoolBase() {
        return id.equals(motorChallengeId());
    }

    /**
     * Removes the row from its pool without deleting it: the content, the attempts and the audit stay.
     * @param callerId who removes it
     * @param at when
     */
    public void markRemoved(String callerId, Instant at) {
        this.removedBy = callerId;
        this.removedAt = at;
    }

    /**
     * Tells whether the row was logically removed from its pool.
     * @return true when it no longer belongs to the pool
     */
    public boolean isRemoved() {
        return removedAt != null;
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
     * Records the commit that fixes the current version of the challenge's
     * content. It is updated after the professor commits the template, so the
     * challenge always points at the last authored version of its own
     * template.
     * @param commitSha the sha of the commit the template sync produced
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void recordVersionCommitSha(String commitSha) {
        this.versionCommitSha = commitSha;
        this.refactoringSourceHash = null;
        if (!Objects.equals(this.sanitizedTemplateCommitSha, commitSha)) {
            this.sanitizedTemplateCommitSha = null;
        }
    }

    /**
     * Records the identity hash of the refactorable starter.
     * @param hash the source hash
     */
    public void recordRefactoringSourceHash(String hash) {
        this.refactoringSourceHash = hash;
    }

    /**
     * Certifies the exact current version after immutable provider readback.
     *
     * @param commitSha the provider-verified current template commit SHA
     */
    public void certifySanitizedTemplateCommitSha(String commitSha) {
        if (!Objects.equals(this.versionCommitSha, commitSha)) {
            throw new IllegalArgumentException("Only the current template version can be certified");
        }
        this.sanitizedTemplateCommitSha = commitSha;
    }

    /**
     * Pins the commit of the test branch the sandbox runs the challenge's tests from.
     * It is recorded after every template save, next to {@link #recordVersionCommitSha}.
     * @param commitSha the sha of the commit written to the test branch by the save
     */
    public void recordTestsVersionCommitSha(String commitSha) {
        this.testsVersionCommitSha = commitSha;
    }

    /**
     * Replaces the statement of the challenge with an edited one. The
     * statement is the source of truth of the {@code consigna.md} file, so
     * the caller re-derives that file in the template repository before
     * recording the new value here.
     * @param newStatement the new statement written by the teacher
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void updateStatement(String newStatement) {
        this.statement = newStatement;
        this.sanitizedTemplateCommitSha = null;
    }

    /**
     * Names the evaluation profile the attempts of this challenge are scored with.
     * @param profileName the name of an evaluation profile, or null to use the default one
     */
    public void assignEvaluationProfile(String profileName) {
        this.evaluationProfileName = profileName;
    }

    /**
     * Records the evaluator new attempts of this challenge must pin.
     * @param evaluator explicitly selected evaluator
     */
    public void selectGradingEvaluator(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator evaluator) {
        this.gradingEvaluator = Objects.requireNonNull(evaluator, "The grading evaluator is required");
    }

    /**
     * Selects an immutable LLM rubric owned by this challenge.
     * @param rubric version allocated for this challenge
     */
    public void selectLlmGradingVersion(LlmGradingVersionEntity rubric) {
        if (rubric == null || !Objects.equals(id, rubric.getPracticalChallengeId())) {
            throw new IllegalArgumentException("The LLM grading version must belong to the challenge");
        }
        this.llmGradingVersionId = Objects.requireNonNull(rubric.getId(), "The LLM grading version identity is required");
    }

    /**
     * Replaces all assistant limits and records the author.
     * @param socratic limit of the socratic tutor level, or null for none
     * @param assisted limit of the assisted level, or null for none
     * @param agent limit of the agent level, or null for none
     * @param author who replaces the limits
     * @param at when they are replaced
     */
    public void updateAssistantTokenCaps(Integer socratic, Integer assisted, Integer agent, String author, Instant at) {
        this.socraticTutorMaxTokens = socratic;
        this.assistedMaxTokens = assisted;
        this.agentMaxTokens = agent;
        this.assistantTokenCapsUpdatedBy = author;
        this.assistantTokenCapsUpdatedAt = at;
    }

    /**
     * Replaces the assistant usage budget and records the author.
     * @param maxTurns most student turns per attempt, or null for unlimited
     * @param author who replaces the budget
     * @param at when it is replaced
     */
    public void updateAssistantUsageBudget(Integer maxTurns, String author, Instant at) {
        this.assistantMaxTurns = maxTurns;
        this.assistantBudgetUpdatedBy = author;
        this.assistantBudgetUpdatedAt = at;
    }
}
