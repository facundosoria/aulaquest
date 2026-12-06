package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PendingDispatchRepository;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.SubmitResponse;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Orchestrates the final submission of an attempt: stores the student's code
 * in Git, reads back the frozen commit's tree, freezes the attempt, and only
 * then dispatches it for sandbox execution. This is the single place an
 * attempt transitions out of {@code IN_PROGRESS}, since neither
 * {@link WorkspaceService#commitForSubmission} nor
 * {@link AttemptExecutionService#execute} freeze on their own anymore, and the
 * freeze itself only runs once the tree that will be evaluated is known to
 * have been read successfully (see {@link #submit} for why the ordering
 * matters).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SubmitService {

    /**
     * Commits the student's code to their Git repository.
     */
    private final WorkspaceService workspaceService;

    /**
     * Freezes the attempt as submitted, atomically.
     */
    private final AttemptFreezeService attemptFreezeService;

    /**
     * Dispatches the frozen attempt to the sandbox for evaluation.
     */
    private final AttemptExecutionService attemptExecutionService;

    /**
     * The durable dispatch intent the freeze leaves, cleared once the engine acknowledged the
     * hand-over with the same criterion the deadline sweep uses: an evaluation of the attempt is
     * stored.
     */
    private final PendingDispatchRepository pendingDispatches;

    /**
     * The stored evaluations, read to know whether the Sandbox acknowledged the hand-over.
     */
    private final EngineCorrectionJpaRepository corrections;

    /** The automatic Desktop submission at the deadline; null in isolated tests. */
    private DeadlineUploadClaimService deadlineUploads;

    /**
     * Wires the automatic Desktop submission at the deadline. Optional so isolated tests can build this service.
     * @param uploads the deadline upload authority
     */
    @Autowired(required = false)
    public void setDeadlineUploads(DeadlineUploadClaimService uploads) {
        this.deadlineUploads = uploads;
    }

    /**
     * Submits a student's attempt: commits the code, reads back the full tree
     * of that commit, and only then freezes the attempt and evaluates it. The
     * evaluation runs on that frozen-commit read
     * ({@link WorkspaceService#getFilesForAttempt}), not on the {@code files}
     * of this call: a partial {@code /submit} body must not make the
     * correction see less than what the frozen commit actually contains (a
     * prior manual save may have added files this submission itself does not
     * resend).
     *
     * <p>The read deliberately happens <em>before</em> {@link
     * AttemptFreezeService#freeze}, not after: {@code freeze} runs its own,
     * durable transaction that marks the attempt {@code SUBMITTED} for good,
     * with no compensating rollback. If the tree read failed after that
     * freeze, the attempt would be stranded — frozen, but with nothing ever
     * sent to evaluation, and the student's only retry would collide with
     * {@link ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException}.
     * Reading first means a transient failure here (or the defensive check
     * below) simply propagates while the attempt is still {@code IN_PROGRESS},
     * so the student can submit again.
     * @param attemptId the id of the attempt to submit
     * @param callerStudentId the caller id, checked against the owner
     * @param files the files sent by the editor
     * @return the outcome of the submission
     * @throws ProviderTransientException if the frozen commit reads back empty while the request
     *         was not: a provider-side read-after-write inconsistency, not a fault of the caller's
     *         request, so it maps to a retryable 503 rather than a 500
     */
    public SubmitResponse submit(String attemptId, String callerStudentId, List<WorkspaceFile> files) {
        if (deadlineUploads != null && deadlineUploads.blocksManualSubmit(attemptId)) {
            // The deadline freeze owns the delivery of an opted-in attempt once its deadline passed.
            throw new RepositoryConflictException("The deadline of attempt " + attemptId + " has passed");
        }
        CommitResult commit = workspaceService.commitForSubmission(attemptId, callerStudentId, files);

        List<WorkspaceFile> frozenFiles = workspaceService.getFilesForAttempt(attemptId, commit.commitSha());
        if (frozenFiles.isEmpty() && !files.isEmpty()) {
            throw new ProviderTransientException("The frozen tree of attempt " + attemptId + " at commit "
                    + commit.commitSha() + " came back empty, but the submitted files were not");
        }

        Instant submissionDatetime = freezeOrConflict(attemptId, commit.commitSha());
        AttemptExecutionResponse execution = dispatchFrozen(attemptId, frozenFiles, submissionDatetime);

        return new SubmitResponse(attemptId, execution.getStatus(), commit.commitSha(), commit.branch(),
                submissionDatetime);
    }

    /**
     * Freezes the attempt through the shared {@link AttemptFreezeService}
     * transition, translating a loser of the atomic freeze into the same 409
     * the workspace commit's own pre-flight check would have produced.
     * @param attemptId the attempt id
     * @param commitSha the sha of the delivered revision
     * @return the instant the attempt was frozen
     */
    private Instant freezeOrConflict(String attemptId, String commitSha) {
        try {
            return freezeDelivery(attemptId, commitSha);
        } catch (AttemptAlreadyExecutedException ex) {
            throw new RepositoryConflictException("The attempt " + attemptId + " was already submitted", ex);
        }
    }

    /**
     * Freezes the attempt on a delivered revision through the one atomic
     * transition ({@link AttemptFreezeService#freeze}), which also publishes
     * {@code ATTEMPT_FINALIZED}. It is the freeze step both submission routes
     * share (the legacy editor route in {@link #submit} and the assessment
     * desktop route), so a route cannot freeze an attempt in a different way.
     * @param attemptId the attempt id
     * @param commitSha the sha of the delivered revision
     * @return the instant the attempt was frozen
     * @throws AttemptAlreadyExecutedException when the attempt was already frozen
     */
    public Instant freezeDelivery(String attemptId, String commitSha) {
        return attemptFreezeService.freeze(attemptId, commitSha);
    }

    /**
     * Dispatches the already-frozen tree of an attempt for sandbox execution
     * through the existing execution path. Today the Sandbox contract takes the
     * source {@code files} in the request body, so the tree is mapped to them
     * here; this is the single place that mapping lives for both submission routes.
     *
     * <p>The durable dispatch intent is cleared only once the Sandbox
     * acknowledged the hand-over, with the criterion the deadline sweep also
     * uses ({@code DeadlineEvaluationDispatcher}): the attempt has a final
     * correction, or a {@code PARTIAL} one that already carries the id of its
     * Sandbox run. In asynchronous mode the engine stores the {@code PARTIAL}
     * correction <em>before</em> reaching the Sandbox, so a stored correction
     * alone proves nothing: with the Sandbox down the correction has no run id,
     * the intent stays, and the next deadline sweep hands the solution over
     * again (completing that same correction, without freezing again or storing
     * a second one). The partial-correction sweeper remains a second, bounded
     * safety net ({@code maxRetries}, then {@code giveUp}); this intent is what
     * keeps retrying for as long as the attempt is frozen.
     * @param attemptId the id of the already-frozen attempt
     * @param frozenFiles the files of the frozen revision
     * @param submissionDatetime the instant the attempt was frozen
     * @return the outcome of the dispatch
     */
    public AttemptExecutionResponse dispatchFrozen(String attemptId, List<WorkspaceFile> frozenFiles,
            Instant submissionDatetime) {
        List<FileContent> solutionFiles = frozenFiles.stream()
                .map(file -> FileContent.builder().path(file.path()).content(file.content()).build())
                .toList();
        AttemptExecutionResponse execution = attemptExecutionService.execute(attemptId, solutionFiles,
                submissionDatetime);
        if (corrections.existsAcknowledgedEvaluation(attemptId)) {
            pendingDispatches.clear(attemptId);
        }
        return execution;
    }
}
