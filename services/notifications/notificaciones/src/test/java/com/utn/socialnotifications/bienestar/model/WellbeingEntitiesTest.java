package com.utn.socialnotifications.bienestar.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WellbeingEntitiesTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-10-10T10:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);
    private static final Instant T2 = T0.plusSeconds(120);
    private static final Instant T3 = T0.plusSeconds(180);

    @Test
    void signalsAcceptNewerValuesAndIgnoreLateOnes() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, T0);

        assertTrue(signals.applyProgress(2, 10, 3, T2));
        assertFalse(signals.applyProgress(1, 9, 1, T1));
        assertTrue(signals.applyXp(100, 40, 300, T2));
        assertFalse(signals.applyXp(50, null, 250, T1));
        assertTrue(signals.applyLives(3, 3, Boolean.TRUE, T2));
        assertFalse(signals.applyLives(1, 2, Boolean.FALSE, T1));

        assertEquals(STUDENT, signals.getStudentId());
        assertEquals(COURSE, signals.getCourseId());
        assertEquals(2, signals.getMandatoryCompleted());
        assertEquals(10, signals.getMandatoryAvailable());
        assertEquals(3, signals.getOptionalAvailable());
        assertEquals(100, signals.getXpRecent());
        assertEquals(40, signals.getPercentile());
        assertEquals(300, signals.getXpMedianCourse());
        assertEquals(3, signals.getLivesCurrent());
        assertEquals(3, signals.getLivesMax());
        assertTrue(signals.getNeverLostLife());
        assertEquals(T2, signals.getUpdatedAt());
    }

    @Test
    void aLivesCeilingRefreshDoesNotTouchTheCurrentBalance() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, T0);
        assertTrue(signals.applyLives(2, 3, Boolean.TRUE, T1));

        assertTrue(signals.applyLivesMax(5, T2));

        assertEquals(2, signals.getLivesCurrent());
        assertEquals(5, signals.getLivesMax());
        assertTrue(signals.getNeverLostLife());
        assertEquals(T2, signals.getUpdatedAt());
        assertFalse(signals.applyLivesMax(5, T3));
        assertFalse(signals.applyLivesMax(null, T3));
    }

    @Test
    void signalsHandleMembershipOutOfOrder() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, T0);

        assertTrue(signals.isActive());
        assertEquals(T0, signals.getEnrolledAt());

        assertTrue(signals.deactivate(T2));
        assertFalse(signals.isActive());
        assertFalse(signals.enroll(T1));
        assertFalse(signals.isActive());
        assertTrue(signals.enroll(T3));
        assertTrue(signals.isActive());
        assertEquals(T3, signals.getEnrolledAt());
        assertEquals(T3, signals.getMembershipUpdatedAt());
    }

    @Test
    void aiScoreStartsPendingAndAcceptsIssuedAndModifiedScores() {
        WellbeingAiScore score = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", T0);

        assertEquals(AiScoreStatus.PENDING, score.getStatus());
        assertNull(score.getScore());
        assertNull(score.getIssuedAt());
        assertTrue(score.markPending(T1));

        assertTrue(score.applyScore(80, AiScoreStatus.EMITTED, T2));
        assertEquals(AiScoreStatus.EMITTED, score.getStatus());
        assertEquals(80, score.getScore());
        assertEquals(T2, score.getIssuedAt());

        assertTrue(score.applyScore(90, AiScoreStatus.MODIFIED, T3));
        assertEquals(AiScoreStatus.MODIFIED, score.getStatus());
        assertEquals(90, score.getScore());

        assertFalse(score.applyScore(50, AiScoreStatus.EMITTED, T1));
        assertEquals(90, score.getScore());
        assertEquals(COURSE, score.getCourseId());
        assertEquals("attempt-1", score.getAttemptId());
        assertEquals(T3, score.getUpdatedAt());
    }

    @Test
    void aiScoreCanResolveWithoutAScore() {
        WellbeingAiScore score = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", T0);

        assertTrue(score.markNotEvaluated(T1));

        assertEquals(AiScoreStatus.NOT_EVALUATED, score.getStatus());
        assertNull(score.getScore());

        assertTrue(score.applyScore(80, AiScoreStatus.EMITTED, T2));
        assertEquals(AiScoreStatus.EMITTED, score.getStatus());
        assertEquals(80, score.getScore());
    }

    @Test
    void aiScoreRejectsStatusesThatAreNotScored() {
        WellbeingAiScore score = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", T0);

        assertThrows(IllegalArgumentException.class, () ->
                score.applyScore(80, AiScoreStatus.PENDING, T1));
        assertThrows(IllegalArgumentException.class, () ->
                score.applyScore(80, AiScoreStatus.NOT_EVALUATED, T1));
    }

    @Test
    void currentEntityAppliesSnapshots() {
        WellbeingSnapshot first = new WellbeingSnapshot(40, WellbeingState.TRISTE, "[]", null,
                null, null, 0L, null, T0);
        WellbeingCurrent current = new WellbeingCurrent(STUDENT, COURSE, first);

        assertEquals(40, current.getScore());
        assertEquals(WellbeingState.TRISTE, current.getState());
        assertEquals("[]", current.getComponents());
        assertNull(current.getWeakestComponent());
        assertNull(current.getMessageKey());
        assertNull(current.getMessageText());
        assertEquals(0L, current.getConfigVersion());
        assertNull(current.getTemplateVersion());
        assertEquals(T0, current.getCalculatedAt());

        WellbeingSnapshot second = new WellbeingSnapshot(80, WellbeingState.FELIZ, "[{\"clave\":\"XP\"}]",
                "XP", "FELIZ.XP", "Buen trabajo", 3L, 2, T2);
        current.apply(second);

        assertEquals(STUDENT, current.getStudentId());
        assertEquals(COURSE, current.getCourseId());
        assertEquals(80, current.getScore());
        assertEquals(WellbeingState.FELIZ, current.getState());
        assertEquals("XP", current.getWeakestComponent());
        assertEquals("FELIZ.XP", current.getMessageKey());
        assertEquals("Buen trabajo", current.getMessageText());
        assertEquals(3L, current.getConfigVersion());
        assertEquals(2, current.getTemplateVersion());
        assertEquals(T2, current.getCalculatedAt());
    }

    @Test
    void stateChangeRecordsAndMarksNotified() {
        WellbeingStateChange change = new WellbeingStateChange(STUDENT, COURSE, WellbeingState.NEUTRO,
                WellbeingState.FELIZ, 80, T0);

        assertEquals(STUDENT, change.getStudentId());
        assertEquals(COURSE, change.getCourseId());
        assertEquals(WellbeingState.NEUTRO, change.getPreviousState());
        assertEquals(WellbeingState.FELIZ, change.getNewState());
        assertEquals(80, change.getScore());
        assertEquals(T0, change.getOccurredAt());
        assertFalse(change.isNotified());
        assertNotNull(change.getNotificationEventId());

        change.markNotified();
        assertTrue(change.isNotified());

        WellbeingStateChange first = new WellbeingStateChange(STUDENT, COURSE, null, WellbeingState.TRISTE,
                20, T0);
        assertNull(first.getPreviousState());
    }

    @Test
    void messageTemplateAndSentExposeTheirData() {
        WellbeingMessageTemplate template = new WellbeingMessageTemplate("NEUTRO.XP", 1,
                "Vas bien en {curso}", "[\"promocion_aplica\"]", true);

        assertEquals("NEUTRO.XP", template.getTemplateKey());
        assertEquals(1, template.getVariant());
        assertEquals("Vas bien en {curso}", template.getBody());
        assertEquals("[\"promocion_aplica\"]", template.getRequires());
        assertTrue(template.isActive());

        WellbeingMessageSent sent = new WellbeingMessageSent(STUDENT, COURSE, "NEUTRO.XP", 1, T0);
        assertEquals(STUDENT, sent.getStudentId());
        assertEquals(COURSE, sent.getCourseId());
        assertEquals("NEUTRO.XP", sent.getTemplateKey());
        assertEquals(1, sent.getVariant());
        assertEquals(T0, sent.getShownAt());
    }

    @Test
    void weeklyActivityMarksActiveAgain() {
        LocalDate week = LocalDate.of(2026, 10, 12);
        WellbeingWeeklyActivity activity = new WellbeingWeeklyActivity(STUDENT, COURSE, week, T0);

        assertEquals(STUDENT, activity.getStudentId());
        assertEquals(COURSE, activity.getCourseId());
        assertEquals(week, activity.getWeekStart());
        assertTrue(activity.isActive());
        assertEquals(T0, activity.getUpdatedAt());

        activity.markActive(T1);

        assertTrue(activity.isActive());
        assertEquals(T1, activity.getUpdatedAt());
    }

    @Test
    void recalculationReschedulesItsDueMoment() {
        WellbeingRecalculation recalculation = new WellbeingRecalculation(STUDENT, COURSE, T1, T0);

        assertEquals(STUDENT, recalculation.getStudentId());
        assertEquals(COURSE, recalculation.getCourseId());
        assertEquals(T1, recalculation.getDueAt());
        assertEquals(T0, recalculation.getCreatedAt());

        recalculation.reschedule(T2);
        assertEquals(T2, recalculation.getDueAt());
    }

    @Test
    void configFactoryAndUpdateRoundTripEveryParameter() {
        WellbeingConfig config = new WellbeingConfig(defaultParams(), "admin", T0);

        assertEquals(WellbeingConfig.SINGLE_ROW_ID, config.getId());
        assertBigDecimalEquals("0.300", config.getWeightProgress());
        assertBigDecimalEquals("0.200", config.getWeightLivesConstancy());
        assertEquals(39, config.getBaseSadMax());
        assertEquals(70, config.getBaseHappyMin());
        assertEquals(42, config.getHysteresisUpToNeutral());
        assertEquals(37, config.getHysteresisDownToSad());
        assertEquals(72, config.getHysteresisUpToHappy());
        assertEquals(65, config.getHysteresisDownToNeutral());
        assertEquals(4, config.getConstancyWeeks());
        assertEquals(5, config.getAiRecentScores());
        assertEquals(10, config.getSpecificMessageMinGap());
        assertEquals(2, config.getVariantsRemembered());
        assertEquals(1, config.getMaxNotificationsPerWeek());
        assertEquals(5, config.getRecalcDebounceSeconds());
        assertEquals("America/Argentina/Buenos_Aires", config.getZoneId());
        assertEquals(0L, config.getVersion());
        assertEquals("admin", config.getUpdatedBy());
        assertEquals(T0, config.getUpdatedAt());

        config.update(defaultParams(), "admin-2", T1);

        assertEquals(1L, config.getVersion());
        assertEquals("admin-2", config.getUpdatedBy());
        assertEquals(T1, config.getUpdatedAt());
    }

    @Test
    void snapshotValidatesItsRequiredFields() {
        assertThrows(NullPointerException.class, () ->
                new WellbeingSnapshot(0, null, "[]", null, null, null, 0L, null, T0));
        assertThrows(NullPointerException.class, () ->
                new WellbeingSnapshot(0, WellbeingState.NEUTRO, null, null, null, null, 0L, null, T0));
        assertThrows(NullPointerException.class, () ->
                new WellbeingSnapshot(0, WellbeingState.NEUTRO, "[]", null, null, null, 0L, null, null));
    }

    @Test
    void compositeKeysFollowEqualsAndHashCode() {
        WellbeingSignalsId signals = new WellbeingSignalsId(STUDENT, COURSE);
        assertEquals(signals, new WellbeingSignalsId(STUDENT, COURSE));
        assertEquals(signals.hashCode(), new WellbeingSignalsId(STUDENT, COURSE).hashCode());
        assertNotEquals(signals, new WellbeingSignalsId(UUID.randomUUID(), COURSE));
        assertNotEquals(signals, null);

        WellbeingAiScoreId ai = new WellbeingAiScoreId(STUDENT, COURSE, "attempt-1");
        assertEquals(ai, new WellbeingAiScoreId(STUDENT, COURSE, "attempt-1"));
        assertEquals(ai.hashCode(), new WellbeingAiScoreId(STUDENT, COURSE, "attempt-1").hashCode());
        assertNotEquals(ai, new WellbeingAiScoreId(STUDENT, COURSE, "attempt-2"));

        LocalDate week = LocalDate.of(2026, 10, 12);
        WellbeingWeeklyActivityId activity = new WellbeingWeeklyActivityId(STUDENT, COURSE, week);
        assertEquals(activity, new WellbeingWeeklyActivityId(STUDENT, COURSE, week));
        assertEquals(activity.hashCode(), new WellbeingWeeklyActivityId(STUDENT, COURSE, week).hashCode());
        assertNotEquals(activity, new WellbeingWeeklyActivityId(STUDENT, COURSE, week.plusWeeks(1)));

        WellbeingCurrentId current = new WellbeingCurrentId(STUDENT, COURSE);
        assertEquals(current, new WellbeingCurrentId(STUDENT, COURSE));
        assertEquals(current.hashCode(), new WellbeingCurrentId(STUDENT, COURSE).hashCode());
        assertNotEquals(current, new WellbeingCurrentId(STUDENT, UUID.randomUUID()));

        WellbeingMessageTemplateId template = new WellbeingMessageTemplateId("NEUTRO.XP", 1);
        assertEquals(template, new WellbeingMessageTemplateId("NEUTRO.XP", 1));
        assertEquals(template.hashCode(), new WellbeingMessageTemplateId("NEUTRO.XP", 1).hashCode());
        assertNotEquals(template, new WellbeingMessageTemplateId("NEUTRO.XP", 2));

        WellbeingRecalculationId recalculation = new WellbeingRecalculationId(STUDENT, COURSE);
        assertEquals(recalculation, new WellbeingRecalculationId(STUDENT, COURSE));
        assertEquals(recalculation.hashCode(), new WellbeingRecalculationId(STUDENT, COURSE).hashCode());
        assertNotEquals(recalculation, new WellbeingRecalculationId(UUID.randomUUID(), COURSE));
    }

    private static WellbeingParams defaultParams() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }

    private static void assertBigDecimalEquals(final String expected, final BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
