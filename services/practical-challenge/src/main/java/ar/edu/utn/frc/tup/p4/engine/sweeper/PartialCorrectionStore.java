package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.CorrectionQueueMetrics;
import ar.edu.utn.frc.tup.p4.engine.NotGradedMetrics;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionHasSandboxRunException;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The database side of the sweeper, in short transactions of their own so
 * the calls to the sandbox never hold a connection. Every write re-reads the
 * correction and does nothing unless it is still partial (the entity enforces it), and the optimistic
 * lock version makes a write that lost the race against the listener fail
 * instead of overwrite it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PartialCorrectionStore {

    /**
     * Feedback stored with a correction that was given up.
     */
    private static final String GIVE_UP_FEEDBACK = "No se pudo completar la corrección: el sandbox nunca "
            + "devolvió un resultado. No fue calificada y la revisará un docente.";

    /**
     * Feedback stored with a correction the sandbox refused with an idempotency conflict.
     */
    private static final String CONFLICT_FEEDBACK = "No se pudo completar la corrección: el sandbox ya "
            + "tiene una ejecución de este intento con otro contenido, así que no se puede volver a enviar. "
            + "No fue calificada y la revisará un docente.";

    /**
     * Feedback stored with a correction that was never dispatched because its web stack could not travel.
     */
    private static final String NOT_DISPATCHABLE_FEEDBACK = "No se pudo completar la corrección: el desafío "
            + "usa un stack web y no se pudo enviarlo al sandbox, así que ejecutarlo como consola no iniciaría "
            + "el servicio. No fue calificada y la revisará un docente.";

    /**
     * Stored engine corrections.
     */
    private final EngineCorrectionJpaRepository correctionRepository;

    /**
     * Stored weights of the evaluation profiles.
     */
    private final ProfileDimensionWeightJpaRepository weightRepository;

    /**
     * Rebuilds the engine's rubric from the stored profile.
     */
    private final EvaluationProfileMapper profileMapper;

    /**
     * Tells Motor the correction is final.
     */
    private final MotorCorrectionPublisher motorPublisher;

    /**
     * Stored correction dimensions, closed when a correction is given up.
     */
    private final CorrectionDimensionJpaRepository dimensionRepository;

    /**
     * Gives a terminal state to the dimensions a given-up correction was waiting on.
     */
    private final EngineCorrectionMapper correctionMapper;

    /**
     * Closes the execution of a given-up correction.
     */
    private final ExecutionMapper executionMapper;

    /**
     * Registry the not-graded corrections are counted in, if the application has one.
     */
    private final ObjectProvider<MeterRegistry> meterRegistry;

    /**
     * Finds the partial corrections whose queue clock started before an instant, oldest first.
     * @param createdBefore the instant their queue clock (creation or last requeue) has to predate
     * @param limit how many to return at most
     * @return the runs to look at
     */
    @Transactional(readOnly = true)
    public List<PendingRun> findStale(Instant createdBefore, int limit) {
        return correctionRepository.findByStatusQueuedBefore(
                        EngineCorrectionStatus.PARTIAL, createdBefore, PageRequest.of(0, limit)).stream()
                .map(this::toRun)
                .toList();
    }


    /**
     * Reads the rubric of a partial correction. Only a re-dispatch needs it, so it
     * is read on demand instead of once per stale correction.
     * @param correctionId the partial correction
     * @return the rubric, or empty if the correction does not exist
     */
    @Transactional(readOnly = true)
    public Optional<EvaluationProfile> findProfile(UUID correctionId) {
        return correctionRepository.findById(correctionId)
                .map(EngineCorrectionEntity::getEvaluationProfile)
                .map(profile -> profileMapper.toProfile(profile,
                        weightRepository.findAllByEvaluationProfileId(profile.getId())));
    }

    /**
     * Reads the test reference captured before the first dispatch.
     * @param correctionId stored evaluation identifier
     * @return pinned tests, or null for an ordinary evaluation
     */
    @Transactional(readOnly = true)
    public String pinnedTests(UUID correctionId) {
        return correctionRepository.findById(correctionId)
                .map(EngineCorrectionEntity::getEvaluatedTestsCommitSha).orElse(null);
    }

    /**
     * Records that the solution was handed to the sandbox again. The id the
     * sandbox gave the new run is written only if the correction has none: an id
     * already there is never replaced, because that run may still deliver.
     * Nothing is recorded unless the correction is still partial.
     * @param correctionId the partial correction
     * @param newSandboxExecutionId the id the sandbox gave the new run, or {@code null} if it gave none
     */
    @Transactional
    public void recordRetry(UUID correctionId, String newSandboxExecutionId) {
        correctionRepository.findById(correctionId)
                .ifPresent(correction -> correction.recordRetry(newSandboxExecutionId));
    }

    /**
     * Gives a partial correction up and tells Motor, so it stops waiting. The
     * correction stays in the database as {@code ERROR} for the teacher to resolve.
     * This is the retry-exhaustion reason, so it is used when no run id came back
     * or the correction outlived its maximum age: a run the sandbox itself failed
     * is closed earlier, with the environment reason, through
     * {@link SandboxRunReconciler#finalizeTerminalFailure(PendingRun)}.
     * @param correctionId the partial correction
     * @return {@code true} if the correction was given up, {@code false} if it was not partial any more
     */
    @Transactional
    public boolean giveUp(UUID correctionId) {
        EngineCorrectionEntity correction = close(correctionId, GIVE_UP_FEEDBACK, CorrectionReason.RETRY_EXHAUSTED);
        if (correction == null) {
            return false;
        }
        CorrectionQueueMetrics.countGivenUp(meterRegistry);
        log.error("Correction {} of attempt {} (run {}) given up after {} retries ({}): the sandbox never "
                + "delivered a result. It needs the teacher's resolution; it can be requeued only if it has no "
                + "sandbox run.", correction.getId(), correction.getAttempt().getId(),
                correction.getExecution() == null ? null : correction.getExecution().getSandboxExecutionId(),
                correction.getRetryCount(), CorrectionReason.RETRY_EXHAUSTED);
        return true;
    }

    /**
     * Closes a partial correction because the sandbox answered {@code 409 SANDBOX_IDEMPOTENCY_CONFLICT} to its
     * dispatch: it already holds a run for the attempt with different content, which no retry can change. The
     * correction goes to {@code ERROR} with its own reason (not the generic retry exhaustion), Motor is told,
     * and it is counted apart. It cannot be requeued: the same dispatch would get the same answer.
     * @param correctionId the partial correction
     * @return {@code true} if the correction was closed, {@code false} if it was not partial any more
     */
    @Transactional
    public boolean closeOnIdempotencyConflict(UUID correctionId) {
        EngineCorrectionEntity correction = close(correctionId, CONFLICT_FEEDBACK,
                CorrectionReason.SANDBOX_IDEMPOTENCY_CONFLICT);
        if (correction == null) {
            return false;
        }
        CorrectionQueueMetrics.countIdempotencyConflict(meterRegistry);
        log.error("Correction {} of attempt {} closed ({}): the sandbox answered 409 SANDBOX_IDEMPOTENCY_CONFLICT, "
                + "it already holds a run for this attempt with different content. It needs a person; it is not "
                + "retried.", correction.getId(), correction.getAttempt().getId(),
                CorrectionReason.SANDBOX_IDEMPOTENCY_CONFLICT);
        return true;
    }

    /**
     * Closes a partial correction that will never be dispatched because the challenge declares a web stack and
     * the stack cannot travel: running it as a console would never start the service. No retry changes the
     * deployment flags or the publication, so the correction is closed at once with its own reason instead of
     * burning the sweeper retries. A teacher can requeue it after the web chain is enabled.
     * @param correctionId the partial correction
     * @return {@code true} if the correction was closed, {@code false} if it was not partial any more
     */
    @Transactional
    public boolean closeNotDispatchable(UUID correctionId) {
        EngineCorrectionEntity correction = close(correctionId, NOT_DISPATCHABLE_FEEDBACK,
                CorrectionReason.WEB_STACK_NOT_DISPATCHABLE);
        if (correction == null) {
            return false;
        }
        log.error("Correction {} of attempt {} closed ({}): the challenge declares a web stack and no component "
                + "stack could travel, so it is never run as a console. It needs the teacher's resolution; it can "
                + "be requeued once the web chain is enabled.", correction.getId(),
                correction.getAttempt().getId(), CorrectionReason.WEB_STACK_NOT_DISPATCHABLE);
        return true;
    }

    private EngineCorrectionEntity close(UUID correctionId, String feedback, CorrectionReason reason) {
        EngineCorrectionEntity correction = correctionRepository.findById(correctionId).orElse(null);
        if (correction == null || !correction.markError()) {
            return null;
        }
        correction.applyFeedback(feedback, reason);
        correctionMapper.markNotGraded(dimensionRepository.findAllByEngineCorrectionId(correction.getId()));
        executionMapper.closeNotGraded(correction.getExecution());
        String attemptId = correction.getAttempt().getId();
        motorPublisher.publish(attemptId, EngineCorrectionStatus.ERROR, null, correction.getId());
        NotGradedMetrics.record(meterRegistry, reason);
        return correction;
    }

    /**
     * What asking to put a correction back in the retry queue came to.
     */
    public enum RequeueResult {

        /**
         * The correction was {@code ERROR / RETRY_EXHAUSTED} and is {@code PARTIAL} again.
         */
        REQUEUED,

        /**
         * A previous request already put it back and it is still waiting: nothing changed.
         */
        ALREADY_QUEUED,

        /**
         * The correction is not in a state that can be requeued, or it does not exist.
         */
        NOT_REQUEUEABLE
    }

    /**
     * Puts a given-up correction back in the retry queue: it is {@code PARTIAL} again with its retries
     * from zero and its queue clock restarted, the dimensions and the execution that were closed wait for
     * the sandbox again, and the stored feedback and reason of the give-up are cleared. Only a correction whose
     * hand-over never reached the sandbox (no run id) can be requeued: the sandbox answers the same content with
     * the same run, in its final state, and never runs it again, so requeueing a correction that has a run could
     * only read that run again.
     * Idempotent: asking again while it is still waiting changes nothing. Nothing is announced to
     * Motor here; it is told again when the correction reaches its next final state.
     * @param correctionId the correction to requeue
     * @param now the instant of the request, which restarts the queue clock
     * @return what came of it
     * @throws CorrectionHasSandboxRunException if the correction was given up but already has a sandbox run
     */
    @Transactional
    public RequeueResult requeue(UUID correctionId, Instant now) {
        EngineCorrectionEntity correction = correctionRepository.findById(correctionId).orElse(null);
        if (correction == null) {
            return RequeueResult.NOT_REQUEUEABLE;
        }
        if (correction.isRequeued()) {
            return RequeueResult.ALREADY_QUEUED;
        }
        if (!correction.isGivenUpForLackOfAnswer()) {
            return RequeueResult.NOT_REQUEUEABLE;
        }
        String runId = correction.getExecution() == null ? null : correction.getExecution().getSandboxExecutionId();
        if (runId != null) {
            throw new CorrectionHasSandboxRunException(correctionId.toString(), runId);
        }
        correction.requeue(now);
        correctionMapper.markPendingSandbox(dimensionRepository.findAllByEngineCorrectionId(correction.getId()));
        executionMapper.reopen(correction.getExecution());
        CorrectionQueueMetrics.countRequeued(meterRegistry);
        log.warn("Correction {} of attempt {} (run {}) put back in the retry queue by a teacher",
                correction.getId(), correction.getAttempt().getId(),
                correction.getExecution() == null ? null : correction.getExecution().getSandboxExecutionId());
        return RequeueResult.REQUEUED;
    }

    /**
     * What a sandbox regrade of a failed correction needs.
     * @param runId the sandbox run (execution id) to regrade
     * @param idempotencyKey key for the regrade: the correction plus the instant of its last requeue, so
     *        it is stable for one requeue (retries replay it) and changes once a regrade reopened the correction
     */
    public record RegradeTarget(String runId, String idempotencyKey) {
    }

    /**
     * Reads the regrade data of a correction, if a regrade can reopen it.
     * @param correctionId the correction
     * @return the run and the key, or empty if the correction is not a failed one with a sandbox run
     */
    @Transactional(readOnly = true)
    public Optional<RegradeTarget> findRegradeTarget(UUID correctionId) {
        return correctionRepository.findById(correctionId)
                .filter(EngineCorrectionEntity::isReopenableByRegrade)
                .map(correction -> new RegradeTarget(correction.getExecution().getSandboxExecutionId(),
                        "regrade-" + correction.getId() + "-"
                                + (correction.getQueuedAt() == null ? 0 : correction.getQueuedAt().toEpochMilli())));
    }

    /**
     * Leaves a failed correction pending again, once the sandbox accepted a regrade of its run, so the
     * {@code ExecutionCompleted} of the new run finds it partial. Same effects on the dimensions and the
     * execution as {@link #requeue(UUID, Instant)}; the run id is kept because the regrade runs under it.
     * Nothing is changed unless the correction can still be reopened by a regrade.
     * @param correctionId the correction to reopen
     * @param now the instant of the request, which restarts the queue clock
     * @return {@code true} if it was reopened, {@code false} if it was not in a state a regrade can reopen
     */
    @Transactional
    public boolean reopenAfterRegrade(UUID correctionId, Instant now) {
        EngineCorrectionEntity correction = correctionRepository.findById(correctionId).orElse(null);
        if (correction == null || !correction.reopenForRegrade(now)) {
            return false;
        }
        correctionMapper.markPendingSandbox(dimensionRepository.findAllByEngineCorrectionId(correction.getId()));
        executionMapper.reopen(correction.getExecution());
        CorrectionQueueMetrics.countRequeued(meterRegistry);
        log.warn("Correction {} of attempt {} (run {}) reopened for a sandbox regrade by a teacher",
                correction.getId(), correction.getAttempt().getId(), correction.getExecution().getSandboxExecutionId());
        return true;
    }

    private PendingRun toRun(EngineCorrectionEntity correction) {
        return new PendingRun(correction.getId(), correction.getAttempt().getId(),
                correction.getExecution() == null ? null : correction.getExecution().getSandboxExecutionId(),
                correction.getRetryCount(), correction.queueClockStart());
    }
}
