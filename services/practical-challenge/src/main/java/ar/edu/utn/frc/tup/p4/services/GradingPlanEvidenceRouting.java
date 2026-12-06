package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;

/**
 * What the committed evidence of one frozen delivery allows.
 *
 * <p>A finished submission alone is not evidence: the internal correction decides whether the
 * student's code compiled. A confirmed compilation failure is a student outcome that closes the
 * attempt and must never own a plan run, while a graded delivery is the only one an automatic plan
 * may be allocated from. Both the event-driven route and the recovery scan read this rule, so a
 * lost callback cannot route the same evidence differently.
 */
@SuppressWarnings("PMD.CommentSize")
final class GradingPlanEvidenceRouting {

    private GradingPlanEvidenceRouting() {
        throw new AssertionError("Cannot instantiate GradingPlanEvidenceRouting");
    }

    /**
     * Reads the route of the committed evidence of one execution.
     * @param execution finished execution of the attempt, or null
     * @param correction stored correction of that execution, or null
     * @return the route the evidence allows, never a score
     */
    static Route of(ExecutionEntity execution, EngineCorrectionEntity correction) {
        if (execution == null || execution.getType() != ExecutionType.SUBMIT
                || execution.getStatus() != ExecutionStatus.DONE || correction == null) {
            return Route.WAIT;
        }
        if (correction.getStatus() == EngineCorrectionStatus.NO_COMPILE && !correction.isEvidenceOnly()) {
            return Route.COMPILATION_FAILURE;
        }
        if (correction.getStatus() == EngineCorrectionStatus.COMPLETED && correction.isEvidenceOnly()) {
            return Route.COMPILED;
        }
        return Route.WAIT;
    }

    /** Routes of the committed evidence; none of them is an academic result. */
    enum Route {
        /** Nothing routable was committed yet: a later pass reads the same evidence again. */
        WAIT,
        /** The student's delivery does not compile: it closes through the plan's own announcer. */
        COMPILATION_FAILURE,
        /** A graded delivery owns the durable plan run. */
        COMPILED
    }
}
