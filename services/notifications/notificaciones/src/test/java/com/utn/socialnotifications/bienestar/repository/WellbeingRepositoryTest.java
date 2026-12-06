package com.utn.socialnotifications.bienestar.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingConfig;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageSent;
import com.utn.socialnotifications.bienestar.model.WellbeingMessageTemplate;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingSnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class WellbeingRepositoryTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant T0 = Instant.parse("2026-10-10T10:00:00Z");

    private final WellbeingConfigRepository configRepository;
    private final WellbeingSignalsRepository signalsRepository;
    private final WellbeingAiScoreRepository aiScoreRepository;
    private final WellbeingWeeklyActivityRepository weeklyActivityRepository;
    private final WellbeingCurrentRepository currentRepository;
    private final WellbeingStateChangeRepository stateChangeRepository;
    private final WellbeingMessageTemplateRepository messageTemplateRepository;
    private final WellbeingMessageSentRepository messageSentRepository;
    private final WellbeingRecalculationRepository recalculationRepository;

    @Autowired
    WellbeingRepositoryTest(final WellbeingConfigRepository configRepository,
                            final WellbeingSignalsRepository signalsRepository,
                            final WellbeingAiScoreRepository aiScoreRepository,
                            final WellbeingWeeklyActivityRepository weeklyActivityRepository,
                            final WellbeingCurrentRepository currentRepository,
                            final WellbeingStateChangeRepository stateChangeRepository,
                            final WellbeingMessageTemplateRepository messageTemplateRepository,
                            final WellbeingMessageSentRepository messageSentRepository,
                            final WellbeingRecalculationRepository recalculationRepository) {
        this.configRepository = configRepository;
        this.signalsRepository = signalsRepository;
        this.aiScoreRepository = aiScoreRepository;
        this.weeklyActivityRepository = weeklyActivityRepository;
        this.currentRepository = currentRepository;
        this.stateChangeRepository = stateChangeRepository;
        this.messageTemplateRepository = messageTemplateRepository;
        this.messageSentRepository = messageSentRepository;
        this.recalculationRepository = recalculationRepository;
    }

    @Test
    void persistsTheConfigurationRow() {
        configRepository.saveAndFlush(new WellbeingConfig(defaultParams(), "admin", T0));

        WellbeingConfig stored = configRepository.findById(WellbeingConfig.SINGLE_ROW_ID).orElseThrow();

        assertEquals(39, stored.getBaseSadMax());
        assertTrue(configRepository.findById(WellbeingConfig.SINGLE_ROW_ID).isPresent());
        assertEquals(1, configRepository.count());
    }

    @Test
    void persistsAndFiltersActiveSignals() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, T0);
        signals.applyProgress(3, 8, 2, T0);
        signalsRepository.saveAndFlush(signals);

        assertTrue(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE).isPresent());
        assertEquals(1, signalsRepository.findByCourseIdAndActiveTrue(COURSE).size());
        assertEquals(1, signalsRepository.findByActiveTrue().size());

        signals.deactivate(T0.plusSeconds(60));
        signalsRepository.saveAndFlush(signals);

        assertTrue(signalsRepository.findByCourseIdAndActiveTrue(COURSE).isEmpty());
    }

    @Test
    void findsDistinctActiveCourseIdsWithoutMaterializingEntities() {
        UUID secondStudent = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();
        UUID inactiveCourse = UUID.randomUUID();

        WellbeingSignals first = new WellbeingSignals(STUDENT, COURSE, T0);
        WellbeingSignals second = new WellbeingSignals(secondStudent, COURSE, T0);
        WellbeingSignals third = new WellbeingSignals(STUDENT, otherCourse, T0);
        WellbeingSignals inactive = new WellbeingSignals(STUDENT, inactiveCourse, T0);
        inactive.deactivate(T0.plusSeconds(30));

        signalsRepository.saveAllAndFlush(List.of(first, second, third, inactive));

        List<UUID> distinctCourseIds = signalsRepository.findDistinctActiveCourseIds();

        assertTrue(distinctCourseIds.contains(COURSE));
        assertTrue(distinctCourseIds.contains(otherCourse));
        assertFalse(distinctCourseIds.contains(inactiveCourse));
        assertEquals(2, distinctCourseIds.size());
    }

    @Test
    void findsAiScoresByStatusNewestFirst() {
        WellbeingAiScore emitted = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", T0);
        emitted.applyScore(80, AiScoreStatus.EMITTED, T0.plusSeconds(60));
        WellbeingAiScore pending = new WellbeingAiScore(STUDENT, COURSE, "attempt-2", T0.plusSeconds(120));
        WellbeingAiScore notEvaluated = new WellbeingAiScore(STUDENT, COURSE, "attempt-3",
                T0.plusSeconds(180));
        notEvaluated.markNotEvaluated(T0.plusSeconds(180));
        aiScoreRepository.saveAllAndFlush(List.of(emitted, pending, notEvaluated));

        List<WellbeingAiScore> usable = aiScoreRepository
                .findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(STUDENT, COURSE,
                        List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED));

        assertEquals(1, usable.size());
        assertEquals("attempt-1", usable.getFirst().getAttemptId());
        assertTrue(aiScoreRepository
                .findByStudentIdAndCourseIdAndAttemptId(STUDENT, COURSE, "attempt-2").isPresent());
    }

    @Test
    void persistsWeeklyActivityNewestFirst() {
        LocalDate firstWeek = LocalDate.of(2026, 10, 5);
        LocalDate secondWeek = firstWeek.plusWeeks(1);
        weeklyActivityRepository.saveAllAndFlush(List.of(
                new WellbeingWeeklyActivity(STUDENT, COURSE, firstWeek, T0),
                new WellbeingWeeklyActivity(STUDENT, COURSE, secondWeek, T0)));

        List<WellbeingWeeklyActivity> weeks = weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(
                        STUDENT, COURSE, firstWeek);

        assertEquals(2, weeks.size());
        assertEquals(secondWeek, weeks.getFirst().getWeekStart());
        assertTrue(weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStart(STUDENT, COURSE, firstWeek).isPresent());
    }

    @Test
    void persistsCurrentResultAndStateChanges() {
        WellbeingSnapshot snapshot = new WellbeingSnapshot(64, WellbeingState.NEUTRO, "[]", "XP",
                "NEUTRO.XP", "Vas bien", 0L, 1, T0);
        currentRepository.saveAndFlush(new WellbeingCurrent(STUDENT, COURSE, snapshot));

        assertEquals(64, currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE).orElseThrow().getScore());

        WellbeingStateChange first = new WellbeingStateChange(STUDENT, COURSE, WellbeingState.TRISTE,
                WellbeingState.NEUTRO, 45, T0);
        first.markNotified();
        WellbeingStateChange second = new WellbeingStateChange(STUDENT, COURSE, WellbeingState.NEUTRO,
                WellbeingState.FELIZ, 80, T0.plusSeconds(120));
        second.markNotified();
        stateChangeRepository.saveAllAndFlush(List.of(first, second));

        assertTrue(stateChangeRepository
                .findTopByStudentIdAndCourseIdOrderByOccurredAtDescIdDesc(STUDENT, COURSE).isPresent());
        assertEquals(2, stateChangeRepository
                .countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(STUDENT, COURSE, T0.minusSeconds(1)));
    }

    @Test
    void persistsMessageCatalogAndRotation() {
        messageTemplateRepository.saveAllAndFlush(List.of(
                new WellbeingMessageTemplate("NEUTRO.XP", 1, "Variante uno {curso}", "[]", true),
                new WellbeingMessageTemplate("NEUTRO.XP", 2, "Variante dos {curso}", "[]", false)));

        List<WellbeingMessageTemplate> active = messageTemplateRepository
                .findByTemplateKeyAndActiveTrueOrderByVariantAsc("NEUTRO.XP");

        assertEquals(1, active.size());
        assertEquals(1, active.getFirst().getVariant());

        messageSentRepository.saveAndFlush(new WellbeingMessageSent(STUDENT, COURSE, "NEUTRO.XP", 1, T0));
        List<WellbeingMessageSent> recent = messageSentRepository
                .findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(STUDENT, COURSE, "NEUTRO.XP",
                        PageRequest.of(0, 2));

        assertEquals(1, recent.size());
        assertEquals(1, recent.getFirst().getVariant());
    }

    @Test
    void persistsAndPicksDueRecalculations() {
        recalculationRepository.saveAndFlush(new WellbeingRecalculation(STUDENT, COURSE, T0, T0.minusSeconds(30)));

        assertTrue(recalculationRepository.findByStudentIdAndCourseId(STUDENT, COURSE).isPresent());
        assertEquals(1, recalculationRepository
                .findByDueAtLessThanEqualOrderByDueAtAsc(T0, PageRequest.of(0, 10)).size());
        assertTrue(recalculationRepository
                .findByDueAtLessThanEqualOrderByDueAtAsc(T0.minusSeconds(60), PageRequest.of(0, 10)).isEmpty());
        assertFalse(recalculationRepository.findAll().isEmpty());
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
}
