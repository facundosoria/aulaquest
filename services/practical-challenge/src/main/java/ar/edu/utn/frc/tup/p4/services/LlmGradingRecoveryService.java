package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.TeacherNoticePort;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Durable scheduling and fenced claiming of correction recovery work.
 *
 * <p>Practical owns correction recovery: it decides the next action here and two replicas
 * can never handle the same action concurrently. The service never invokes a model, never
 * turns an unknown outcome into a re-dispatch and never fabricates a no-charge conclusion.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public class LlmGradingRecoveryService {

    /** A crashed worker loses its claim after this window. */
    private static final Duration CLAIM_WINDOW = Duration.ofMinutes(15);
    /** Hard upper bound for one batch, independent of configuration. */
    private static final int MAX_BATCH = 100;

    /** Shared inference rows and their atomic recovery updates. */
    private final LlmGradingInferenceJpaRepository inferences;

    /**
     * Schedules the next action of an inference, replacing any previous schedule.
     * @param inferenceId retained inference
     * @param action action to run later
     * @param at earliest eligible instant
     */
    @Transactional
    public void schedule(UUID inferenceId, GradingRecoveryAction action, Instant at) {
        var row = inferences.findByIdForUpdate(inferenceId)
                .orElseThrow(() -> new IllegalStateException("The grading inference is unavailable"));
        row.scheduleRecovery(action, at);
    }

    /**
     * Claims up to {@code limit} due actions for this worker.
     * @param now current instant
     * @param limit requested batch size, clamped to a safe maximum
     * @return actions this worker now owns
     */
    @Transactional
    public List<Claim> claimDue(Instant now, int limit) {
        int bounded = Math.max(1, Math.min(limit, MAX_BATCH));
        List<Claim> claimed = new ArrayList<>();
        for (UUID id : inferences.findDueRecoveryIds(now, PageRequest.of(0, bounded))) {
            UUID token = UUID.randomUUID();
            if (inferences.claimRecovery(id, token, now, now.plus(CLAIM_WINDOW)) == 1) {
                claimed.add(new Claim(id, token));
            }
        }
        return List.copyOf(claimed);
    }

    /**
     * Completes one claimed action, scheduling the next one or clearing the schedule. Rescheduling also
     * releases the claim, so a short wait (such as a poll a few seconds away) is not held back by the
     * claim window that only exists to recover from a crashed worker.
     * @param claim ownership returned by {@link #claimDue}
     * @param next next action, {@code NONE} to finish
     * @param nextAt earliest instant of the next action
     */
    @Transactional
    public void complete(Claim claim, GradingRecoveryAction next, Instant nextAt) {
        var row = inferences.findByIdForUpdate(claim.inferenceId())
                .orElseThrow(() -> new IllegalStateException("The grading inference is unavailable"));
        if (!claim.token().equals(row.getRecoveryClaimToken())) {
            throw new IllegalStateException("The recovery claim is no longer owned by this worker");
        }
        if (next == null || next == GradingRecoveryAction.NONE) {
            row.clearRecovery();
            return;
        }
        row.rescheduleRecovery(next, nextAt);
    }

    /**
     * Records the single teacher notice, even across replicas and restarts.
     * @param inferenceId retained inference
     * @param now notice instant
     * @return whether this call performed the notice
     */
    @Transactional
    public boolean notifyTeacherOnce(UUID inferenceId, Instant now) {
        return inferences.markTeacherNotifiedOnce(inferenceId, now) == 1;
    }

    /**
     * Delivers the notice at most once per successful send.
     *
     * <p>The durable mark is written before the send so two replicas never notify twice,
     * and reverted when the channel fails so a later tick retries. A crash between a
     * successful send and the commit can repeat the notice; that is preferred over losing it.
     * @param inferenceId retained inference
     * @param now notice instant
     * @param notice delivery channel
     * @return whether this call delivered the notice
     */
    @Transactional
    public boolean deliverTeacherNoticeOnce(UUID inferenceId, Instant now, TeacherNoticePort notice) {
        if (inferences.markTeacherNotifiedOnce(inferenceId, now) != 1) {
            return false;
        }
        try {
            notice.notifyTeacher(inferenceId);
            return true;
        } catch (RuntimeException failure) {
            inferences.clearTeacherNotice(inferenceId, now);
            throw failure;
        }
    }

    /**
     * Stops any scheduled automatic work once a teacher owns the correction.
     * @param attemptId attempt a teacher already corrected
     * @return whether a pending action was cancelled
     */
    @Transactional
    public boolean cancelForTeacher(String attemptId) {
        return inferences.cancelRecoveryForAttempt(attemptId) > 0;
    }

    /**
     * Schedules the next action unless a teacher already corrected the attempt.
     * @param inferenceId retained inference
     * @param action action to run later
     * @param at earliest eligible instant
     * @param teacherCorrected whether the attempt already has a teacher correction
     */
    @Transactional
    public void scheduleUnlessTeacherOwned(UUID inferenceId, GradingRecoveryAction action, Instant at,
            boolean teacherCorrected) {
        if (teacherCorrected) {
            var row = inferences.findByIdForUpdate(inferenceId)
                    .orElseThrow(() -> new IllegalStateException("The grading inference is unavailable"));
            row.clearRecovery();
            return;
        }
        schedule(inferenceId, action, at);
    }

    /**
     * Fenced ownership of one due action; the token is not a secret.
     * @param inferenceId retained inference
     * @param token claim token
     */
    public record Claim(UUID inferenceId, UUID token) {
    }
}
