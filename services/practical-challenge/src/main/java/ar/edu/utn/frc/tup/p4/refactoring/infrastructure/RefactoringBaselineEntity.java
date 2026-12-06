package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One run of the hidden regression suite and the static analyzer against the
 * starter of a refactoring challenge, for one pair of template and tests
 * commits.
 */
@Entity
@Table(name = "refactoring_baselines")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RefactoringBaselineEntity {

    /** UUID storage width. */
    private static final int ID_LENGTH = 36;

    /** Commit SHA width. */
    private static final int SHA_LENGTH = 40;

    /** Status storage width. */
    private static final int STATUS_LENGTH = 16;

    /** Sandbox execution identifier width. */
    private static final int EXECUTION_LENGTH = 100;

    /** Score precision. */
    private static final int SCORE_PRECISION = 5;

    /** Score scale. */
    private static final int SCORE_SCALE = 2;

    /** Policy hash width. */
    private static final int POLICY_HASH_LENGTH = 64;

    /** Reason width. */
    private static final int REASON_LENGTH = 1000;

    /** Language identifier width. */
    private static final int LANGUAGE_LENGTH = 32;

    /** Source hash width. */
    private static final int SOURCE_HASH_LENGTH = 64;

    /** Separator of persisted test identifiers. */
    private static final String SEPARATOR = "\n";

    /** Optimistic lock shared by dispatch, event completion and deadline recovery. */
    @jakarta.persistence.Version
    private long version;

    /** Identifier of the run. */
    @Id
    @Column(name = "baseline_id", nullable = false, updatable = false)
    private UUID id;

    /** Challenge the run belongs to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Commit of the template whose starter was run. */
    @Column(name = "template_commit_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String templateCommitSha;

    /** Commit of the hidden tests that were run. */
    @Column(name = "tests_commit_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String testsCommitSha;

    /** Language of the starter. */
    @Column(name = "language", length = LANGUAGE_LENGTH)
    private String language;

    /** Style checks the run evaluated, comma separated. */
    @Column(name = "style_checks")
    private String styleChecks;

    /** Hash of the non-test files that identify the starter. */
    @Column(name = "source_hash", length = SOURCE_HASH_LENGTH)
    private String sourceHash;

    /** State of the run. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private BaselineStatus status;

    /** Id the sandbox gave to the run, null in local mode. */
    @Column(name = "sandbox_execution_id", length = EXECUTION_LENGTH)
    private String sandboxExecutionId;

    /** Complexity score of the starter. */
    @Column(name = "complexity_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal complexityScore;

    /** Style score of the starter. */
    @Column(name = "style_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal styleScore;

    /** Approximate cyclomatic complexity of the starter. */
    @Column(name = "cyclomatic_complexity")
    private Integer cyclomaticComplexity;

    /** Maximum nesting depth of the starter. */
    @Column(name = "max_nesting_depth")
    private Integer maxNestingDepth;

    /** Number of complexity findings. */
    @Column(name = "complexity_issue_count")
    private Integer complexityIssueCount;

    /** Number of style findings. */
    @Column(name = "style_issue_count")
    private Integer styleIssueCount;

    /** Hash of the policy manifest the run used. */
    @Column(name = "policy_hash", length = POLICY_HASH_LENGTH)
    private String policyHash;

    /** Policy manifest content, kept for evidence. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "policy_json", columnDefinition = "text")
    private String policyJson;

    /** Ids of the tests that failed with the starter, one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "failing_tests", columnDefinition = "text")
    private String failingTests;

    /** Ids of the tests that passed with the starter, one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "passing_tests", columnDefinition = "text")
    private String passingTests;

    /** Why the run is not usable, null when it is. */
    @Column(length = REASON_LENGTH)
    private String reason;

    /** When the run was requested. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** When a worker claimed the initial dispatch. */
    @Column(name = "dispatch_started_at")
    private Instant dispatchStartedAt;

    /** When the last lost-result recovery was requested. */
    @Column(name = "recovery_requested_at")
    private Instant recoveryRequestedAt;

    /** When the run ended, null while pending. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /**
     * Creates a pending run.
     * @param challengeId the challenge
     * @param templateCommitSha the starter commit
     * @param testsCommitSha the tests commit
     * @param now the request time
     * @return the new run
     */
    public static RefactoringBaselineEntity pending(String challengeId, String templateCommitSha,
            String testsCommitSha, Instant now) {
        return RefactoringBaselineEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .templateCommitSha(templateCommitSha)
                .testsCommitSha(testsCommitSha)
                .status(BaselineStatus.PENDING)
                .requestedAt(now)
                .build();
    }

    /**
     * Records the id the sandbox gave to the run.
     * @param executionId the sandbox execution id
     */
    public void recordExecutionId(String executionId) {
        if (executionId == null || executionId.isBlank()) {
            complete(BaselineOutcome.failed("The sandbox returned no execution id; run the starter again"),
                    Instant.now());
            return;
        }
        this.sandboxExecutionId = executionId;
    }

    /**
     * Records the policy manifest the run used.
     * @param hash the hash of the manifest
     * @param manifest the manifest content
     */
    public void recordPolicy(String hash, String manifest) {
        this.policyHash = hash;
        this.policyJson = manifest;
    }

    /**
     * Records the language of the starter.
     * @param storedLanguage the language name
     */
    public void recordLanguage(String storedLanguage) {
        this.language = storedLanguage;
    }

    /**
     * Records the style checks the run evaluated.
     * @param checks the selected checks
     */
    public void recordStyleChecks(Set<StyleCheck> checks) {
        this.styleChecks = checks == null ? "" : StyleCheck.toStored(checks);
    }

    /**
     * Records the identity hash of the starter.
     * @param hash the source hash
     */
    public void recordSourceHash(String hash) {
        this.sourceHash = hash;
    }

    /**
     * Records the metrics computed from the starter before the suite ended.
     * @param metrics the starter metrics
     */
    public void recordMetrics(RefactoringMetrics metrics) {
        if (metrics == null) {
            return;
        }
        this.complexityScore = metrics.complexityScore();
        this.styleScore = metrics.styleScore();
        this.cyclomaticComplexity = metrics.cyclomaticComplexity();
        this.maxNestingDepth = metrics.maxNestingDepth();
        this.complexityIssueCount = metrics.complexityIssueCount();
        this.styleIssueCount = metrics.styleIssueCount();
    }

    /**
     * Records how the run ended.
     * @param outcome the reading of the run
     * @param now the completion time
     */
    public void complete(BaselineOutcome outcome, Instant now) {
        this.status = outcome.status();
        this.failingTests = String.join(SEPARATOR, outcome.failingTests());
        this.passingTests = String.join(SEPARATOR, outcome.passingTests());
        this.reason = truncated(outcome.reason());
        this.completedAt = now;
        RefactoringMetrics metrics = outcome.metrics();
        if (metrics != null) {
            this.complexityScore = metrics.complexityScore();
            this.styleScore = metrics.styleScore();
            this.cyclomaticComplexity = metrics.cyclomaticComplexity();
            this.maxNestingDepth = metrics.maxNestingDepth();
            this.complexityIssueCount = metrics.complexityIssueCount();
            this.styleIssueCount = metrics.styleIssueCount();
        }
    }

    /**
     * Whether the run is still waiting for its answer.
     * @return true while pending
     */
    public boolean isPending() {
        return status == BaselineStatus.PENDING;
    }

    /**
     * Whether the run is ready to gate attempts.
     * @return true when ready
     */
    public boolean isReady() {
        return status == BaselineStatus.READY;
    }

    /**
     * Ids of the tests that failed with the starter.
     * @return the ids, empty while pending
     */
    public List<String> failingTestIds() {
        return split(failingTests);
    }

    /**
     * Ids of the tests that passed with the starter.
     * @return the ids, empty while pending
     */
    public List<String> passingTestIds() {
        return split(passingTests);
    }

    /**
     * The starter metrics, or null when the run is not ready.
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

    private static List<String> split(String stored) {
        return stored == null || stored.isEmpty() ? List.of() : Arrays.asList(stored.split(SEPARATOR));
    }

    private static String truncated(String text) {
        return text == null || text.length() <= REASON_LENGTH ? text : text.substring(0, REASON_LENGTH);
    }
}
