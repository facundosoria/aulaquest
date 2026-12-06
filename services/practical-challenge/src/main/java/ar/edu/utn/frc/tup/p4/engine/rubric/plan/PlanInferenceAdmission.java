package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingActivation;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;

/**
 * Decides whether one original plan operation may be reserved now.
 *
 * <p>It adds no gate of its own: the live permission and practical switch are decided by
 * {@link RepositoryGradingActivation}, and this type only turns its answer into the reservation
 * consequence. An unknown permission waits, a confirmed disablement goes to the teacher, and the
 * pinned version is the whole spending authorisation: one approved LLM criterion is one operation,
 * counted in the existing inference ledger, so more operations than criteria are never reserved.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class PlanInferenceAdmission {

    /** Shared live permission, switch and evaluator policy. */
    private final RepositoryGradingActivation activation = new RepositoryGradingActivation();

    /**
     * Decides the next permitted action for one operation of the original plan.
     * @param evaluator evaluator pinned at attempt insertion
     * @param practicalSwitchEnabled practical switch frozen with the attempt
     * @param permission current authoritative master permission
     * @param authorizedOperations LLM criteria of the pinned plan version
     * @param reservedOperations operations already allocated in the inference ledger for the run
     * @return the reservation consequence, never a grade
     */
    public Admission decide(GradingEvaluator evaluator, boolean practicalSwitchEnabled, AiPermission permission,
            int authorizedOperations, long reservedOperations) {
        return switch (activation.decide(evaluator, practicalSwitchEnabled, permission)) {
            case INTERNAL_EVALUATION -> Admission.NOT_APPLICABLE;
            case WAIT_FOR_PERMISSION -> Admission.WAIT_FOR_PERMISSION;
            case TEACHER_REVIEW -> Admission.TEACHER_REVIEW;
            case READY_FOR_INFERENCE -> withinBudget(authorizedOperations, reservedOperations);
        };
    }

    /**
     * The frozen plan is the budget: with no authorised criterion, or with every criterion already
     * allocated, no further operation may be reserved.
     * @param authorizedOperations LLM criteria of the pinned plan version
     * @param reservedOperations operations already allocated for the run
     * @return ready, or the exhausted budget
     */
    private static Admission withinBudget(int authorizedOperations, long reservedOperations) {
        if (authorizedOperations <= 0 || reservedOperations >= authorizedOperations) {
            return Admission.BUDGET_EXHAUSTED;
        }
        return Admission.READY;
    }

    /** Reservation consequences; none of them is an academic result. */
    public enum Admission {
        /** The attempt is not pinned to model inference; a plan operation cannot exist. */
        NOT_APPLICABLE,
        /** Master permission cannot be established: keep waiting without reserving or assuming access. */
        WAIT_FOR_PERMISSION,
        /** Confirmed disablement or a switched-off practical course: the teacher decides. */
        TEACHER_REVIEW,
        /** No authorised operation remains: the teacher resolves the incomplete plan. */
        BUDGET_EXHAUSTED,
        /** All conditions hold; the original operation may be allocated in the ledger. */
        READY
    }
}
