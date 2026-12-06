package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import java.time.Instant;
import java.util.UUID;

/** Immutable template facts and optional private reference for one attempt. */
@Entity
@Table(name = "attempt_template_bindings")
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AttemptTemplateBindingEntity {
    /** Domain UUID storage width. */
    private static final int ID_LENGTH = 36;
    /** Git SHA-1 storage width. */
    private static final int COMMIT_LENGTH = 40;
    /** SHA-256 storage width. */
    private static final int HASH_LENGTH = 64;
    /** Repository URL bound. */
    private static final int URL_LENGTH = 2048;
    /** Attempt identifier; no navigable public entity association. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;
    /** Trusted template source. */
    @Column(name = "template_repository", nullable = false, updatable = false, length = URL_LENGTH)
    private String templateRepository;
    /** Server-resolved template commit. */
    @Column(name = "template_commit_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String templateCommitSha;
    /** Challenge version certified as sanitized when this attempt was bound. */
    @Column(name = "sanitized_template_commit_sha", updatable = false, length = COMMIT_LENGTH)
    private String sanitizedTemplateCommitSha;
    /** Actual commit observed on the attempt branch. */
    @Column(name = "workspace_commit_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String workspaceCommitSha;
    /** Matching complete tree identity. */
    @Column(name = "tree_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String treeSha;
    /** Exact statement fingerprint. */
    @Column(name = "statement_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String statementHash;
    /** Compatible teacher revision, fixed even when null. */
    @Column(name = "reference_revision_id", updatable = false)
    private UUID referenceRevisionId;
    /** Baseline that certified the starting code and tests for this attempt. */
    @Column(name = "bug_fix_baseline_id", updatable = false)
    private UUID bugFixBaselineId;
    /** Refactoring baseline that certified the starting code and tests for this attempt. */
    @Column(name = "refactoring_baseline_id", updatable = false)
    private UUID refactoringBaselineId;
    /** Tests commit frozen with the refactoring baseline for this attempt. */
    @Column(name = "refactoring_tests_commit_sha", updatable = false, length = COMMIT_LENGTH)
    private String refactoringTestsCommitSha;
    /** Publication this attempt started from; empty when the challenge was never published. */
    @Column(name = "publication_id", updatable = false)
    private UUID publicationId;
    /** Revision of that publication, the SHA-256 over everything it froze. */
    @Column(name = "publication_revision", updatable = false, length = HASH_LENGTH)
    private String publicationRevision;
    /** Starter identity hash frozen when the attempt was bound. */
    @Column(name = "refactoring_source_hash", updatable = false, length = HASH_LENGTH)
    private String refactoringSourceHash;
    /**
     * Version of the type-specific grading rule this attempt started under. Null for every attempt that existed
     * before the rule was versioned and for every challenge type without one: those keep the historical rule.
     */
    @Column(name = "type_rule_version", updatable = false)
    private Integer typeRuleVersion;
    /** Server timestamp of binding. */
    @Column(name = "verified_at", nullable = false, updatable = false)
    private Instant verifiedAt;
}
