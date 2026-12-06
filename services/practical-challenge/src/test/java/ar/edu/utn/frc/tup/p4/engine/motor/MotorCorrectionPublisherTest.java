package ar.edu.utn.frc.tup.p4.engine.motor;

import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * What is handed to the shared publisher and when: only a final status, never
 * a partial one, with the lean payload.
 */
class MotorCorrectionPublisherTest {

    private static final UUID CORRECTION_ID = UUID.fromString("3c1f6a52-6d0b-4b7e-9a58-2f4c7d1e9b10");

    private static final List<CorrectedCriterion> BREAKDOWN = List.of(
            new CorrectedCriterion("functional_correctness", "Works", new BigDecimal("70.00"), new BigDecimal("90")),
            new CorrectedCriterion("code_quality", "Quality", new BigDecimal("30.00"), new BigDecimal("65")));

    private EventPublisher eventPublisher;

    private MotorCorrectionPublisher publisher;
    private ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore motorDelivery;
    private PublishedGradeStore publishedGrades;

    @BeforeEach
    void createsThePublisher() {
        eventPublisher = mock(EventPublisher.class);
        motorDelivery = mock(ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore.class);
        publishedGrades = mock(PublishedGradeStore.class);
        publisher = new MotorCorrectionPublisher(eventPublisher, motorDelivery, publishedGrades);
    }

