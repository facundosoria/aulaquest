package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;

/**
 * Allocates the durable run for a frozen plan delivery whose committed evidence handoff was lost.
 *
 * <p>The event that normally captures the run runs after the sandbox evidence commits and only logs
 * its failure, so a transient error would leave the attempt pinned and ungraded forever. This scan
 * reuses the same evidence route as the event itself: a graded delivery allocates the run through
 * the idempotent allocation, which returns the existing run, refuses a different delivery and
 * validates the frozen requirements again, while a confirmed compilation failure closes through the
 * plan's own announcer instead of owning a run. A delivery whose correction has not committed yet is
 * left for a later pass. It never claims work, calls a model or publishes a grade.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanRunRecovery {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Original pins, the only owner of a plan run. */
    private final GradingPlanAttemptPinJpaRepository pins;
    /** Idempotent allocation boundary. */
    private final GradingPlanRunService runs;
    /** Frozen submission executions, never a later re-run. */
    private final ExecutionJpaRepository executions;
    /** Committed evidence, which decides between a run and a compilation closure. */
    private final EngineCorrectionJpaRepository corrections;
    /** Deterministic closure of a delivery that does not compile. */
    private final GradingPlanCompilationClosure compilationFailures;
    /** Allocation instant; scheduling stays testable. */
    private final Clock clock;

    /**
     * Routes at most one bounded batch of missing runs, isolating each attempt.
     * @param batch maximum attempts per pass
     * @return number of attempts whose run was allocated now
     */
    public int reconcile(int batch) {
        if (batch < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Recovery batch size must be positive");
        }
        int allocated = 0;
        for (String attemptId : pins.findFrozenAttemptsWithoutRun(PageRequest.of(0, batch))) {
            try {
                allocated += route(attemptId);
            } catch (RuntimeException failure) {
                log.warn("GRADING_PLAN_RUN_RECOVERY_DEFERRED attemptId={} ({})",
                        attemptId, failure.getClass().getSimpleName());
            }
        }
        return allocated;
    }

    /**
     * Applies the same committed-evidence route as the lost handoff.
     * @param attemptId pinned attempt without an original run
     * @return one when a run was allocated, zero for a closure or a delivery that is not committed yet
     */
    private int route(String attemptId) {
        var execution = executions.findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
                attemptId, ExecutionType.SUBMIT, ExecutionStatus.DONE);
        if (execution.isEmpty()) {
            return 0;
        }
        var finished = execution.orElseThrow();
        var correction = corrections.findByExecutionId(finished.getId()).orElse(null);
        return switch (GradingPlanEvidenceRouting.of(finished, correction)) {
            case COMPILED -> {
                runs.start(attemptId, finished.getId(), clock.instant());
                yield 1;
            }
            case COMPILATION_FAILURE -> {
                compilationFailures.close(attemptId, finished.getId());
                yield 0;
            }
            case WAIT -> 0;
        };
    }
}
