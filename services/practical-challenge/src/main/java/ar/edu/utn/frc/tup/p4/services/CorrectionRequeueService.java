package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionRequeueResponse;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionHasSandboxRunException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionNotRequeueableException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import ar.edu.utn.frc.tup.p4.sandbox.SandboxRegradeClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Lets a teacher put a correction that ended without a grade a retry can repair (an {@code ERROR} with the
 * {@code RETRY_EXHAUSTED} reason, typically after a long sandbox outage, or with
 * {@code WEB_STACK_NOT_DISPATCHABLE}, once the web chain is enabled) back in the retry queue.
 * The teacher has to teach the attempt's course, the same rule as the other protected reads of an
 * attempt. It is not transactional on purpose: confirming a teaching assignment calls the course
 * source over HTTP, so the authorization happens before, and outside, the short transaction of the
 * {@link PartialCorrectionStore} that changes the correction.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CorrectionRequeueService {

    /**
     * Stored attempts.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Stored corrections.
     */
    private final EngineCorrectionJpaRepository correctionRepository;

    /**
     * Read policy of an attempt: here, an assigned teacher of its course.
     */
    private final AttemptReadAccessPolicy accessPolicy;

    /**
     * Writes the requeue in a transaction of its own.
     */
    private final PartialCorrectionStore store;

    /**
     * Asks the sandbox for a new run of a failed execution.
     */
    private final SandboxRegradeClient regradeClient;

    /**
     * Puts a given-up correction back in the retry queue.
     * @param attemptId the attempt the correction belongs to
     * @param correctionId the correction to requeue
     * @param teacherId the id of the authenticated teacher
     * @return the correction, waiting again; {@code requeued} is false if it already was
     * @throws AttemptNotFoundException if the attempt does not exist
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException
     *         if the teacher does not teach the attempt's course
     * @throws CorrectionNotFoundException if the correction does not exist or is not of that attempt
     * @throws CorrectionNotRequeueableException if the correction is not an {@code ERROR} a retry can
     *         repair ({@code RETRY_EXHAUSTED} or {@code WEB_STACK_NOT_DISPATCHABLE})
     */
    public CorrectionRequeueResponse requeue(String attemptId, UUID correctionId, String teacherId) {
        AttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        accessPolicy.authorizeAssignedTeacher(attempt, teacherId);
        EngineCorrectionEntity correction = correctionRepository.findByIdAndAttemptId(correctionId, attemptId)
                .orElseThrow(() -> new CorrectionNotFoundException(attemptId));
        Optional<PartialCorrectionStore.RegradeTarget> regrade = store.findRegradeTarget(correctionId);
        if (regrade.isPresent()) {
            return regradeAndReopen(attemptId, correctionId, regrade.get());
        }
        return switch (requeueOnce(correctionId)) {
            case REQUEUED -> answer(attemptId, correctionId, true);
            case ALREADY_QUEUED -> answer(attemptId, correctionId, false);
            case NOT_REQUEUEABLE -> throw notRequeueable(correctionId, correction);
        };
    }

    /**
     * Asks the sandbox for a new run of the correction's execution and leaves the correction pending, so the
     * event of the new run is accepted. The sandbox is called first, outside any transaction, with a key that
     * is stable for this requeue and changes with the next one: a retry after a failure of the local write
     * replays the same regrade instead of asking for another. It does not consume an attempt.
     * @param attemptId the attempt of the correction
     * @param correctionId the failed correction
     * @param target the run to regrade and the key of this requeue
     * @return the correction, waiting again
     * @throws CorrectionHasSandboxRunException if the sandbox refuses the regrade for good
     */
    private CorrectionRequeueResponse regradeAndReopen(String attemptId, UUID correctionId,
            PartialCorrectionStore.RegradeTarget target) {
        try {
            regradeClient.regrade(target.runId(), target.idempotencyKey());
        } catch (SandboxRejectedException refused) {
            CorrectionHasSandboxRunException failure =
                    new CorrectionHasSandboxRunException(correctionId.toString(), target.runId());
            failure.initCause(refused);
            throw failure;
        }
        try {
            store.reopenAfterRegrade(correctionId, Instant.now());
        } catch (OptimisticLockingFailureException lostTheRace) {
            store.reopenAfterRegrade(correctionId, Instant.now());
        }
        return answer(attemptId, correctionId, true);
    }

    /**
     * Asks the store to requeue. If the sweeper or the sandbox listener changed the correction at the same
     * moment, the write that lost fails; asking once more sees the state they left, which is then answered
     * like any other request (already waiting, or not requeueable).
     * @param correctionId the correction to requeue
     * @return what came of the request
     */
    private PartialCorrectionStore.RequeueResult requeueOnce(UUID correctionId) {
        try {
            return store.requeue(correctionId, Instant.now());
        } catch (OptimisticLockingFailureException lostTheRace) {
            return store.requeue(correctionId, Instant.now());
        }
    }

    private CorrectionRequeueResponse answer(String attemptId, UUID correctionId, boolean requeued) {
        return CorrectionRequeueResponse.builder().attemptId(attemptId).correctionId(correctionId)
                .status(EngineCorrectionStatus.PARTIAL.name()).requeued(requeued).build();
    }

    private CorrectionNotRequeueableException notRequeueable(UUID correctionId, EngineCorrectionEntity read) {
        // Re-read: between the first read and the failed requeue another writer may have changed it.
        EngineCorrectionEntity current = correctionRepository.findById(correctionId).orElse(read);
        return new CorrectionNotRequeueableException(correctionId.toString(), current.getStatus().name(),
                current.getReason() == null ? null : current.getReason().name());
    }
}
