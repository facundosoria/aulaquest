package ar.edu.utn.frc.tup.p4.sandbox;

import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * Request to execute an attempt in the sandbox. The sandbox does not receive
 * file contents: it clones the student's repository at the delivered commit and
 * the challenge's test branch at the pinned commit, and runs the tests found at
 * {@link #testsPath} inside the clone of the tests.
 */
@Value
@Builder
@SuppressWarnings("PMD.CommentSize")
public class SandboxExecutionRequest {

    /**
     * Id of the attempt this execution belongs to, sent in the body of the request.
     */
    private final String attemptId;

    /**
     * Id of the evaluation profile to run (e.g. language/toolchain).
     */
    private final String profileId;

    /**
     * Id of the student who owns the attempt.
     */
    private final String studentId;

    /**
     * Id of the course the attempt belongs to.
     */
    private final String courseId;

    /**
     * Owner and name of the student's repository, as {@code owner/name}.
     */
    private final String sourceRepo;

    /**
     * Commit of the student's repository that is evaluated: the delivered one.
     */
    private final String sourceSha;

    /**
     * Owner and name of the challenge's template repository, as {@code owner/name}.
     */
    private final String testsRepo;

    /**
     * Commit of the test branch of the template, pinned when the template was saved.
     */
    private final String testsSha;

    /**
     * Path of the tests inside the test branch of the template.
     */
    private final String testsPath;

    /**
     * Sent as the {@code Idempotency-Key} header by a real adapter, so a
     * retried dispatch with the same content is answered idempotently.
     * The real contract's format is {@code submissionId:attemptNumber};
     * this domain has no separate attempt-number counter (one attempt is
     * already one submission), so the attempt id alone is used here -
     * still to be confirmed with the sandbox team.
     */
    private final String idempotencyKey;

    /**
     * Publication of Practical that is graded, null for an attempt pinned to no publication. It travels
     * only together with {@link #publicationRevision}.
     */
    private final String publicationId;

    /**
     * SHA-256 revision of the publication that is graded, null when {@link #publicationId} is.
     */
    private final String publicationRevision;

    /**
     * Web stack of each component that has one, taken from the frozen composition of the publication. Null or
     * empty when no component has a stack, and then it is not sent. It is derived from the immutable publication
     * at every dispatch and is not part of the pinned content.
     */
    private final List<ComponentStack> componentStacks;
}
