package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanFacts;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.PlanRunItem;

import ar.edu.utn.frc.tup.p4.services.GradingPlanRunService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The grade of a retest of an attempt graded by a plan: the deterministic criteria take the new measurements,
 * the criteria the AI evaluator scored keep their score, and the weighted sum is the one of the original plan.
 */
class PlanRetestGraderTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID REGRADE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID RUN = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final GradingPlanRunService runs = mock(GradingPlanRunService.class);
    private final PlanRetestGrader grader = new PlanRetestGrader(retests, runs, org.mockito.Mockito.mock(
            org.springframework.beans.factory.ObjectProvider.class), java.time.Clock.systemUTC());

    @BeforeEach
    void thePlanWasPublishedWithADesignScoreOf80() {
        when(retests.findPlanFacts(ATTEMPT)).thenReturn(Optional.of(new PlanFacts(PlanRetestFixtures.json(), RUN)));
        when(retests.findPlanRunItems(RUN)).thenReturn(List.of(
                new PlanRunItem("correctness", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("naming", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("design", "EVALUATED", new BigDecimal("80"))));
    }

    @Test
    void theNewMeasurementsReplaceTheDeterministicScoresAndTheAIScoreIsKept() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}");

        // 100 * 50% + 50 * 20% + 80 * 30% = 50 + 10 + 24
        assertThat(grader.grade(ATTEMPT, REGRADE)).hasValueSatisfying(grade ->
                assertThat(grade).isEqualByComparingTo("84.00"));
    }

    @Test
    void aFailedMandatoryGateKeepsTheRetestProposalAtZeroWhateverTheNewMeasurementsAre() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":100}}");
        when(retests.findPlanEvidenceTypeGate(REGRADE)).thenReturn(Optional.of(false));

        assertThat(grader.grade(ATTEMPT, REGRADE)).hasValueSatisfying(grade ->
                assertThat(grade).isEqualByComparingTo("0.00"));
    }

    @Test
    void aMandatoryGateThatHeldLeavesTheRetestProposalAsTheCriteriaCompute() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}");
        when(retests.findPlanEvidenceTypeGate(REGRADE)).thenReturn(Optional.of(true));

        assertThat(grader.grade(ATTEMPT, REGRADE)).hasValueSatisfying(grade ->
                assertThat(grade).isEqualByComparingTo("84.00"));
    }

    @Test
    void aCriterionWithNothingToMeasureLeavesTheCalculationAndItsWeightGoesToTheOthers() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"NOT_APPLICABLE\"}}");

        // (100 * 50 + 80 * 30) / 80
        assertThat(grader.grade(ATTEMPT, REGRADE)).hasValueSatisfying(grade ->
                assertThat(grade).isEqualByComparingTo("92.50"));
    }

    @Test
    void anAICriterionThatWasNotApplicableStaysOutOfTheCalculationToo() {
        when(retests.findPlanRunItems(RUN)).thenReturn(List.of(
                new PlanRunItem("correctness", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("naming", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("design", "NOT_APPLICABLE", null)));
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}");

        // (100 * 50 + 50 * 20) / 70
        assertThat(grader.grade(ATTEMPT, REGRADE)).hasValueSatisfying(grade ->
                assertThat(grade).isEqualByComparingTo("85.71"));
    }

    @Test
    void aCriterionThatCouldNotBeMeasuredMakesTheGradeUnavailableNeverAZero() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"UNRESOLVED\"}}");

        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
    }

    @Test
    void aCriterionWithoutAMeasurementMakesTheGradeUnavailable() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100}}");

        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
    }

    @Test
    void anAICriterionThatNeverGotAScoreMakesTheGradeUnavailable() {
        when(retests.findPlanRunItems(RUN)).thenReturn(List.of(
                new PlanRunItem("correctness", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("naming", "EVALUATED", new BigDecimal("10")),
                new PlanRunItem("design", "REVIEW_REQUIRED", null)));
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}");

        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
        when(retests.findPlanRunItems(RUN)).thenReturn(List.of());
        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
    }

    @Test
    void withoutAPublishedPlanOrWithoutEvidenceThereIsNoGrade() {
        evidence("{\"correctness\":{\"state\":\"EVALUATED\",\"score\":100},"
                + "\"naming\":{\"state\":\"EVALUATED\",\"score\":50}}");
        when(retests.findPlanFacts(ATTEMPT)).thenReturn(Optional.empty());
        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();

        when(retests.findPlanFacts(ATTEMPT)).thenReturn(Optional.of(new PlanFacts(PlanRetestFixtures.json(), RUN)));
        when(retests.findPlanEvidence(REGRADE)).thenReturn(Optional.empty());
        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
    }

    @Test
    void storedFactsThatCannotBeReadMakeTheGradeUnavailableInsteadOfBreakingTheBatch() {
        when(retests.findPlanFacts(ATTEMPT)).thenReturn(Optional.of(new PlanFacts("not json", RUN)));
        evidence("{}");

        assertThat(grader.grade(ATTEMPT, REGRADE)).isEmpty();
    }

    private void evidence(String json) {
        when(retests.findPlanEvidence(REGRADE)).thenReturn(Optional.of(json));
    }
}
