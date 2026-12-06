package com.utn.socialnotifications.bienestar.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingSnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingCurrentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingDailySnapshotRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingConfigService;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class WellbeingReadServiceTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CourseRosterRepository rosterRepository;
    private WellbeingSignalsRepository signalsRepository;
    private WellbeingCurrentRepository currentRepository;
    private WellbeingDailySnapshotRepository snapshotRepository;
    private WellbeingWeeklyActivityRepository weeklyActivityRepository;
    private WellbeingAiScoreRepository aiScoreRepository;
    private WellbeingFeedbackComposer composer;
    private WellbeingReadService service;

    @BeforeEach
    void setUp() {
        rosterRepository = mock(CourseRosterRepository.class);
        signalsRepository = mock(WellbeingSignalsRepository.class);
        currentRepository = mock(WellbeingCurrentRepository.class);
        snapshotRepository = mock(WellbeingDailySnapshotRepository.class);
        weeklyActivityRepository = mock(WellbeingWeeklyActivityRepository.class);
        aiScoreRepository = mock(WellbeingAiScoreRepository.class);
        composer = mock(WellbeingFeedbackComposer.class);
        when(composer.compose(anyList(), anyBoolean(), anyInt()))
                .thenReturn(new WellbeingFeedback(List.of(), List.of()));
        WellbeingConfigService configService = mock(WellbeingConfigService.class);
        when(configService.currentParams()).thenReturn(params());
        service = new WellbeingReadService(rosterRepository, signalsRepository, currentRepository,
                snapshotRepository, weeklyActivityRepository, aiScoreRepository, configService, MAPPER,
                composer, new WellbeingFeedbackProperties(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void deniesAStudentThatIsNotInTheRoster() {
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, UUID.randomUUID(), RosterPhase.ACTIVE)));

        assertThrows(AccessDeniedException.class, () -> service.readForStudent(STUDENT, COURSE));
    }

    @Test
    void deniesWhenThereIsNoRosterAndNoStoredPair() {
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of());
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());

        assertThrows(AccessDeniedException.class, () -> service.readForStudent(STUDENT, COURSE));
    }

    @Test
    void answersWithoutDataWhenNothingWasCalculatedYet() {
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());

        WellbeingMeResponse response = service.readForStudent(STUDENT, COURSE);

        assertEquals(COURSE, response.cursoId());
        assertNull(response.puntajeGeneral());
        assertNull(response.estado());
        assertTrue(response.loQueEstaBien().isEmpty());
        assertTrue(response.aMejorar().isEmpty());
        assertEquals(WellbeingReadService.NO_DATA_REASON, response.motivo());
    }

    @Test
    void servesTheStoredResultWithTheMissingPointsAndTheAction() throws Exception {
        String components = MAPPER.writeValueAsString(List.of(new WellbeingComponentView("XP", 
                new BigDecimal("0.300"), 50.0, new BigDecimal("15.0"), false, Map.of("percentil", 50))));
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(
                new WellbeingCurrent(STUDENT, COURSE, new WellbeingSnapshot(64, WellbeingState.NEUTRO,
                        components, "XP", "NEUTRO.XP", "Mejorá tu XP", 0L, null, NOW))));
        when(composer.compose(anyList(), eq(false), eq(80))).thenReturn(new WellbeingFeedback(
                List.of(new WellbeingFeedbackItem("avance", null, "Vas bien", null, null)),
                List.of(new WellbeingFeedbackItem("xp", null, "Sumá XP",
                        new WellbeingActionView("ir_a_desafios", "Ver Desafíos Disponibles"), null))));

        WellbeingMeResponse response = service.readForStudent(STUDENT, COURSE);

        assertEquals(64, response.puntajeGeneral());
        assertEquals("neutro", response.estado());
        assertEquals(8, response.faltaParaSiguienteEstado());
        assertEquals("XP", response.componenteFlojo());
        assertEquals(1, response.componentes().size());
        assertEquals("Vas bien", response.loQueEstaBien().get(0).texto());
        assertEquals("ir_a_desafios", response.aMejorar().get(0).accion().tipo());
        assertEquals(NOW, response.calculadoEn());
        assertNull(response.motivo());
    }

    @Test
    void passesOptionalChallengesAndTheConfiguredCutToTheComposer() {
        WellbeingSignals signals = mock(WellbeingSignals.class);
        when(signals.getOptionalAvailable()).thenReturn(2);
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(
                new WellbeingCurrent(STUDENT, COURSE, new WellbeingSnapshot(64, WellbeingState.NEUTRO,
                        "[]", null, null, null, 0L, null, NOW))));
        WellbeingFeedbackProperties properties = new WellbeingFeedbackProperties();
        properties.setMetricGoodMin(80);
        service = new WellbeingReadService(rosterRepository, signalsRepository, currentRepository,
                snapshotRepository, weeklyActivityRepository, aiScoreRepository, configWithDefaults(),
                MAPPER, composer, properties, Clock.fixed(NOW, ZoneOffset.UTC));

        service.readForStudent(STUDENT, COURSE);

        verify(composer).compose(anyList(), eq(true), eq(80));
    }

    @Test
    void aHappyStudentMissesNothing() {
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(
                new WellbeingCurrent(STUDENT, COURSE, new WellbeingSnapshot(90, WellbeingState.FELIZ,
                        "[]", null, null, null, 0L, null, NOW))));

        WellbeingMeResponse response = service.readForStudent(STUDENT, COURSE);

        assertEquals(0, response.faltaParaSiguienteEstado());
        assertTrue(response.loQueEstaBien().isEmpty());
        assertTrue(response.aMejorar().isEmpty());
    }

    @Test
    void servesTheExtendedBlocksFromTheLocalStores() throws Exception {
        WellbeingSignals signals = mock(WellbeingSignals.class);
        when(signals.getOptionalAvailable()).thenReturn(2);
        when(signals.getXpRecent()).thenReturn(300);
        when(signals.getXpMedianCourse()).thenReturn(250);
        when(rosterRepository.findByCourseCohortId(COURSE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));
        String components = MAPPER.writeValueAsString(List.of(
                new WellbeingComponentView("AVANCE", new BigDecimal("0.300"), 90.0,
                        new BigDecimal("27.0"), false, Map.of("superados", 11, "disponibles", 12)),
                new WellbeingComponentView("XP", new BigDecimal("0.300"), 80.0,
                        new BigDecimal("24.0"), false, Map.of("percentil", 80)),
                new WellbeingComponentView("VIDAS_CONSTANCIA", new BigDecimal("0.200"), 60.0,
                        new BigDecimal("12.0"), false, Map.of("vidas", 3)),
                new WellbeingComponentView("IA", new BigDecimal("0.200"), 64.0,
                        new BigDecimal("12.8"), false, Map.of("evaluaciones", 1))));
        when(currentRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(
                new WellbeingCurrent(STUDENT, COURSE, new WellbeingSnapshot(74, WellbeingState.NEUTRO,
                        components, "VIDAS_CONSTANCIA", null, null, 0L, null, NOW))));
        WellbeingAiScore first = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", NOW.minusSeconds(90));
        first.applyScore(70, AiScoreStatus.EMITTED, NOW.minusSeconds(80));
        WellbeingAiScore second = new WellbeingAiScore(STUDENT, COURSE, "attempt-2", NOW.minusSeconds(70));
        second.applyScore(80, AiScoreStatus.EMITTED, NOW.minusSeconds(60));
        when(aiScoreRepository.findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(
                STUDENT, COURSE, List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED)))
                .thenReturn(List.of(first, second));
        WellbeingWeeklyActivity currentWeek = new WellbeingWeeklyActivity(STUDENT, COURSE,
                LocalDate.of(2026, 10, 12), NOW);
        currentWeek.recordActivity(NOW);
        currentWeek.recordActivity(NOW);
        currentWeek.recordActivity(NOW);
        currentWeek.recordActivity(NOW);
        WellbeingWeeklyActivity previousWeek = new WellbeingWeeklyActivity(STUDENT, COURSE,
                LocalDate.of(2026, 10, 5), NOW);
        when(weeklyActivityRepository.findByStudentIdAndCourseIdAndWeekStart(STUDENT, COURSE,
                LocalDate.of(2026, 10, 12))).thenReturn(Optional.of(currentWeek));
        when(weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(
                        STUDENT, COURSE, LocalDate.of(2026, 7, 20)))
                .thenReturn(List.of(currentWeek, previousWeek));
        when(snapshotRepository
                .findTopByStudentIdAndCourseIdAndSnapshotDateLessThanEqualOrderBySnapshotDateDesc(
                        STUDENT, COURSE, LocalDate.of(2026, 10, 10)))
                .thenReturn(Optional.of(new WellbeingDailySnapshot(STUDENT, COURSE,
                        LocalDate.of(2026, 10, 10), 68, WellbeingState.NEUTRO, 200L, NOW)));
        when(snapshotRepository
                .findByStudentIdAndCourseIdAndSnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(
                        STUDENT, COURSE, LocalDate.of(2026, 10, 11)))
                .thenReturn(List.of(
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 11), 50,
                                WellbeingState.TRISTE, 200L, NOW),
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 12), 55,
                                WellbeingState.TRISTE, 220L, NOW),
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 13), 60,
                                WellbeingState.NEUTRO, 240L, NOW),
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 14), 65,
                                WellbeingState.NEUTRO, 260L, NOW),
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 15), 70,
                                WellbeingState.NEUTRO, 280L, NOW),
                        new WellbeingDailySnapshot(STUDENT, COURSE, LocalDate.of(2026, 10, 16), 72,
                                WellbeingState.NEUTRO, 290L, NOW)));
        when(composer.compose(anyList(), eq(true), eq(80))).thenReturn(new WellbeingFeedback(
                List.of(new WellbeingFeedbackItem("xp", "Experiencia", "Sumá XP", null, null)),
                List.of()));

        WellbeingMeResponse response = service.readForStudent(STUDENT, COURSE,
                new WellbeingAttendanceView(11.0, 12, 91.67));

        assertEquals(100, response.resumenSemanal().xpGanado());
        assertEquals(11.0, response.resumenSemanal().asistencia().presentes());
        assertEquals(12, response.resumenSemanal().asistencia().total());
        assertEquals(91.67, response.resumenSemanal().asistencia().porcentaje());
        assertEquals(5, response.resumenSemanal().actividades());
        assertEquals(6, response.resumenSemanal().variacionPuntaje());
        assertEquals(7, response.evolucion().dias().size());
        assertEquals(24, response.evolucion().variacion());
        assertEquals(48, response.evolucion().variacionPorcentual());
        assertEquals(73.5, response.balancePilares().promedio());
        assertEquals(70, response.balancePilares().objetivo());
        assertEquals(2, response.balancePilares().sobreObjetivo());
        assertEquals(4, response.balancePilares().total());
        assertEquals(2, response.componentes().get(0).detalle().get("opcionales_disponibles"));
        assertEquals(300, response.componentes().get(1).detalle().get("xp_total"));
        assertEquals(2, response.componentes().get(3).detalle().get("evaluaciones"));
        assertEquals("media", response.componentes().get(3).detalle().get("calidad"));
        assertEquals(2, response.componentes().get(2).detalle().get("racha_semanas"));
        assertEquals(20.0, response.loQueEstaBien().get(0).comparacion().valor());
        assertEquals("PORCENTAJE", response.loQueEstaBien().get(0).comparacion().unidad());
    }

    private WellbeingConfigService configWithDefaults() {
        WellbeingConfigService configService = mock(WellbeingConfigService.class);
        when(configService.currentParams()).thenReturn(params());
        return configService;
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
