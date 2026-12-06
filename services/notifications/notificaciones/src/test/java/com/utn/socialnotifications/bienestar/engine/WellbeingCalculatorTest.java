package com.utn.socialnotifications.bienestar.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingCalculatorTest {

    private static final LocalDate CURRENT_WEEK = LocalDate.of(2026, 10, 12);
    private static final String ZONE = "America/Argentina/Buenos_Aires";

    private WellbeingCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new WellbeingCalculator(new ComponentScorer());
    }

    @Test
    void referenceExampleScoresSixtyFourAndNeutral() {
        CalculationResult result = calculator.calculate(defaultParams(), referenceInput(), null);

        assertTrue(result.hasData());
        assertEquals(64, result.score());
        assertEquals(WellbeingState.NEUTRO, result.state());
        assertEquals(WeakestComponent.XP, result.weakest());
        assertEquals(60.0, component(result, ComponentKey.AVANCE).note());
        assertEquals(50.0, component(result, ComponentKey.XP).note());
        assertEquals(75.0, component(result, ComponentKey.VIDAS_CONSTANCIA).note());
        assertEquals(80.0, component(result, ComponentKey.IA).note());
    }

    @Test
    void publishedComponentsKeepConfiguredWeightsAndContributions() {
        CalculationResult result = calculator.calculate(defaultParams(), referenceInput(), null);

        ComponentResult progress = component(result, ComponentKey.AVANCE);
        ComponentResult xp = component(result, ComponentKey.XP);
        ComponentResult livesConstancy = component(result, ComponentKey.VIDAS_CONSTANCIA);
        ComponentResult ai = component(result, ComponentKey.IA);

        assertBigDecimalEquals("0.300", progress.weight());
        assertBigDecimalEquals("18.0", progress.contribution());
        assertBigDecimalEquals("15.0", xp.contribution());
        assertBigDecimalEquals("15.0", livesConstancy.contribution());
        assertBigDecimalEquals("16.0", ai.contribution());
    }

    @Test
    void excludedAiRedistributesItsWeight() {
        CalculationInput input = new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertEquals(60, result.score());
        assertTrue(component(result, ComponentKey.IA).excluded());
    }

    @Test
    void noMandatoryAvailableExcludesProgressAndRoundsHalfUp() {
        CalculationInput input = new CalculationInput(6, 0, 300, 50, 250, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertTrue(component(result, ComponentKey.AVANCE).excluded());
        assertEquals(66, result.score());
    }

    @Test
    void noDataWhenNothingIsKnown() {
        CalculationInput input = new CalculationInput(null, null, null, null, null, null, null,
                List.of(), List.of(), null, CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertFalse(result.hasData());
        assertNull(result.score());
        assertNull(result.state());
        assertNull(result.weakest());
        assertTrue(result.components().stream().allMatch(ComponentResult::excluded));
    }

    @Test
    void smallCoursePlanBMakesMedianMatchFifty() {
        CalculationInput input = new CalculationInput(6, 10, 300, null, 300, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertEquals(50.0, component(result, ComponentKey.XP).note());
    }

    @Test
    void smallCoursePlanBCapsAtOneHundred() {
        CalculationInput input = new CalculationInput(6, 10, 900, null, 300, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertEquals(100.0, component(result, ComponentKey.XP).note());
    }

    @Test
    void smallCoursePlanBExcludesWhenBothAreZero() {
        CalculationInput input = new CalculationInput(6, 10, 0, null, 0, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertTrue(component(result, ComponentKey.XP).excluded());
        assertEquals(70, result.score());
    }

    @Test
    void smallCoursePlanBGivesOneHundredWhenMedianIsZero() {
        CalculationInput input = new CalculationInput(6, 10, 50, null, 0, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertEquals(100.0, component(result, ComponentKey.XP).note());
    }

    @Test
    void firstCalculationUsesPalZones() {
        assertEquals(WellbeingState.TRISTE, calculator.calculate(defaultParams(), aiOnly(49), null).state());
        assertEquals(WellbeingState.NEUTRO, calculator.calculate(defaultParams(), aiOnly(50), null).state());
        assertEquals(WellbeingState.NEUTRO, calculator.calculate(defaultParams(), aiOnly(79), null).state());
        assertEquals(WellbeingState.FELIZ, calculator.calculate(defaultParams(), aiOnly(80), null).state());
    }

    @Test
    void sadRisesToNeutralAtFifty() {
        assertEquals(WellbeingState.TRISTE,
                calculator.calculate(defaultParams(), aiOnly(49), WellbeingState.TRISTE).state());
        assertEquals(WellbeingState.NEUTRO,
                calculator.calculate(defaultParams(), aiOnly(50), WellbeingState.TRISTE).state());
    }

    @Test
    void neutralFallsToSadAtFortyNine() {
        assertEquals(WellbeingState.NEUTRO,
                calculator.calculate(defaultParams(), aiOnly(50), WellbeingState.NEUTRO).state());
        assertEquals(WellbeingState.TRISTE,
                calculator.calculate(defaultParams(), aiOnly(49), WellbeingState.NEUTRO).state());
    }

    @Test
    void neutralRisesToHappyAtEighty() {
        assertEquals(WellbeingState.NEUTRO,
                calculator.calculate(defaultParams(), aiOnly(79), WellbeingState.NEUTRO).state());
        assertEquals(WellbeingState.FELIZ,
                calculator.calculate(defaultParams(), aiOnly(80), WellbeingState.NEUTRO).state());
    }

    @Test
    void happyFallsToNeutralAtSeventyNine() {
        assertEquals(WellbeingState.FELIZ,
                calculator.calculate(defaultParams(), aiOnly(80), WellbeingState.FELIZ).state());
        assertEquals(WellbeingState.NEUTRO,
                calculator.calculate(defaultParams(), aiOnly(79), WellbeingState.FELIZ).state());
    }

    @Test
    void constancyCountsFinishedWeeks() {
        CalculationResult result = calculator.calculate(defaultParams(), referenceInput(), null);

        ComponentResult livesConstancy = component(result, ComponentKey.VIDAS_CONSTANCIA);
        assertEquals(75.0, livesConstancy.note());
        assertEquals(100.0, livesConstancy.detail().get("nota_vidas"));
        assertEquals(50.0, livesConstancy.detail().get("nota_constancia"));
        assertEquals(2, livesConstancy.detail().get("semanas_activas"));
        assertEquals(4, livesConstancy.detail().get("semanas_ventana"));
    }

    @Test
    void currentWeekEntersOnlyWhenActive() {
        CalculationInput activeThisWeek = new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(80, 85, 75), List.of(CURRENT_WEEK),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);
        CalculationInput idleThisWeek = new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(80, 85, 75), List.of(),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult active = calculator.calculate(defaultParams(), activeThisWeek, null);
        CalculationResult idle = calculator.calculate(defaultParams(), idleThisWeek, null);

        assertEquals(62.5, component(active, ComponentKey.VIDAS_CONSTANCIA).note());
        assertEquals(50.0, component(idle, ComponentKey.VIDAS_CONSTANCIA).note());
    }

    @Test
    void weeksBeforeEnrollmentAreNotValid() {
        CalculationInput input = new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(80, 85, 75), List.of(),
                CURRENT_WEEK.minusWeeks(2), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        ComponentResult livesConstancy = component(result, ComponentKey.VIDAS_CONSTANCIA);
        assertEquals(2, livesConstancy.detail().get("semanas_ventana"));
        assertEquals(0, livesConstancy.detail().get("semanas_activas"));
        assertEquals(50.0, livesConstancy.note());
    }

    @Test
    void noValidWeekLeavesConstancyOut() {
        CalculationInput input = new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(80, 85, 75), List.of(),
                CURRENT_WEEK, CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        ComponentResult livesConstancy = component(result, ComponentKey.VIDAS_CONSTANCIA);
        assertEquals(100.0, livesConstancy.note());
        assertEquals(100.0, livesConstancy.detail().get("nota_vidas"));
        assertFalse(livesConstancy.detail().containsKey("nota_constancia"));
        assertFalse(livesConstancy.detail().containsKey("semanas_activas"));
    }

    @Test
    void livesUnknownLeavesConstancyAlone() {
        CalculationInput input = new CalculationInput(6, 10, 300, 50, 250, null, null,
                List.of(80, 85, 75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        ComponentResult livesConstancy = component(result, ComponentKey.VIDAS_CONSTANCIA);
        assertEquals(50.0, livesConstancy.note());
        assertFalse(livesConstancy.detail().containsKey("vidas"));
        assertFalse(livesConstancy.detail().containsKey("nota_vidas"));
        assertEquals(50.0, livesConstancy.detail().get("nota_constancia"));
    }

    @Test
    void weakestTieGoesToTheHeavierWeight() {
        WellbeingParams params = new WellbeingParams(
                new Weights(new BigDecimal("0.400"), new BigDecimal("0.200"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70), new Hysteresis(42, 37, 72, 65), new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null), ZONE, 0L);
        CalculationInput input = new CalculationInput(5, 10, null, 50, null, null, null,
                List.of(90), List.of(), CURRENT_WEEK, CURRENT_WEEK);

        CalculationResult result = calculator.calculate(params, input, null);

        assertEquals(50.0, component(result, ComponentKey.AVANCE).note());
        assertEquals(50.0, component(result, ComponentKey.XP).note());
        assertEquals(WeakestComponent.AVANCE, result.weakest());
    }

    @Test
    void balancedStudentGetsNoSpecificComponent() {
        CalculationInput input = new CalculationInput(7, 10, null, 70, null, 3, 4,
                List.of(75), List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(2),
                        CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);

        CalculationResult result = calculator.calculate(defaultParams(), input, null);

        assertEquals(72, result.score());
        assertNull(result.weakest());
    }

    @Test
    void zeroWeightsResultInEmptyNotArithmeticException() {
        WellbeingParams params = new WellbeingParams(
                new Weights(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO),
                new BaseThresholds(49, 80), new Hysteresis(50, 50, 80, 80),
                new Windows(4, 5), new MessageRules(10, 2, 1, 5, null), ZONE, 0L);

        CalculationResult result = calculator.calculate(params, referenceInput(), null);

        assertFalse(result.hasData());
    }

    @Test
    void sadStudentWithHighScoreStepsToNeutralNotToHappy() {
        assertEquals(WellbeingState.NEUTRO,
                calculator.calculate(defaultParams(), aiOnly(90), WellbeingState.TRISTE).state());
    }

    private static CalculationInput referenceInput() {
        return new CalculationInput(6, 10, 300, 50, 250, 3, 3,
                List.of(80, 85, 75),
                List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                CURRENT_WEEK.minusWeeks(10), CURRENT_WEEK);
    }

    private static CalculationInput aiOnly(final int score) {
        return new CalculationInput(null, null, null, null, null, null, null,
                List.of(score), List.of(), CURRENT_WEEK, CURRENT_WEEK);
    }

    private static WellbeingParams defaultParams() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(49, 80),
                new Hysteresis(50, 50, 80, 80),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                ZONE, 0L);
    }

    private static ComponentResult component(final CalculationResult result, final ComponentKey key) {
        return result.components().stream()
                .filter(component -> component.key() == key)
                .findFirst()
                .orElseThrow();
    }

    private static void assertBigDecimalEquals(final String expected, final BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
