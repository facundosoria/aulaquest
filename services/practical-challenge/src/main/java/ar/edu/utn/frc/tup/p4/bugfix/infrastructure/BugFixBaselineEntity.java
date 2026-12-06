package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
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

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * One run of the hidden tests of a bug-fixing challenge against its original,
 * buggy code, for one pair of template and tests commits.
 */
@Entity
@Table(name = "bug_fix_baselines")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BugFixBaselineEntity {

    /** UUID text storage width. */
    private static final int ID_LENGTH = 36;

    /** Git commit storage width. */
    private static final int COMMIT_LENGTH = 40;

    /** Width of a status name. */
    private static final int STATUS_LENGTH = 16;

    /** Width of a sandbox execution id. */
    private static final int EXECUTION_ID_LENGTH = 100;

    /** Width of the stored reason. */
    private static final int REASON_LENGTH = 1000;

    /** Separator of the stored test ids: a test id never holds a line break. */
    private static final String SEPARATOR = "\n";

    /** Optimistic lock shared by dispatch, event completion and deadline recovery. */
    @jakarta.persistence.Version
    private long version;

    /** Identifier of the run. */
    @Id
    @Column(name = "baseline_id", nullable = false, updatable = false)
    private UUID id;

    /** Challenge the run belongs to, without a navigable association. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Commit of the template whose code was run. */
    @Column(name = "template_commit_sha", nullable = false, updatable = false, length = COMMIT_LENGTH)
    private String templateCommitSha;

    /** Commit of the hidden tests that were run, null when the challenge has none. */
    @Column(name = "tests_commit_sha", updatable = false, length = COMMIT_LENGTH)
    private String testsCommitSha;

    /** State of the run. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private BaselineStatus status;

    /** Id the sandbox gave to the run, null until it answers or in the local mode. */
    @Column(name = "sandbox_execution_id", length = EXECUTION_ID_LENGTH)
    private String sandboxExecutionId;

    /** Ids of the tests that failed with the original code, one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "failing_tests", columnDefinition = "text")
    private String failingTests;

    /** Ids of the tests that passed with the original code, one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "passing_tests", columnDefinition = "text")
    private String passingTests;

    /** Why the run is not usable, null when it is. */
    @Column(length = REASON_LENGTH)
    private String reason;

    /** When the run was requested. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** When a worker last claimed the initial dispatch, preventing overlapping retries. */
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
     * @param templateCommitSha the template commit to run
     * @param testsCommitSha the tests commit to run, may be null
     * @param now the request time
     * @return the new run
     */
    public static BugFixBaselineEntity pending(String challengeId, String templateCommitSha, String testsCommitSha,
            Instant now) {
        return BugFixBaselineEntity.builder()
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
        this.sandboxExecutionId = executionId;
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
    }

    /**
     * Whether the run is still waiting for its answer.
     * @return true while pending
     */
    public boolean isPending() {
        return status == BaselineStatus.PENDING;
    }

    /**
     * Ids of the tests that failed with the original code.
     * @return the ids, empty while pending
     */
    public List<String> failingTestIds() {
        return split(failingTests);
    }

    /**
     * Ids of the tests that passed with the original code.
     * @return the ids, empty while pending
     */
    public List<String> passingTestIds() {
        return split(passingTests);
    }

    private static List<String> split(String stored) {
        return stored == null || stored.isEmpty() ? List.of() : Arrays.asList(stored.split(SEPARATOR));
    }

    private static String truncated(String text) {
        return text == null || text.length() <= REASON_LENGTH ? text : text.substring(0, REASON_LENGTH);
    }
}
