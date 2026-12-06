package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The submit route of the desktop app (CON-208): freezes the attempt on the head the
 * server reads from the delivery branch and hands the frozen tree to the Sandbox. The
 * client sends no sha and no files; the session token only says which attempt it is.
 *
 * <p>The order mirrors the legacy editor route ({@link SubmitService#submit}): everything
 * that can fail without side effects (head, tree, bounds) happens <em>before</em> the
 * freeze, because the freeze is final, so a transient failure leaves the attempt in
 * progress and the student can submit again. The freeze and the dispatch themselves are
 * the steps {@link SubmitService} shares with the legacy route, so
 * {@code ATTEMPT_FINALIZED} is published exactly once, by the single atomic transition.
 *
 * <p>The route is idempotent: a call on an attempt that is already frozen (by an earlier
 * call, by the legacy route or by a lost race) returns the stored freeze and does not
 * resolve, freeze, publish or dispatch anything again. The first writer wins.
 *
 * <p><b>Interim hand-over.</b> The Sandbox contract still takes the source {@code files} in
 * the request body, while the desktop code lives in Git. Until the Sandbox accepts a
 * {@code {repo, sha}} reference, the files are read from the repository at the frozen sha
 * through {@link WorkspaceService} (so the same editor-root filter as the legacy route
 * applies) and sent through the existing evaluation path. A failed hand-over leaves the
 * attempt frozen and is reported in {@link AssessmentSubmitResult#dispatchStatus()}; the
 * existing correction sweeper re-reads the delivered solution at the stored sha. No new
 * retry machinery or outbox is introduced here.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class AssessmentSubmitService {

    /** Largest number of files of a delivery handed to the Sandbox. */
    static final int MAX_FILES = 500;

    /** Largest total size, in UTF-8 bytes, of the files of a delivery handed to the Sandbox. */
    static final long MAX_TOTAL_BYTES = 5L * 1024 * 1024;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Reads the live head of the delivery branch and the tree at a sha. */
    private final WorkspaceService workspace;

    /** Freeze and dispatch steps shared with the legacy submit route. */
    private final SubmitService submits;

    /** Where the session events go. */
    private final SessionEvents events;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Closes the SQL attempts whose answer is a file of the repository; null when the SQL module is absent. */
    private SqlGitSubmissionService sqlGitSubmissions;

    /** Times the phases of the submit; log-only until the Spring timings are wired. */
    private ProvisioningTimings timings = ProvisioningTimings.logOnly();

    /** Reads the usage budget counters of the attempt; null when the assistant module is not wired. */
    private AssistantBudgetReader budgets;

    /** The automatic Desktop submission at the deadline; null in isolated tests. */
    private DeadlineUploadClaimService deadlineUploads;

    /**
     * Creates the service.
     * @param attemptRepository attempts of the students
     * @param workspaceService reads the head and the tree of the delivery branch
     * @param submitService freeze and dispatch steps shared with the legacy route
     * @param sessionEvents where the session events go
     * @param assessmentProperties module configuration
     */
    public AssessmentSubmitService(AttemptJpaRepository attemptRepository, WorkspaceService workspaceService,
            SubmitService submitService, SessionEvents sessionEvents, AssessmentProperties assessmentProperties) {
        this.attempts = attemptRepository;
        this.workspace = workspaceService;
        this.submits = submitService;
        this.events = sessionEvents;
        this.properties = assessmentProperties;
    }

    /**
     * Wires the close of the SQL attempts answered in Git. Optional so isolated tests can build this service
     * without the SQL module.
     * @param submissions the close of those attempts
     */
    @Autowired(required = false)
    public void setSqlGitSubmissions(SqlGitSubmissionService submissions) {
        this.sqlGitSubmissions = submissions;
    }

    /**
     * Wires the phase timings of the submit, which say where its seconds go (finding B-017). Without them the
     * phases run untimed. It is an optional setter instead of a constructor parameter on purpose: the class is
     * built by hand in many tests, and timing is cross-cutting, so no test constructor has to change for it.
     * @param phaseTimings the timings of the provisioning flows
     */
    @Autowired(required = false)
    public void setTimings(ProvisioningTimings phaseTimings) {
        this.timings = phaseTimings;
    }

    /**
     * Wires the reader of the assistant usage budget, so the answer carries what the attempt used. Optional so
     * isolated tests can build this service without it.
     * @param reader the reader
     */
    @Autowired(required = false)
    public void setBudgets(AssistantBudgetReader reader) {
        this.budgets = reader;
    }

    /**
     * Wires the automatic Desktop submission at the deadline, which owns the delivery of an opted-in attempt once
     * its deadline passed. Optional so isolated tests can build this service without it.
     * @param uploads the deadline upload authority
     */
    @Autowired(required = false)
    public void setDeadlineUploads(DeadlineUploadClaimService uploads) {
        this.deadlineUploads = uploads;
    }

    /**
     * Submits the attempt of an authenticated session.
     * @param principal the session the token filter authenticated
     * @param attemptId the attempt of the path
     * @return the freeze of the attempt
     * @throws AssessmentDisabledException when the assessment environment is off
     * @throws AssessmentAccessDeniedException when the attempt is not the one of the session or does not exist
     * @throws SubmissionHeadUnavailableException when the delivery branch has no commit
     * @throws SubmissionTooLargeException when the tree is beyond the bounds of the hand-over
     * @throws ProviderTransientException when the tree of the head reads back empty
     */
    public AssessmentSubmitResult submit(SessionPrincipal principal, String attemptId) {
        if (!properties.enabled()) {
            throw new AssessmentDisabledException();
        }
        if (!principal.attemptId().equals(attemptId)) {
            throw new AssessmentAccessDeniedException();
        }
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(AssessmentAccessDeniedException::new);
        if (!attempt.isWorkspaceReady()) {
            throw new WorkspaceNotReadyException(attemptId, attempt.getProvisioningStatus());
        }
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            return withBudget(existingFreeze(attempt), attempt);
        }
        if (deadlineUploads != null && deadlineUploads.blocksManualSubmit(attempt)) {
            // From the deadline on, the deadline freeze alone decides what an opted-in attempt delivers: a manual
            // freeze here could pick a different ref. Its receipt is returned by this route once it exists.
            throw new AttemptNotActiveException();
        }
        String head = timed("resolve_head", attemptId, () -> workspace.resolveDeliveryHeadSha(attemptId))
                .orElseThrow(SubmissionHeadUnavailableException::new);
        if (attempt.answersInGitWithPinnedKey()) {
            return submitSqlGit(principal, attempt, head);
        }
        List<WorkspaceFile> frozenFiles = timed("read_files", attemptId,
                () -> workspace.getFilesForAttempt(attemptId, head));
        requireBounded(attemptId, head, frozenFiles);
        Instant frozenAt;
        try {
            frozenAt = timed("freeze", attemptId, () -> submits.freezeDelivery(attemptId, head));
        } catch (AttemptAlreadyExecutedException lostRace) {
            AttemptEntity raced = attempts.findById(attemptId).orElseThrow(AssessmentAccessDeniedException::new);
            return withBudget(existingFreeze(raced), raced);
        }
        events.append(principal.sessionId(), SessionEventTypes.ATTEMPT_FROZEN,
                Map.of("mode", AssessmentSubmitResult.MODE_MANUAL, "submittedSha", head, "frozenAt", frozenAt));
        return withBudget(new AssessmentSubmitResult(attemptId, head, AssessmentSubmitResult.MODE_MANUAL, frozenAt,
                false, dispatch(attemptId, frozenFiles, frozenAt)), attempt);
    }

    // The counters are final once the attempt is frozen: no step enters after the freeze.
    // Also tells whether the delivery was recorded after the academic deadline, so the desktop can say it is late.
    private AssessmentSubmitResult withBudget(AssessmentSubmitResult result, AttemptEntity attempt) {
        boolean late = attempt.getDeadline() != null && result.frozenAt() != null
                && result.frozenAt().isAfter(attempt.getDeadline());
        AssessmentSubmitResult dated = result.withLate(late);
        return budgets == null ? dated : dated.withBudget(budgets.of(attempt).orElse(null));
    }

    // SQL is not dispatched to the Sandbox as a tree: the commit is frozen, the answer snapshot is taken and graded.
    private AssessmentSubmitResult submitSqlGit(SessionPrincipal principal, AttemptEntity attempt, String head) {
        if (sqlGitSubmissions == null) {
            throw new IllegalStateException("SQL attempts are not available");
        }
        Instant frozenAt;
        try {
            frozenAt = sqlGitSubmissions.submit(attempt, head);
        } catch (AttemptAlreadyExecutedException lostRace) {
            AttemptEntity raced = attempts.findById(attempt.getId()).orElseThrow(AssessmentAccessDeniedException::new);
            return withBudget(existingFreeze(raced), raced);
        }
        events.append(principal.sessionId(), SessionEventTypes.ATTEMPT_FROZEN,
                Map.of("mode", AssessmentSubmitResult.MODE_MANUAL, "submittedSha", head, "frozenAt", frozenAt));
        return withBudget(new AssessmentSubmitResult(attempt.getId(), head, AssessmentSubmitResult.MODE_MANUAL,
                frozenAt, false, null), attempt);
    }

    private <T> T timed(String phase, String attemptId, java.util.function.Supplier<T> action) {
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_SUBMIT, phase, attemptId, action);
    }

    private String dispatch(String attemptId, List<WorkspaceFile> frozenFiles, Instant frozenAt) {
        try {
            AttemptExecutionResponse execution = timed("dispatch", attemptId,
                    () -> submits.dispatchFrozen(attemptId, frozenFiles, frozenAt));
            return execution.getStatus() == null ? null : execution.getStatus().name();
        } catch (RuntimeException failure) {
            log.warn("The frozen tree of attempt {} could not be handed to the sandbox; the attempt stays frozen: {}",
                    attemptId, failure.getClass().getSimpleName());
            return AssessmentSubmitResult.DISPATCH_FAILED;
        }
    }

    private static AssessmentSubmitResult existingFreeze(AttemptEntity attempt) {
        String mode = attempt.isFrozenByDeadline() ? AssessmentSubmitResult.MODE_AUTO_DEADLINE
                : AssessmentSubmitResult.MODE_MANUAL;
        return new AssessmentSubmitResult(attempt.getId(), attempt.getSubmittedSha(), mode,
                attempt.getSubmissionDatetime(), true, null);
    }

    private static void requireBounded(String attemptId, String head, List<WorkspaceFile> files) {
        if (files.isEmpty()) {
            throw new ProviderTransientException("The tree of attempt " + attemptId + " at commit " + head
                    + " came back empty");
        }
        long bytes = 0;
        for (WorkspaceFile file : files) {
            bytes += file.content() == null ? 0 : file.content().getBytes(StandardCharsets.UTF_8).length;
        }
        if (files.size() > MAX_FILES || bytes > MAX_TOTAL_BYTES) {
            throw new SubmissionTooLargeException();
        }
    }
}
