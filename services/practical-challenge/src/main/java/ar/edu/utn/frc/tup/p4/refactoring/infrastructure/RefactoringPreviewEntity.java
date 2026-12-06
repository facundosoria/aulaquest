package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A preview of an unsaved refactoring draft, kept separate from the baseline. */
@Entity
@Table(name = "refactoring_previews")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.NullAssignment", "PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RefactoringPreviewEntity {

    /** UUID storage width. */
    private static final int ID_LENGTH = 36;

    /** Status storage width. */
    private static final int STATUS_LENGTH = 16;

    /** Sandbox execution identifier width. */
    private static final int EXECUTION_LENGTH = 100;

    /** Repository URL and reason width. */
    private static final int TEXT_LENGTH = 1000;

    /** Snapshot repository reference width. */
    private static final int SNAPSHOT_REPO_LENGTH = 255;

    /** Language identifier width. */
    private static final int LANGUAGE_LENGTH = 32;

    /** Commit SHA width. */
    private static final int SHA_LENGTH = 40;

    /** Source identity hash width. */
    private static final int HASH_LENGTH = 64;

    /** Stored style-check list width. */
    private static final int STYLE_CHECKS_LENGTH = 255;

    /** Score precision. */
    private static final int SCORE_PRECISION = 5;

    /** Score scale. */
    private static final int SCORE_SCALE = 2;

    /** Separator of persisted test identifiers. */
    private static final String SEPARATOR = "\n";

    /** Optimistic lock shared by expiry and asynchronous completion. */
    @jakarta.persistence.Version
    private long version;

    /** Stable preview identifier. */
    @Id
    @Column(name = "preview_id", nullable = false, updatable = false)
    private UUID id;

    /** Challenge being authored. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Current preview execution state. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private BaselineStatus status;

    /** Execution identifier assigned by the sandbox. */
    @Column(name = "sandbox_execution_id", length = EXECUTION_LENGTH)
    private String sandboxExecutionId;

    /** Template repository containing the pinned hidden tests. */
    @Column(name = "repository_url", nullable = false, length = TEXT_LENGTH)
    private String repositoryUrl;

    /** Immutable preview snapshot repository registered before the sandbox handoff. */
    @Column(name = "snapshot_repo", length = SNAPSHOT_REPO_LENGTH)
    private String snapshotRepo;

    /** Immutable preview snapshot commit registered before the sandbox handoff. */
    @Column(name = "snapshot_sha", length = SHA_LENGTH)
    private String snapshotSha;

    /** Owning course identifier. */
    @Column(name = "course_id", length = ID_LENGTH)
    private String courseId;

    /** Course cohort used to resolve Git configuration. */
    @Column(name = "course_cohort_id", length = ID_LENGTH)
    private String courseCohortId;

    /** Teacher who owns the challenge. */
    @Column(name = "creator_id", length = ID_LENGTH)
    private String creatorId;

    /** Authoritative programming language. */
    @Column(name = "language", length = LANGUAGE_LENGTH)
    private String language;

    /** Immutable template commit captured at request time. */
    @Column(name = "template_commit_sha", length = SHA_LENGTH)
    private String templateCommitSha;

    /** Immutable hidden-tests commit captured at request time. */
    @Column(name = "tests_commit_sha", length = SHA_LENGTH)
    private String testsCommitSha;

    /** Identity hash of the saved starter captured at request time. */
    @Column(name = "source_hash", length = HASH_LENGTH)
    private String sourceHash;

    /** Rubric style checks the draft was analyzed with, in catalog order. */
    @Column(name = "style_checks", length = STYLE_CHECKS_LENGTH)
    private String styleChecks;

    /** Where the executed tests come from. */
    @Enumerated(EnumType.STRING)
    @Column(name = "test_source", nullable = false, updatable = false, length = STATUS_LENGTH)
    private PreviewTestSource testSource = PreviewTestSource.SAVED;

    /** Refactoring policy of an unsaved draft; thresholds of the comparison come from it. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "draft_policy", columnDefinition = "text", updatable = false)
    private String draftPolicy;

    /** Retained source files, erased after dispatch or completion. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "source_files", columnDefinition = "text")
    private String sourceFiles;

    /** Instant the single allowed dispatch was claimed. */
    @Column(name = "dispatch_started_at")
    private Instant dispatchStartedAt;

    /** Instant the last lost-result recovery was requested. */
    @Column(name = "recovery_requested_at")
    private Instant recoveryRequestedAt;

    /** Draft complexity score. */
    @Column(name = "complexity_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal complexityScore;

    /** Draft style score. */
    @Column(name = "style_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal styleScore;

    /** Draft cyclomatic complexity. */
    @Column(name = "cyclomatic_complexity")
    private Integer cyclomaticComplexity;

    /** Draft maximum nesting depth. */
    @Column(name = "max_nesting_depth")
    private Integer maxNestingDepth;

    /** Number of complexity findings. */
    @Column(name = "complexity_issue_count")
    private Integer complexityIssueCount;

    /** Number of style findings. */
    @Column(name = "style_issue_count")
    private Integer styleIssueCount;

    /** Failed test identifiers, stored one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "failing_tests", columnDefinition = "text")
    private String failingTests;

    /** Passing test identifiers, stored one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "passing_tests", columnDefinition = "text")
    private String passingTests;

    /** Bounded reason the preview is unusable. */
    @Column(length = TEXT_LENGTH)
    private String reason;

    /** Time the preview was requested. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** Terminal transition timestamp. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /**
     * Creates a pending preview retaining immutable execution inputs.
     * @param run captured execution context
     * @param serializedFiles serialized non-test source files
     * @param sourceHash identity hash of the saved starter
     * @param styleChecks rubric style checks the draft was analyzed with
     * @param now request timestamp
     * @return new pending preview
     */
    public static RefactoringPreviewEntity pending(RefactoringPreviewRun run, String serializedFiles,
            String sourceHash, String styleChecks, Instant now) {
        RefactoringPreviewEntity preview = new RefactoringPreviewEntity();
        preview.id = UUID.randomUUID();
        preview.challengeId = run.getChallengeId();
        preview.repositoryUrl = run.getRepositoryUrl();
        preview.courseId = run.getCourseId();
        preview.courseCohortId = run.getCourseCohortId();
        preview.creatorId = run.getCreatorId();
        preview.language = run.getLanguage() == null ? null : run.getLanguage().name();
        preview.templateCommitSha = run.getTemplateCommitSha();
        preview.testsCommitSha = run.getTestsCommitSha();
        preview.testSource = run.getTestSource();
        preview.draftPolicy = run.getDraftPolicy();
        preview.sourceHash = sourceHash;
        preview.styleChecks = styleChecks;
        preview.sourceFiles = serializedFiles;
        preview.status = BaselineStatus.PENDING;
        preview.requestedAt = now;
        return preview;
    }

    /**
     * Whether this preview still accepts completion evidence.
     * @return true while pending
     */
    public boolean isPending() {
        return status == BaselineStatus.PENDING;
    }

    /**
     * Records the sandbox handoff and erases the retained sources. A missing
     * execution id is a failed handoff, not a pending preview: without an id
     * nothing could ever complete it.
     * @param executionId sandbox execution identifier
     */
    @SuppressWarnings("PMD.NullAssignment") // Erase retained editor content after handoff.
    public void recordExecutionId(String executionId) {
        if (executionId == null || executionId.isBlank()) {
            complete(BaselineOutcome.failed("The sandbox returned no execution id; run the preview again"),
                    Instant.now());
            return;
        }
        sandboxExecutionId = executionId;
        sourceFiles = null;
    }

    /**
     * Records the metrics computed from the draft before the suite ended.
     * @param metrics the draft metrics
     */
    public void recordMetrics(RefactoringMetrics metrics) {
        if (metrics == null) {
            return;
        }
        complexityScore = metrics.complexityScore();
        styleScore = metrics.styleScore();
        cyclomaticComplexity = metrics.cyclomaticComplexity();
        maxNestingDepth = metrics.maxNestingDepth();
        complexityIssueCount = metrics.complexityIssueCount();
        styleIssueCount = metrics.styleIssueCount();
    }

    /**
     * Applies terminal execution evidence and erases the retained sources.
     * @param outcome completed execution evidence
     * @param now timestamp of the transition
     */
    @SuppressWarnings("PMD.NullAssignment") // Erase retained editor content after completion.
    public void complete(BaselineOutcome outcome, Instant now) {
        status = outcome.status();
        failingTests = String.join(SEPARATOR, outcome.failingTests());
        passingTests = String.join(SEPARATOR, outcome.passingTests());
        reason = outcome.reason() == null || outcome.reason().length() <= TEXT_LENGTH
                ? outcome.reason() : outcome.reason().substring(0, TEXT_LENGTH);
        completedAt = now;
        sourceFiles = null;
        RefactoringMetrics metrics = outcome.metrics();
        if (metrics != null) {
            complexityScore = metrics.complexityScore();
            styleScore = metrics.styleScore();
            cyclomaticComplexity = metrics.cyclomaticComplexity();
            maxNestingDepth = metrics.maxNestingDepth();
            complexityIssueCount = metrics.complexityIssueCount();
            styleIssueCount = metrics.styleIssueCount();
        }
    }

    /**
     * Reads the persisted identifiers of failed tests.
     * @return failed test identifiers
     */
    public List<String> failingTestIds() {
        return split(failingTests);
    }

    /**
     * Reads the persisted identifiers of passing tests.
     * @return passing test identifiers
     */
    public List<String> passingTestIds() {
        return split(passingTests);
    }

    /**
     * The draft metrics, or null when the preview is not ready.
     * @return the metrics
     */
    public RefactoringMetrics metrics() {
        if (complexityScore == null || styleScore == null) {
            return null;
        }
        return new RefactoringMetrics(complexityScore, styleScore, orZero(cyclomaticComplexity),
                orZero(maxNestingDepth), orZero(complexityIssueCount), orZero(styleIssueCount));
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    private static List<String> split(String value) {
        return value == null || value.isEmpty() ? List.of() : Arrays.asList(value.split(SEPARATOR));
    }
}
