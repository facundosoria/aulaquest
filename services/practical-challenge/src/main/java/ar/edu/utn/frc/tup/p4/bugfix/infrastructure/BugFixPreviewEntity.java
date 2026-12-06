package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftPreviewVerdict;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** A single preview result, kept separate from the official challenge baseline. */
@Entity
@Table(name = "bug_fix_previews")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BugFixPreviewEntity {

    /** Optimistic lock shared by expiry and asynchronous completion. */
    @jakarta.persistence.Version
    private long version;

    /** UUID storage width. */
    private static final int ID_LENGTH = 36;
    /** Execution status storage width. */
    private static final int STATUS_LENGTH = 16;
    /** Sandbox execution identifier storage width. */
    private static final int EXECUTION_LENGTH = 100;
    /** Repository URL and failure reason bound. */
    private static final int TEXT_LENGTH = 1000;
    /** Snapshot repository reference bound. */
    private static final int SNAPSHOT_REPO_LENGTH = 255;
    /** Language identifier bound. */
    private static final int LANGUAGE_LENGTH = 32;
    /** SHA-1 storage width. */
    private static final int SHA_LENGTH = 40;
    /** Column type of the retained text values. */
    private static final String TEXT_COLUMN = "text";
    /** Width of a hexadecimal SHA-256. */
    private static final int DIGEST_LENGTH = 64;
    /** Separates persisted test identifiers. */
    private static final String SEPARATOR = "\n";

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
    private BugFixPreviewStatus status;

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

    /** Immutable hidden-tests commit captured at request time. */
    @Column(name = "tests_commit_sha", length = SHA_LENGTH)
    private String testsCommitSha;

    /** Template commit captured at request time; null in older rows. */
    @Column(name = "template_commit_sha", updatable = false, length = SHA_LENGTH)
    private String templateCommitSha;

    /** Where the executed tests come from. */
    @Enumerated(EnumType.STRING)
    @Column(name = "test_source", nullable = false, updatable = false, length = STATUS_LENGTH)
    private PreviewTestSource testSource;

    /** SHA-256 of the exact submitted snapshot, for draft previews. */
    @Column(name = "snapshot_digest", updatable = false, length = DIGEST_LENGTH)
    private String snapshotDigest;

    /** Save action that requested this execution; null for optional previews. */
    @Column(name = "save_operation_id", updatable = false, length = EXECUTION_LENGTH)
    private String saveOperationId;

    /** SHA-256 of the save request digest; null for optional previews. */
    @Column(name = "save_request_digest", updatable = false, length = DIGEST_LENGTH)
    private String saveRequestDigest;

    /** Fully qualified private test classes of a draft snapshot, one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "private_test_classes", updatable = false, columnDefinition = TEXT_COLUMN)
    private String privateTestClasses;

    /** Retained source files, erased after dispatch or completion. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "source_files", columnDefinition = TEXT_COLUMN)
    private String sourceFiles;

    /** Failed test identifiers, stored one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "failing_tests", columnDefinition = TEXT_COLUMN)
    private String failingTests;

    /** Passing test identifiers, stored one per line. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "passing_tests", columnDefinition = TEXT_COLUMN)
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
     * @param now request timestamp
     * @return new pending preview
     */
    public static BugFixPreviewEntity pending(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun run,
            String serializedFiles, Instant now) {
        BugFixPreviewEntity preview = new BugFixPreviewEntity();
        preview.id = UUID.randomUUID();
        preview.challengeId = run.getChallengeId();
        preview.repositoryUrl = run.getRepositoryUrl();
        preview.courseId = run.getCourseId();
        preview.courseCohortId = run.getCourseCohortId();
        preview.creatorId = run.getCreatorId();
        preview.language = run.getLanguage().name();
        preview.testsCommitSha = run.getTestsCommitSha();
        preview.templateCommitSha = run.getTemplateCommitSha();
        preview.sourceFiles = serializedFiles;
        preview.testSource = run.getTestSource();
        preview.snapshotDigest = run.getSnapshotDigest();
        preview.privateTestClasses = joinOrNull(run.getPrivateTestClasses());
        preview.status = BugFixPreviewStatus.PENDING;
        preview.requestedAt = now;
        return preview;
    }

    /**
     * Whether this preview still accepts completion evidence.
     * @return true while pending
     */
    public boolean isPending() {
        return status == BugFixPreviewStatus.PENDING;
    }

    /**
     * Associates a new execution with its originating save.
     * @param operationId stable save identifier
     */
    public void forSave(String operationId) {
        forSave(operationId, null);
    }

    /**
     * Associates a save with its exact request snapshot.
     * @param operationId stable save identifier
     * @param requestDigest SHA-256 of files, deletions, message and observed refs
     */
    public void forSave(String operationId, String requestDigest) {
        saveOperationId = operationId;
        saveRequestDigest = requestDigest;
    }

    /**
     * Records the sandbox handoff and erases the retained sources.
     * @param executionId sandbox execution identifier
     */
    @SuppressWarnings("PMD.NullAssignment") // Erase retained editor content after handoff or completion.
    public void recordExecutionId(String executionId) {
        sandboxExecutionId = executionId;
        sourceFiles = null;
    }

    /**
     * Applies terminal execution evidence and erases the retained sources.
     * @param raw completed execution evidence
     * @param now timestamp of the transition
     */
    @SuppressWarnings("PMD.NullAssignment") // Erase retained editor content after handoff or completion.
    public void complete(BaselineOutcome raw, Instant now) {
        BaselineOutcome outcome = testSource == PreviewTestSource.DRAFT
                ? DraftPreviewVerdict.apply(raw, privateTestClassNames()) : raw;
        status = BugFixPreviewStatus.valueOf(outcome.status().name());
        failingTests = String.join(SEPARATOR, outcome.failingTests());
        passingTests = String.join(SEPARATOR, outcome.passingTests());
        reason = outcome.reason() == null || outcome.reason().length() <= TEXT_LENGTH
                ? outcome.reason() : outcome.reason().substring(0, TEXT_LENGTH);
        completedAt = now;
        sourceFiles = null;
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
     * Failed tests that are private; every test of a saved-tests preview is private.
     * @return failed private test identifiers
     */
    public List<String> privateFailingTestIds() {
        return privateOnly(failingTestIds(), true);
    }

    /**
     * Passing tests that are private.
     * @return passing private test identifiers
     */
    public List<String> privatePassingTestIds() {
        return privateOnly(passingTestIds(), true);
    }

    /**
     * Failed tests that are visible to students.
     * @return failed visible test identifiers
     */
    public List<String> visibleFailingTestIds() {
        return privateOnly(failingTestIds(), false);
    }

    /**
     * Passing tests that are visible to students.
     * @return passing visible test identifiers
     */
    public List<String> visiblePassingTestIds() {
        return privateOnly(passingTestIds(), false);
    }

    private List<String> privateOnly(List<String> ids, boolean wantPrivate) {
        if (testSource != PreviewTestSource.DRAFT) {
            return wantPrivate ? ids : List.of();
        }
        List<String> classes = privateTestClassNames();
        return ids.stream().filter(testId -> DraftSnapshot.isPrivateCase(testId, classes) == wantPrivate).toList();
    }

    /**
     * Private test suites of a draft snapshot, as the runner reports them:
     * the fully qualified class name for Java, the test file path for
     * TypeScript ({@code hidden/index.test.ts}).
     * @return the private suite names
     */
    public List<String> privateTestClassNames() {
        return split(privateTestClasses);
    }

    private static String joinOrNull(List<String> values) {
        return values == null ? null : String.join(SEPARATOR, values);
    }

    private static List<String> split(String value) {
        return value == null || value.isEmpty() ? List.of() : Arrays.asList(value.split(SEPARATOR));
    }
}
