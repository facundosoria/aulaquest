package com.utn.tpi.roadmap.services.dashboard;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.TimelinePoint;
import com.utn.tpi.roadmap.dtos.CohortDashboardDtos.XpTimelineView;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.DayOfWeek;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Agrupa movimientos de curso en semanas ISO. */
@Service
@RequiredArgsConstructor
public class XpTimelineService {
    /** Máximo de semanas permitido en un rango. */
    private static final int MAX_RANGE_WEEKS = 53;
    /** Ledger de XP del curso. */
    private final XpMovementRepository movements;
    /** Actividad diaria de cohorte. */
    private final DailyActivityRepository activities;
    /** Matrículas para el umbral de muestra. */
    private final StudentCourseRepository enrollments;
    /** Configuración del tamaño mínimo de muestra. */
    private final DashboardProperties properties;
    /** Reloj para las marcas de generación. */
    private final Clock clock;

    /** Calcula la serie semanal para el rango inclusivo solicitado.
     * @param courseCohortId cohorte consultada
     * @param from fecha inicial inclusiva
     * @param to fecha final inclusiva
     * @return serie semanal
     */
    @Transactional(readOnly = true)
    public XpTimelineView timelineOf(UUID courseCohortId, LocalDate from, LocalDate to) {
        if (from.isAfter(to) || from.isBefore(to.minusWeeks(MAX_RANGE_WEEKS))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "timeline.range-invalid");
        }
        Instant start = from.atStartOfDay(StudentZone.ID).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(StudentZone.ID).toInstant();
        Map<String, Long> xp = new HashMap<>();
        Map<String, Set<UUID>> active = new HashMap<>();
        for (Object[] row : movements.findCourseMovementsBetween(courseCohortId, start, end)) {
            String week = week(((Instant) row[1]).atZone(StudentZone.ID).toLocalDate());
            xp.merge(week, ((Number) row[2]).longValue(), Long::sum);
        }
        for (Object[] row : movements.findCourseActivityMovementsBetween(courseCohortId, start, end)) {
            addActive(active, week(((Instant) row[1]).atZone(StudentZone.ID).toLocalDate()), (UUID) row[0]);
        }
        for (Object[] row : activities.findCohortActivityBetween(courseCohortId, from, to)) {
            addActive(active, week((LocalDate) row[1]), (UUID) row[0]);
        }
        List<TimelinePoint> points = new ArrayList<>();
        LocalDate weekStart = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastStart = to.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (LocalDate cursor = weekStart; !cursor.isAfter(lastStart); cursor = cursor.plusWeeks(1)) {
            String key = week(cursor);
            appendPoint(points, key, xp, active);
        }
        boolean any = !xp.isEmpty() || !active.isEmpty();
        int roster = enrollments.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(courseCohortId).size();
        boolean small = roster < properties.minSample();
        if (!any) {
            points = List.of();
        }
        if (small) {
            points = points.stream().map(point -> new TimelinePoint(point.period(), null, null)).toList();
        }
        return new XpTimelineView(courseCohortId, Instant.now(clock), "week", from, to,
                !any ? "NO_DATA" : small ? "INSUFFICIENT_SAMPLE" : "AVAILABLE", points);
    }

    /** Agrega una persona a los activos semanales.
     * @param active conjunto de alumnos por semana
     * @param week semana ISO
     * @param studentId alumno activo
     */
    private static void addActive(Map<String, Set<UUID>> active, String week, UUID studentId) {
        active.computeIfAbsent(week, ignored -> new HashSet<>()).add(studentId);
    }
    /** Agrega un punto semanal con valores vacíos reales en cero.
     * @param points salida
     * @param week semana ISO
     * @param xp XP por semana
     * @param active alumnos por semana
     */
    private static void appendPoint(List<TimelinePoint> points, String week, Map<String, Long> xp,
                                    Map<String, Set<UUID>> active) {
        points.add(new TimelinePoint(week, xp.getOrDefault(week, 0L), active.getOrDefault(week, Set.of()).size()));
    }
    /** Formatea una fecha en clave de semana ISO.
     * @param date fecha calendario
     * @return año-semana ISO
     */
    private static String week(TemporalAccessor date) {
        return String.format(Locale.ROOT, "%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR),
                date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }
}
