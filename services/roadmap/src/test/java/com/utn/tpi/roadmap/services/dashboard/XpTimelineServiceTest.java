package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pruebas de agrupación semanal de la serie. */
class XpTimelineServiceTest {
    /** Emite semanas vacías intermedias y normaliza año/semana ISO. */
    @Test
    void emitsEmptyWeeksAndIsoWeekLabels() {
        XpMovementRepository movements = mock(XpMovementRepository.class);
        DailyActivityRepository activities = mock(DailyActivityRepository.class);
        StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        UUID course = UUID.randomUUID();
        when(movements.findCourseMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        when(activities.findCohortActivityBetween(course, LocalDate.parse("2026-12-28"), LocalDate.parse("2027-01-10")))
                .thenReturn(List.of());
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course)).thenReturn(List.of());
        XpTimelineService service = new XpTimelineService(movements, activities, enrollments, new DashboardProperties(5), Clock.fixed(Instant.parse("2027-01-05T00:00:00Z"), ZoneOffset.UTC));
        var result = service.timelineOf(course, LocalDate.parse("2026-12-28"), LocalDate.parse("2027-01-10"));
        assertThat(result.status()).isEqualTo("NO_DATA");
        assertThat(result.points()).isEmpty();
    }

    /** Mantiene semanas intermedias vacías y usa la zona argentina al asignar el movimiento. */
    @Test
    void countsMovementAndFillsEmptyIsoWeeksAcrossYearBoundary() {
        XpMovementRepository movements = mock(XpMovementRepository.class);
        DailyActivityRepository activities = mock(DailyActivityRepository.class);
        StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(movements.findCourseMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Collections.singletonList(
                        new Object[] {student, Instant.parse("2027-01-01T02:00:00Z"), 80L}));
        when(movements.findCourseActivityMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Collections.singletonList(
                        new Object[] {student, Instant.parse("2027-01-01T02:00:00Z")}));
        when(activities.findCohortActivityBetween(course, LocalDate.parse("2026-12-28"), LocalDate.parse("2027-01-10")))
                .thenReturn(List.of());
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course))
                .thenReturn(new ArrayList<>(java.util.Collections.nCopies(5, mock(com.utn.tpi.roadmap.entities.StudentCourseEntity.class))));
        XpTimelineService service = new XpTimelineService(movements, activities, enrollments, new DashboardProperties(5), Clock.fixed(Instant.parse("2027-01-05T00:00:00Z"), ZoneOffset.UTC));
        var result = service.timelineOf(course, LocalDate.parse("2026-12-28"), LocalDate.parse("2027-01-10"));
        assertThat(result.points()).extracting("period").containsExactly("2026-W53", "2027-W01");
        assertThat(result.points()).extracting("xpTotal").containsExactly(80L, 0L);
        assertThat(result.points()).extracting("activeStudents").containsExactly(1, 0);
        assertThat(result.generatedAt()).isEqualTo(Instant.parse("2027-01-05T00:00:00Z"));
    }

    /** Oculta XP y actividad semanal cuando la cohorte no alcanza la muestra mínima. */
    @Test
    void hidesTimelineMetricsForInsufficientSample() {
        XpMovementRepository movements = mock(XpMovementRepository.class);
        DailyActivityRepository activities = mock(DailyActivityRepository.class);
        StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        LocalDate date = LocalDate.parse("2026-01-05");
        when(movements.findCourseMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Collections.singletonList(
                        new Object[] {student, date.atStartOfDay(ZoneOffset.UTC).toInstant(), 900L}));
        when(activities.findCohortActivityBetween(course, date, date)).thenReturn(List.of());
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course))
                .thenReturn(List.of(mock(com.utn.tpi.roadmap.entities.StudentCourseEntity.class)));
        XpTimelineService service = new XpTimelineService(movements, activities, enrollments, new DashboardProperties(5),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        var result = service.timelineOf(course, date, date);

        assertThat(result.status()).isEqualTo("INSUFFICIENT_SAMPLE");
        assertThat(result.points()).hasSize(1);
        assertThat(result.points().getFirst().xpTotal()).isNull();
        assertThat(result.points().getFirst().activeStudents()).isNull();
    }

    /** Mantiene en cero las semanas intermedias sin XP ni actividad. */
    @Test
    void fillsEmptyWeeksBetweenObservedMovements() {
        XpMovementRepository movements = mock(XpMovementRepository.class);
        DailyActivityRepository activities = mock(DailyActivityRepository.class);
        StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(movements.findCourseMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(new Object[] {student, Instant.parse("2026-01-05T12:00:00Z"), 10L},
                        new Object[] {student, Instant.parse("2026-01-19T12:00:00Z"), 20L}));
        when(activities.findCohortActivityBetween(course, LocalDate.parse("2026-01-05"), LocalDate.parse("2026-01-25")))
                .thenReturn(List.of());
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course))
                .thenReturn(java.util.Collections.nCopies(5, mock(com.utn.tpi.roadmap.entities.StudentCourseEntity.class)));
        XpTimelineService service = new XpTimelineService(movements, activities, enrollments, new DashboardProperties(5),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        var result = service.timelineOf(course, LocalDate.parse("2026-01-05"), LocalDate.parse("2026-01-25"));
        assertThat(result.points()).extracting("xpTotal").containsExactly(10L, 0L, 20L);
    }

    /** Un movimiento no contado en el curso no aparece en la respuesta. */
    @Test
    void excludesNonCourseCountedMovement() {
        XpMovementRepository movements = mock(XpMovementRepository.class);
        DailyActivityRepository activities = mock(DailyActivityRepository.class);
        StudentCourseRepository enrollments = mock(StudentCourseRepository.class);
        UUID course = UUID.randomUUID();
        LocalDate date = LocalDate.parse("2026-01-05");
        when(movements.findCourseMovementsBetween(org.mockito.ArgumentMatchers.eq(course),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
        when(activities.findCohortActivityBetween(course, date, date)).thenReturn(List.of());
        when(enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(course)).thenReturn(List.of());
        XpTimelineService service = new XpTimelineService(movements, activities, enrollments, new DashboardProperties(5),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        assertThat(service.timelineOf(course, date, date).status()).isEqualTo("NO_DATA");
    }

    /** Rechaza rangos invertidos directamente en la capa de servicio. */
    @Test
    void rejectsInvalidRange() {
        XpTimelineService service = new XpTimelineService(mock(XpMovementRepository.class),
                mock(DailyActivityRepository.class), mock(StudentCourseRepository.class), new DashboardProperties(5), Clock.fixed(Instant.parse("2027-01-05T00:00:00Z"), ZoneOffset.UTC));
        assertThatThrownBy(() -> service.timelineOf(UUID.randomUUID(), LocalDate.parse("2026-01-02"),
                LocalDate.parse("2026-01-01"))).isInstanceOf(com.utn.tpi.roadmap.common.web.ApiException.class);
    }
}
