package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Routes an attempt after its internal correction stored the sandbox evidence.
 *
 * <p>The internal pipeline is the only writer of the execution and its test outcomes, so an
 * LLM attempt still needs that correction as evidence. Marking it {@code evidence_only}
 * keeps it out of the student and Motor reads, while the evaluator can still use it. No
 * path publishes an internal grade for an LLM attempt.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RepositoryGradingRouteTrigger {

    /** Resolves the attempt that owns a finished sandbox run. */
    private final ExecutionJpaRepository executions;
    /** Marks the evidence correction so it is never read as a grade. */
    private final EngineCorrectionJpaRepository corrections;
    /** Pinned evaluator and preparation. */
    private final RepositoryGradingRouter router;
    /** Original plan ownership, allocated by the frozen-delivery run. */
    private final GradingPlanRunService plans;
    /** Deterministic closure of an original plan attempt whose delivery does not compile. */
    private final GradingPlanCompilationClosure compilationFailures;
    /** Allocation instant of the plan run, so scheduling stays testable. */
    private final Clock clock;

    /**
     * Routes the attempt of a finished run, if it is pinned to the LLM evaluator.
     * @param sandboxExecutionId finished sandbox run
     * @return the routing action, empty when the run or the attempt is unknown
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public RepositoryGradingDispatchPolicy.Action afterInternalCorrection(String sandboxExecutionId) {
        var execution = executionOf(sandboxExecutionId);
        if (execution == null || execution.getAttempt() == null) {
            return RepositoryGradingDispatchPolicy.Action.INTERNAL_EVALUATION;
        }
        String attemptId = execution.getAttempt().getId();
        if (execution.getAttempt().getGradingEvaluator() != GradingEvaluator.LLM) {
            return RepositoryGradingDispatchPolicy.Action.INTERNAL_EVALUATION;
        }
        var correction = corrections.findByExecutionId(execution.getId()).orElse(null);
        var route = GradingPlanEvidenceRouting.of(execution, correction);
        if (route == GradingPlanEvidenceRouting.Route.WAIT) {
            return RepositoryGradingDispatchPolicy.Action.WAIT_FOR_SANDBOX;
        }
        if (plans.includes(attemptId)) {
            if (route == GradingPlanEvidenceRouting.Route.COMPILATION_FAILURE) {
                compilationFailures.close(attemptId, execution.getId());
                return RepositoryGradingDispatchPolicy.Action.PLAN_COMPILATION_FAILED;
            }
            plans.start(attemptId, execution.getId(), clock.instant());
            return RepositoryGradingDispatchPolicy.Action.PLAN_RUN;
        }
        if (route == GradingPlanEvidenceRouting.Route.COMPILED) {
            UUID inferenceId = UUID.nameUUIDFromBytes(("practical-grading-v1:" + attemptId)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return router.route(attemptId, inferenceId).action();
        }
        return RepositoryGradingDispatchPolicy.Action.WAIT_FOR_SANDBOX;
    }

    /**
     * A run id can own several executions of one attempt. The finished one carries the evidence:
     * the newest {@code DONE} execution of that attempt wins (see {@link EffectiveExecution}) and,
     * when none is done yet, the oldest one is read as before.
     * @param sandboxExecutionId the id of the run within the sandbox
     * @return the execution to route, or null when no execution carries the id
     */
    private ExecutionEntity executionOf(String sandboxExecutionId) {
        return EffectiveExecution.choose(
                executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(sandboxExecutionId), null)
                .orElse(null);
    }

    /**
     * Committed execution identity; never contains source or private feedback.
     * @param sandboxExecutionId id of the committed sandbox run
     */
    public record EvidenceReady(String sandboxExecutionId) { }
}
