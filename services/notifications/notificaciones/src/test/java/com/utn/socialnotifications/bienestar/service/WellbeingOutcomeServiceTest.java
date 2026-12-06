package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.bienestar.engine.CalculationResult;
import com.utn.socialnotifications.bienestar.engine.ComponentKey;
import com.utn.socialnotifications.bienestar.engine.ComponentResult;
import com.utn.socialnotifications.bienestar.engine.WeakestComponent;
import com.utn.socialnotifications.bienestar.message.MessageContext;
import com.utn.socialnotifications.bienestar.message.SelectedMessage;
import com.utn.socialnotifications.bienestar.message.WellbeingMessageSelector;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import com.utn.socialnotifications.bienestar.repository.WellbeingCurrentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingDailySnapshotRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingStateChangeRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingOutcomeServiceTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");

    private WellbeingMessageSelector selector;
    private CourseProjectionRepository courseProjections;
    private WellbeingCurrentRepository currentRepository;
    private WellbeingDailySnapshotRepository dailySnapshotRepository;
    private WellbeingStateChangeRepository stateChangeRepository;
    private WellbeingCourseNameService courseNameService;
    private WellbeingStateChangeNotifier notifier;
    private WellbeingOutcomeService service;

    @BeforeEach
    void setUp() {
        selector = mock(WellbeingMessageSelector.class);
        CourseRosterRepository roster = mock(CourseRosterRepository.class);
        courseProjections = mock(CourseProjectionRepository.class);
        currentRepository = mock(WellbeingCurrentRepository.class);
        dailySnapshotRepository = mock(WellbeingDailySnapshotRepository.class);
        stateChangeRepository = mock(WellbeingStateChangeRepository.class);
        courseNameService = mock(WellbeingCourseNameService.class);
        when(courseNameService.nameFor(any(), any(), any())).thenReturn("Curso");
        notifier = mock(WellbeingStateChangeNotifier.class);
        when(selector.select(any(MessageContext.class), any(WellbeingParams.class)))
                .thenReturn(Optional.of(new SelectedMessage("NEUTRO.XP", 1, "Mejorá tu XP")));
        when(courseProjections.findById(COURSE))
                .thenReturn(Optional.of(new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        service = new WellbeingOutcomeService(selector, roster, courseProjections, currentRepository,
                dailySnapshotRepository, stateChangeRepository, courseNameService, notifier,
                new ObjectMapper());
    }

    @Test
    void firstCalculationStoresTheResultAndDoesNotNotify() {
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());
        AtomicReference<WellbeingCurrent> saved = captureCurrent();

        service.applyOutcome(STUDENT, COURSE, result(), signals(), params(), null, NOW);

        WellbeingCurrent current = saved.get();
        assertEquals(64, current.getScore());
        assertEquals(WellbeingState.NEUTRO, current.getState());
        assertEquals("XP", current.getWeakestComponent());
        assertEquals("NEUTRO.XP", current.getMessageKey());
        assertTrue(current.getComponents().contains("AVANCE"));
        verify(dailySnapshotRepository).save(any(WellbeingDailySnapshot.class));
        verify(stateChangeRepository).save(any(WellbeingStateChange.class));
        verify(notifier, never()).notifyChange(any(WellbeingStateChange.class));
        verify(selector).recordShown(any(MessageContext.class), any(SelectedMessage.class), any(Instant.class));
    }

    @Test
    void aStateChangeEnqueuesNotificationWhenStateChanges() {
        WellbeingCurrent existing = new WellbeingCurrent(STUDENT, COURSE,
                new com.utn.socialnotifications.bienestar.model.WellbeingSnapshot(30, WellbeingState.TRISTE,
                        "[]", null, null, null, 0L, null, NOW.minusSeconds(3600)));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(existing));
        // notifyChange return value is no longer used by WellbeingOutcomeService;
        // markNotified is set by dispatchAfterCommit after successful delivery.
        AtomicReference<WellbeingStateChange> saved = captureChange();

        service.applyOutcome(STUDENT, COURSE, result(), signals(), params(), WellbeingState.TRISTE, NOW);

        assertEquals(WellbeingState.TRISTE, saved.get().getPreviousState());
        assertEquals(WellbeingState.NEUTRO, saved.get().getNewState());
        assertFalse(saved.get().isNotified()); // marked only after AFTER_COMMIT succeeds
        verify(notifier).notifyChange(any(WellbeingStateChange.class));
        assertNotNull(saved.get().getNotificationEventId());
    }

    @Test
    void aSuppressedNotificationStaysInTheHistory() {
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());
        when(notifier.notifyChange(any(WellbeingStateChange.class))).thenReturn(false);
        AtomicReference<WellbeingStateChange> saved = captureChange();

        service.applyOutcome(STUDENT, COURSE, result(), signals(), params(), WellbeingState.TRISTE, NOW);

        assertFalse(saved.get().isNotified());
    }

    @Test
    void currentStateReadsTheStoredRow() {
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(
                new WellbeingCurrent(STUDENT, COURSE,
                        new com.utn.socialnotifications.bienestar.model.WellbeingSnapshot(64,
                                WellbeingState.NEUTRO, "[]", "XP", null, null, 0L, null, NOW))));

        assertEquals(WellbeingState.NEUTRO, service.currentState(STUDENT, COURSE));
        assertNull(service.currentState(UUID.randomUUID(), COURSE));
    }

    private AtomicReference<WellbeingCurrent> captureCurrent() {
        AtomicReference<WellbeingCurrent> saved = new AtomicReference<>();
        when(currentRepository.save(any(WellbeingCurrent.class))).thenAnswer(invocation -> {
            saved.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        return saved;
    }

    private AtomicReference<WellbeingStateChange> captureChange() {
        AtomicReference<WellbeingStateChange> saved = new AtomicReference<>();
        when(stateChangeRepository.save(any(WellbeingStateChange.class))).thenAnswer(invocation -> {
            saved.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        return saved;
    }

    private static CalculationResult result() {
        BigDecimal weight = new BigDecimal("0.300");
        return new CalculationResult(true, 64, WellbeingState.NEUTRO, List.of(
                new ComponentResult(ComponentKey.AVANCE, 60.0, weight, new BigDecimal("18.0"), Map.of()),
                new ComponentResult(ComponentKey.XP, 50.0, weight, new BigDecimal("15.0"), Map.of()),
                new ComponentResult(ComponentKey.VIDAS_CONSTANCIA, 75.0, new BigDecimal("0.200"),
                        new BigDecimal("15.0"), Map.of()),
                new ComponentResult(ComponentKey.IA, 80.0, new BigDecimal("0.200"),
                        new BigDecimal("16.0"), Map.of())),
                WeakestComponent.XP);
    }

    private static WellbeingSignals signals() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(7200));
        signals.applyProgress(6, 10, 3, NOW.minusSeconds(7200));
        return signals;
    }

    private static WellbeingParams params() {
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
