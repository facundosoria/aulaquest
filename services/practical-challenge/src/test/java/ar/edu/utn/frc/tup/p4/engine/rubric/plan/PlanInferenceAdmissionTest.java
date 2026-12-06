package ar.edu.utn.frc.tup.p4.engine.rubric.plan;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The plan LLM reservation gates: live authority plus the pinned version as the budget. */
class PlanInferenceAdmissionTest {

    private final PlanInferenceAdmission admission = new PlanInferenceAdmission();

    @Test
    void aConfirmedDisablementGoesToTheTeacherInsteadOfReserving() {
        assertThat(decide(true, AiPermission.DISABLED, 2, 0)).isEqualTo(PlanInferenceAdmission.Admission.TEACHER_REVIEW);
    }

    @Test
    void anUnknownPermissionWaitsAndNeverAssumesItIsGranted() {
        assertThat(decide(true, AiPermission.UNAVAILABLE, 2, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.WAIT_FOR_PERMISSION);
        assertThat(decide(true, null, 2, 0)).isEqualTo(PlanInferenceAdmission.Admission.WAIT_FOR_PERMISSION);
    }

    @Test
    void aSwitchedOffPracticalCourseGoesToTheTeacher() {
        assertThat(decide(false, AiPermission.ENABLED, 2, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.TEACHER_REVIEW);
    }

    @Test
    void anAttemptThatIsNotPinnedToModelInferenceCannotReserveAPlanOperation() {
        assertThat(admission.decide(GradingEvaluator.INTERNAL, true, AiPermission.ENABLED, 2, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.NOT_APPLICABLE);
    }

    @Test
    void thePinnedPlanAuthorisesOneOperationPerLlmCriterion() {
        assertThat(decide(true, AiPermission.ENABLED, 2, 0)).isEqualTo(PlanInferenceAdmission.Admission.READY);
        assertThat(decide(true, AiPermission.ENABLED, 2, 1)).isEqualTo(PlanInferenceAdmission.Admission.READY);
        assertThat(decide(true, AiPermission.ENABLED, 2, 2))
                .isEqualTo(PlanInferenceAdmission.Admission.BUDGET_EXHAUSTED);
    }

    @Test
    void aPinnedPlanWithoutAnAuthorisedOperationNeverReserves() {
        assertThat(decide(true, AiPermission.ENABLED, 0, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.BUDGET_EXHAUSTED);
    }

    @Test
    void permissionIsCheckedBeforeAnyBudgetIsSpent() {
        assertThat(decide(false, AiPermission.UNAVAILABLE, 2, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.WAIT_FOR_PERMISSION);
        assertThat(decide(false, AiPermission.DISABLED, 2, 0))
                .isEqualTo(PlanInferenceAdmission.Admission.TEACHER_REVIEW);
    }

    private PlanInferenceAdmission.Admission decide(boolean practicalSwitchEnabled, AiPermission permission,
            int authorized, long reserved) {
        return admission.decide(GradingEvaluator.LLM, practicalSwitchEnabled, permission, authorized, reserved);
    }
}
