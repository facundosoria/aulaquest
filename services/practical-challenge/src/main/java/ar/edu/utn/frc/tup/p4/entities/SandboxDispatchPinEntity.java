package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * The content of the first dispatch of an attempt to the Sandbox. The Sandbox answers a known
 * {@code Idempotency-Key} with the same run only when the content is the same, so every later dispatch
 * of the attempt is built from these values and not from the current state of the attempt or its
 * challenge.
 */
@Entity
@Table(name = "sandbox_dispatch_pins")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class SandboxDispatchPinEntity {

    /**
     * Length of the attempt id column.
     */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /**
     * Length of a commit sha column.
     */
    private static final int SHA_LENGTH = 64;

    /**
     * Length of the tests path column.
     */
    private static final int PATH_LENGTH = 512;

    /**
     * Length of the publication id column.
     */
    private static final int PUBLICATION_ID_LENGTH = 36;

    /**
     * Attempt the dispatch belongs to; it is also the idempotency key.
     */
    @Id
    @Column(name = "attempt_id", length = ATTEMPT_ID_LENGTH, updatable = false)
    private String attemptId;

    /**
     * Runtime profile the Sandbox was asked for.
     */
    @Column(name = "profile_id", nullable = false, updatable = false)
    private String profileId;

    /**
     * Student who owns the attempt.
     */
    @Column(name = "student_id", updatable = false)
    private String studentId;

    /**
     * Course of the attempt.
     */
    @Column(name = "course_id", updatable = false)
    private String courseId;

    /**
     * Owner and name of the student repository.
     */
    @Column(name = "source_repo", nullable = false, updatable = false)
    private String sourceRepo;

    /**
     * Commit of the student repository that was evaluated.
     */
    @Column(name = "source_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String sourceSha;

    /**
     * Owner and name of the repository with the tests.
     */
    @Column(name = "tests_repo", nullable = false, updatable = false)
    private String testsRepo;

    /**
     * Commit of the tests that was pinned.
     */
    @Column(name = "tests_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String testsSha;

    /**
     * Path of the tests inside their repository.
     */
    @Column(name = "tests_path", nullable = false, updatable = false, length = PATH_LENGTH)
    private String testsPath;

    /**
     * Publication that was graded, null for an attempt pinned to none.
     */
    @Column(name = "publication_id", updatable = false, length = PUBLICATION_ID_LENGTH)
    private String publicationId;

    /**
     * Revision of that publication, null when the publication is.
     */
    @Column(name = "publication_revision", updatable = false, length = SHA_LENGTH)
    private String publicationRevision;

    /**
     * When the content was pinned.
     */
    @Column(name = "pinned_at", nullable = false, updatable = false)
    private Instant pinnedAt;

    /**
     * Pins the content of a request.
     * @param request the request of the first dispatch of the attempt
     * @param at the instant it is pinned
     * @return the pin
     */
    public static SandboxDispatchPinEntity of(SandboxExecutionRequest request, Instant at) {
        SandboxDispatchPinEntity pin = new SandboxDispatchPinEntity();
        pin.attemptId = request.getAttemptId();
        pin.profileId = request.getProfileId();
        pin.studentId = request.getStudentId();
        pin.courseId = request.getCourseId();
        pin.sourceRepo = request.getSourceRepo();
        pin.sourceSha = request.getSourceSha();
        pin.testsRepo = request.getTestsRepo();
        pin.testsSha = request.getTestsSha();
        pin.testsPath = request.getTestsPath();
        pin.publicationId = request.getPublicationId();
        pin.publicationRevision = request.getPublicationRevision();
        pin.pinnedAt = at;
        return pin;
    }

    /**
     * Rebuilds the request with the pinned content.
     * @return the request to send, with the attempt id as idempotency key
     */
    public SandboxExecutionRequest toRequest() {
        return SandboxExecutionRequest.builder()
                .attemptId(attemptId)
                .profileId(profileId)
                .studentId(studentId)
                .courseId(courseId)
                .sourceRepo(sourceRepo)
                .sourceSha(sourceSha)
                .testsRepo(testsRepo)
                .testsSha(testsSha)
                .testsPath(testsPath)
                .idempotencyKey(attemptId)
                .publicationId(publicationId)
                .publicationRevision(publicationRevision)
                .build();
    }
}
