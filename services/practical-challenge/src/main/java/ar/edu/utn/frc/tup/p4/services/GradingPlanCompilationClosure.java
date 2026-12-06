package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Closes an original plan attempt whose frozen delivery does not compile.
 *
 * <p>A compilation failure is decided before any criterion exists: no plan run, item, criterion
 * score or minimum is produced, so the global plan arithmetic never applies. The attempt closes
 * with the existing deterministic zero and its student-facing compilation feedback, and the fact
 * reaches the Motor through the plan's own announcement: the minimum constraint is published as
 * absent because nothing was measured, never as satisfied or failed.
 *
 * <p>The evidence is the raw runner outcome retained with the execution. The closure rewrites the
 * feedback of the exposed correction from that fact only when the stored row has none, so a
 * richer stored feedback (static findings) is preserved. A replay returns the same closure and
 * never announces a second time.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanCompilationClosure {

    /** Attempt lock always precedes its plan work. */
    private final AttemptJpaRepository attempts;
    /** Frozen submission execution and its retained outcome. */
    private final ExecutionJpaRepository executions;
    /** Existing correction feedback path. */
    private final EngineCorrectionJpaRepository corrections;
    /** Original plan ownership, created when the attempt was pinned. */
    private final GradingPlanAttemptPinJpaRepository pins;
    /** A compiled delivery owns a run; a compilation failure must not. */
    private final GradingPlanRunJpaRepository runs;
    /** Reuses the existing feedback text bound and JSON shape. */
    private final EngineCorrectionMapper mapper;
    /** Real durable outbox, not the legacy component callback. */
    private final MotorCorrectionPublisher motor;
    /** Fresh managed state under the attempt lock. */
    private final EntityManager em;

    /**
     * Publishes the deterministic closure of a confirmed compilation failure.
     * @param attemptId pinned attempt
     * @param executionId exact frozen SUBMIT execution
     * @return true when this call announced the closure, false on replay
     */
    @Transactional
    public boolean close(String attemptId, UUID executionId) {
        var attempt = attempts.findByIdWithChallengeForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        em.refresh(attempt);
        if (pins.findById(attemptId).isEmpty()) {
            throw conflict("Only an attempt with an original plan pin closes as a compilation failure");
        }
        var execution = executions.findById(executionId)
                .filter(value -> attemptId.equals(value.getAttempt().getId()))
                .filter(value -> value.getType() == ExecutionType.SUBMIT)
                .filter(value -> value.getStatus() == ExecutionStatus.DONE)
                .orElseThrow(() -> conflict("The original frozen submission is unavailable"));
        var correction = corrections.findByExecutionId(executionId)
                .filter(value -> value.getStatus() == EngineCorrectionStatus.NO_COMPILE)
                .filter(value -> !value.isEvidenceOnly())
                .filter(value -> value.getReason() == CorrectionReason.STUDENT_NO_COMPILE)
                .orElseThrow(() -> conflict("Only a confirmed student compilation failure closes the plan"));
        if (runs.findByAttemptId(attemptId).isPresent()) {
            throw conflict("A delivery with an original plan run cannot close as a compilation failure");
        }
        retainFeedback(correction, execution.getRunnerResult());
        return motor.publishPlanCompilationFailure(attemptId, correction.getId());
    }

    /**
     * Writes the compiler evidence only when the stored correction carries no structured feedback.
     * @param correction exposed compilation correction
     * @param storedRunnerResult raw outcome retained with the execution, or null
     */
    private void retainFeedback(EngineCorrectionEntity correction, String storedRunnerResult) {
        if (correction.getFeedbackItems() != null && !correction.getFeedbackItems().isBlank()) {
            return;
        }
        CompilationFailureFeedback.of(StoredRunnerResult.read(storedRunnerResult).orElse(null))
                .ifPresent(items -> correction.applyFeedback(text(items), mapper.feedbackItemsJson(items),
                        CorrectionReason.STUDENT_NO_COMPILE));
    }

    private static String text(List<FeedbackItem> items) {
        return String.join("\n", items.stream().map(FeedbackItem::message).toList());
    }

    private static GradingPlanConflictException conflict(String message) {
        return new GradingPlanConflictException(message);
    }
}