    @Test
    void aCompletedCorrectionIsPublishedWithItsQuality() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("87.50"), CORRECTION_ID);

        ChallengeCorrectedPayload payload = published();
        assertEquals("attempt-1", payload.attemptId());
        assertEquals(0, new BigDecimal("87.50").compareTo(payload.quality()));
        assertEquals("COMPLETED", payload.status());
        assertEquals(CORRECTION_ID, payload.correctionId());
    }

    @Test
    void aCorrectionThatDidNotCompileIsPublishedWithoutQuality() {
        publisher.publish("attempt-2", EngineCorrectionStatus.NO_COMPILE, null, CORRECTION_ID);

        ChallengeCorrectedPayload payload = published();
        assertNull(payload.quality());
        assertEquals("NO_COMPILE", payload.status());
        assertEquals(CORRECTION_ID, payload.correctionId());
    }

    @Test
    void aGivenUpCorrectionIsPublishedAsErrorWithoutQuality() {
        publisher.publish("attempt-3", EngineCorrectionStatus.ERROR, null, CORRECTION_ID);

        ChallengeCorrectedPayload payload = published();
        assertNull(payload.quality());
        assertEquals("ERROR", payload.status());
        assertEquals(CORRECTION_ID, payload.correctionId());
    }

    @Test
    void aCompletedCorrectionIsRecordedAsTheAnnouncedGrade() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("87.50"), CORRECTION_ID);

        verify(publishedGrades).recordFirst("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("87.50"),
                CORRECTION_ID, null);
    }

    @Test
    void aCompletedCorrectionThroughTheAiDeliveryIsAlsoRecorded() {
        when(motorDelivery.correction(any())).thenReturn(true);

        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("64.00"), null);

        verify(eventPublisher, never()).publishChallengeCorrected(any());
        verify(publishedGrades).recordFirst("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("64.00"),
                null, null);
    }

    @Test
    void aNoCompileCorrectionIsRecordedAsZero() {
        publisher.publish("attempt-2", EngineCorrectionStatus.NO_COMPILE, null, CORRECTION_ID);

        verify(publishedGrades).recordFirst("attempt-2", EngineCorrectionStatus.NO_COMPILE, new BigDecimal("0.00"),
                CORRECTION_ID, null);
    }

    @Test
    void aCorrectionWithoutGradeIsNeverRecorded() {
        publisher.publish("attempt-3", EngineCorrectionStatus.ERROR, null, CORRECTION_ID);
        publisher.publish("attempt-3", EngineCorrectionStatus.COMPLETED, null, CORRECTION_ID);
        publisher.publish("attempt-3", EngineCorrectionStatus.PARTIAL, null, CORRECTION_ID);

        // Ownership checks may read the store; no ungraded result may write an announced grade.
        verify(publishedGrades, never()).recordFirst(any(), any(), any(), any(), any());
    }

    @Test
    void aPartialCorrectionIsNeverPublished() {
        publisher.publish("attempt-4", EngineCorrectionStatus.PARTIAL, null, CORRECTION_ID);

        verify(eventPublisher, never()).publishChallengeCorrected(any());
    }

    @Test
    void aMissingStatusIsNeverPublished() {
        publisher.publish("attempt-5", null, null, CORRECTION_ID);

        verify(eventPublisher, never()).publishChallengeCorrected(any());
    }

    @Test
    void pinnedPlanNeverAnnouncesLegacyCompletedErrorOrCompilationComponents() {
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        for (var status : java.util.List.of(EngineCorrectionStatus.COMPLETED, EngineCorrectionStatus.ERROR,
                EngineCorrectionStatus.NO_COMPILE)) {
            publisher.publish("att-plan", status, BigDecimal.TEN, CORRECTION_ID);
        }
        verifyNoInteractions(eventPublisher, motorDelivery);
        verify(publishedGrades, never()).recordFirst(any(), any(), any(), any(), any());
    }

    @Test
    void globalPlanHandoffRequiresTheExactRegisteredGlobalGradeAndOwner() {
        var grade = globalGrade(false);
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        assertThrows(IllegalStateException.class,
                () -> publisher.publishPlan("att-plan", CORRECTION_ID, grade));
        verifyNoInteractions(eventPublisher, motorDelivery);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, grade.automaticGrade())).thenReturn(true);
        publisher.publishPlan("att-plan", CORRECTION_ID, grade);
        verify(publishedGrades).recordFirst("att-plan", EngineCorrectionStatus.COMPLETED, grade.automaticGrade(), CORRECTION_ID,
                false);
        var payload = published();
        assertEquals(CORRECTION_ID, payload.correctionId());
        assertEquals(Boolean.FALSE, payload.requiredMinimumsMet());
        assertEquals(List.of(
                new CorrectedCriterion("tests", null, new BigDecimal("70"), new BigDecimal("90"),
                        "DETERMINISTIC", null, null, null),
                new CorrectedCriterion("quality", null, new BigDecimal("30"), new BigDecimal("65"),
                        "NON_DETERMINISTIC", null, null, null)), payload.criteria());
    }

    @Test
    void aNotApplicableCriterionLeavesTheArrayAndTheRedistributedWeightsStillTotalOneHundred() {
        var weights = new BigDecimal("33.333333333333");
        var plan = new GradingPlan(new BigDecimal("70"), List.of(
                new GradingPlan.Item("a", GradingPlan.Source.DETERMINISTIC, new BigDecimal("25"), 100, null),
                new GradingPlan.Item("b", GradingPlan.Source.DETERMINISTIC, new BigDecimal("25"), 100, null),
                new GradingPlan.Item("c", GradingPlan.Source.DETERMINISTIC, new BigDecimal("25"), 50, null),
                new GradingPlan.Item("d", GradingPlan.Source.NON_DETERMINISTIC, new BigDecimal("25"), 50, null)));
        var grade = new GradingPlanCalculator().calculate(plan, List.of(
                new GradingPlanItemResult("a", GradingPlanItemResult.State.EVALUATED, new BigDecimal("100")),
                new GradingPlanItemResult("b", GradingPlanItemResult.State.NOT_APPLICABLE, null),
                new GradingPlanItemResult("c", GradingPlanItemResult.State.EVALUATED, new BigDecimal("60")),
                new GradingPlanItemResult("d", GradingPlanItemResult.State.EVALUATED, new BigDecimal("50")))).orElseThrow();
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, grade.automaticGrade())).thenReturn(true);

        publisher.publishPlan("att-plan", CORRECTION_ID, grade);

        var criteria = published().criteria();
        assertEquals(List.of("a", "c", "d"), criteria.stream().map(CorrectedCriterion::criterionId).toList());
        assertEquals(new BigDecimal("33.333333333334"), criteria.get(0).weight());
        assertEquals(weights, criteria.get(1).weight());
        assertEquals(weights, criteria.get(2).weight());
        assertEquals(0, new BigDecimal("100").compareTo(criteria.stream().map(CorrectedCriterion::weight)
                .reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void aPlanAnnouncementCarriesWhetherEveryOriginalMinimumWasMet() {
        var grade = globalGrade(true);
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, grade.automaticGrade())).thenReturn(true);

        publisher.publishPlan("att-plan", CORRECTION_ID, grade);

        assertEquals(Boolean.TRUE, published().requiredMinimumsMet());
    }

    @Test
    void aFailedTypeGateIsAnnouncedAsAZeroGradeWithZeroCriteriaAndTheApprovalVeto() {
        var effective = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate
                .apply(globalGrade(true), false).effective();
        assertTrue(publisher.canAnnouncePlan(effective));
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, effective.automaticGrade()))
                .thenReturn(true);

        publisher.publishPlan("att-plan", CORRECTION_ID, effective, true);

        var payload = published();
        assertEquals(Boolean.FALSE, payload.requiredMinimumsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(payload.quality()));
        assertEquals(List.of("tests", "quality"),
                payload.criteria().stream().map(CorrectedCriterion::criterionId).toList());
        assertTrue(payload.criteria().stream().allMatch(value -> value.score().signum() == 0));
        assertEquals(0, new BigDecimal("100").compareTo(payload.criteria().stream()
                .map(CorrectedCriterion::weight).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void aVetoedStandaloneGradeIsAnnouncedAndRecordedWithRequiredMinimumsMetFalse() {
        List<CorrectedCriterion> zeroed = BREAKDOWN.stream().map(value -> new CorrectedCriterion(
                value.criterionId(), value.label(), value.weight(), BigDecimal.ZERO)).toList();

        publisher.publishVetoed("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("0.00"), null, zeroed);

        var payload = published();
        assertEquals(Boolean.FALSE, payload.requiredMinimumsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(payload.quality()));
        assertEquals(zeroed, payload.criteria());
        verify(publishedGrades).recordFirst("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("0.00"),
                null, false);
    }

    @Test
    void aStandaloneGradeWithoutAVetoStillAnnouncesNoMinimumsFact() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("62.00"), null, BREAKDOWN);

        assertNull(published().requiredMinimumsMet());
        verify(publishedGrades).recordFirst("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("62.00"),
                null, null);
    }

    @Test
    void aVetoedStandaloneGradeOfAPinnedPlanIsNeverAnnouncedAsALegacyComponent() {
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);

        publisher.publishVetoed("att-plan", EngineCorrectionStatus.COMPLETED, new BigDecimal("0.00"), null, BREAKDOWN);

        verifyNoInteractions(eventPublisher, motorDelivery);
        verify(publishedGrades, never()).recordFirst(any(), any(), any(), any(), any());
    }

    @Test
    void aPlanWithoutAFailedGateStillVetoesOnlyWhatAMinimumVetoes() {
        var grade = globalGrade(true);
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, grade.automaticGrade())).thenReturn(true);

        publisher.publishPlan("att-plan", CORRECTION_ID, grade, false);

        assertEquals(Boolean.TRUE, published().requiredMinimumsMet());
    }

    @Test
    void theConstraintIsOmittedFromLegacyAnnouncements() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, BigDecimal.TEN, CORRECTION_ID);

        assertNull(published().requiredMinimumsMet());
    }

    @Test
    void aPlanCompilationClosureRequiresAPinAndIsAnnouncedOnlyOnce() {
        assertThrows(IllegalStateException.class,
                () -> publisher.publishPlanCompilationFailure("att-plan", CORRECTION_ID));
        verifyNoInteractions(eventPublisher, motorDelivery);

        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        assertTrue(publisher.publishPlanCompilationFailure("att-plan", CORRECTION_ID));
        ChallengeCorrectedPayload payload = published();
        assertEquals("NO_COMPILE", payload.status());
        assertNull(payload.quality());
        assertNull(payload.requiredMinimumsMet());
        assertEquals(CORRECTION_ID, payload.correctionId());

        when(publishedGrades.announced("att-plan")).thenReturn(true);
        assertFalse(publisher.publishPlanCompilationFailure("att-plan", CORRECTION_ID));
        verify(publishedGrades).recordFirst("att-plan", EngineCorrectionStatus.NO_COMPILE,
                new BigDecimal("0.00"), CORRECTION_ID, null);
    }

    private static CalculatedGrade globalGrade(boolean minimumsMet) {
        var tests = new GradingPlan.Item("tests", GradingPlan.Source.DETERMINISTIC, new BigDecimal("70"), 100,
                minimumsMet ? null : new BigDecimal("95"));
        var quality = new GradingPlan.Item("quality", GradingPlan.Source.NON_DETERMINISTIC, new BigDecimal("30"), 50, null);
        return new CalculatedGrade(new BigDecimal("82.50"), minimumsMet,
                minimumsMet ? List.of() : List.of("tests"), List.of(
                        new WeightedItem(tests, new BigDecimal("90"), new BigDecimal("70"), new BigDecimal("63"),
                                new BigDecimal("63.00"), true),
                        new WeightedItem(quality, new BigDecimal("65"), new BigDecimal("30"), new BigDecimal("19.5"),
                                new BigDecimal("19.50"), true)));
    }

    private ChallengeCorrectedPayload published() {
        ArgumentCaptor<ChallengeCorrectedPayload> captor = ArgumentCaptor.forClass(ChallengeCorrectedPayload.class);
        verify(eventPublisher).publishChallengeCorrected(captor.capture());
        return captor.getValue();
    }

    @Test
    void orderedAiDeliveryOwnsCompletedCorrectionsWithoutEnqueuingThemTwice() {
        when(motorDelivery.correction(any())).thenReturn(true);

        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, BigDecimal.TEN, CORRECTION_ID);

        verify(motorDelivery).correction(new ChallengeCorrectedPayload("attempt-1", BigDecimal.TEN, "COMPLETED",
                CORRECTION_ID));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aGlobalPlanKeepsAllCriteriaAndItsMinimumFactThroughTheOrderedDelivery() {
        var grade = globalGrade(false);
        when(publishedGrades.planPinned("att-plan")).thenReturn(true);
        when(publishedGrades.globalPlanRegistered("att-plan", CORRECTION_ID, grade.automaticGrade())).thenReturn(true);
        when(motorDelivery.correction(any())).thenReturn(true);

        publisher.publishPlan("att-plan", CORRECTION_ID, grade);

        verify(motorDelivery).correction(new ChallengeCorrectedPayload("att-plan", new BigDecimal("82.50"),
                "COMPLETED", CORRECTION_ID, List.of(
                        new CorrectedCriterion("tests", null, new BigDecimal("70"), new BigDecimal("90"),
                                "DETERMINISTIC", null, null, null),
                        new CorrectedCriterion("quality", null, new BigDecimal("30"), new BigDecimal("65"),
                                "NON_DETERMINISTIC", null, null, null)), false));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aCompletedRubricGradeCarriesItsBreakdownThroughTheOrderedAiDelivery() {
        when(motorDelivery.correction(any())).thenReturn(true);

        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("82.50"), null, BREAKDOWN);

        verify(motorDelivery).correction(new ChallengeCorrectedPayload("attempt-1", new BigDecimal("82.50"),
                "COMPLETED", null, BREAKDOWN));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void aCompletedRubricGradeCarriesItsBreakdownThroughThePlatformOutbox() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("82.50"), null, BREAKDOWN);

        assertEquals(BREAKDOWN, published().criteria());
    }

    @Test
    void aBreakdownNeverTravelsWithAFailedCorrection() {
        publisher.publish("attempt-2", EngineCorrectionStatus.NO_COMPILE, null, CORRECTION_ID, BREAKDOWN);

        assertNull(published().criteria());
    }

    @Test
    void anEmptyBreakdownTravelsAsNullNeverAsAnEmptyArray() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("82.50"), null, List.of());

        assertNull(published().criteria());
    }

    @Test
    void aCorrectionWithoutBreakdownKeepsTheCriteriaNull() {
        publisher.publish("attempt-1", EngineCorrectionStatus.COMPLETED, new BigDecimal("87.50"), CORRECTION_ID);

        assertNull(published().criteria());
    }

    @Test
    void errorCorrectionsUseThePlatformOutboxWithoutWaitingForAiAnnouncement() {
        publisher.publish("attempt-1", EngineCorrectionStatus.ERROR, null, CORRECTION_ID);

        verifyNoInteractions(motorDelivery);
        verify(eventPublisher).publishChallengeCorrected(new ChallengeCorrectedPayload("attempt-1", null, "ERROR", CORRECTION_ID));
    }
}
