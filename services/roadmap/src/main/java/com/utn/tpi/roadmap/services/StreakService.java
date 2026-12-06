package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.entities.DailyActivityEntity;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Racha de días con actividad (HU-73, T-73.2). La vigente y la máxima se
 * derivan del historial append-only de {@code daily_activity} (T-73.1).
 * La máxima guardada en {@code student_course} es solo un caché que se
 * actualiza al registrar una nueva actividad. Es cosmética: no habilita ni
 * bloquea nada.
 */
@Service
public class StreakService {

    /** Días con actividad. */
    private final DailyActivityRepository activities;

    /** Matrículas, para leer y guardar la máxima. */
    private final StudentCourseRepository studentCourses;

    /** Reloj del día calendario; fijo en tests. */
    private final Clock clock;

    /**
     * @param repository días con actividad
     * @param enrollments matrículas por cohorte y alumno
     */
    @Autowired
    public StreakService(DailyActivityRepository repository, StudentCourseRepository enrollments) {
        this(repository, enrollments, Clock.systemUTC());
    }

    /**
     * Solo tests: reloj fijo para el corte del día.
     * @param repository días con actividad
     * @param enrollments matrículas por cohorte y alumno
     * @param streakClock reloj utilizado para derivar el hoy
     */
    StreakService(DailyActivityRepository repository, StudentCourseRepository enrollments,
                  Clock streakClock) {
        this.activities = Objects.requireNonNull(repository, "repository");
        this.studentCourses = Objects.requireNonNull(enrollments, "enrollments");
        this.clock = Objects.requireNonNull(streakClock, "streakClock");
    }

    /**
     * Racha vigente y máxima de un alumno en una cohorte.
     * @param current días seguidos hasta hoy (o ayer, si hoy aún no hay)
     * @param max máxima run del historial
     */
    public record StreakView(int current, int max) {
    }

    /**
     * Calcula vigente y máxima real desde el historial; no escribe.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @return racha vigente y máxima
     */
    public StreakView view(UUID studentId, UUID courseCohortId) {
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(courseCohortId, "courseCohortId");
        LocalDate today = LocalDate.now(clock.withZone(StudentZone.ID));
        Set<LocalDate> days = daysOf(studentId, courseCohortId, today);
        int current = currentOf(days, today);
        int max = longestRun(days);
        return new StreakView(current, max);
    }

    /** Racha vigente hasta hoy o ayer si hoy no hubo actividad.
     * @param days días registrados
     * @param today fecha local actual
     * @return cantidad de días consecutivos vigentes
     */
    public int currentOf(Set<LocalDate> days, LocalDate today) {
        int current = runEnding(days, today);
        return current == 0 ? runEnding(days, today.minusDays(1)) : current;
    }

    /**
     * Recalcula la máxima del historial y actualiza el caché.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param justRegistered día recién registrado
     */
    public void updateMaxStreak(UUID studentId, UUID courseCohortId, LocalDate justRegistered) {
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(courseCohortId, "courseCohortId");
        Objects.requireNonNull(justRegistered, "justRegistered");
        LocalDate today = LocalDate.now(clock.withZone(StudentZone.ID));
        Set<LocalDate> days = daysOf(studentId, courseCohortId, today);
        if (!justRegistered.isAfter(today)) {
            days.add(justRegistered);
        }
        int max = longestRun(days);
        studentCourses.updateMaxStreak(courseCohortId, studentId, max);
    }

    /**
     * Días con actividad hasta el corte; los futuros se descartan.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param upTo fecha límite inclusive
     * @return días registrados hasta el corte
     */
    private Set<LocalDate> daysOf(UUID studentId, UUID courseCohortId, LocalDate upTo) {
        return activities.findByStudentIdAndCourseCohortId(studentId, courseCohortId)
                .stream()
                .map(DailyActivityEntity::getActivityDay)
                .filter(day -> !day.isAfter(upTo))
                .collect(Collectors.toSet());
    }

    /**
     * Largo del run consecutivo que termina en {@code end}.
     * @param days días con actividad
     * @param end último día del run
     * @return días seguidos; 0 si {@code end} no tiene actividad
     */
    private int runEnding(Set<LocalDate> days, LocalDate end) {
        int run = 0;
        LocalDate day = end;
        while (days.contains(day)) {
            run++;
            day = day.minusDays(1);
        }
        return run;
    }

    /**
     * Run consecutivo más largo del historial.
     * @param days días con actividad
     * @return máxima cantidad de días seguidos; 0 si no hay días
     */
    private int longestRun(Set<LocalDate> days) {
        if (days.isEmpty()) {
            return 0;
        }
        List<LocalDate> sorted = new ArrayList<>(days);
        sorted.sort(LocalDate::compareTo);
        int max = 1;
        int current = 1;
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).minusDays(1).equals(sorted.get(i - 1))) {
                current++;
                max = Math.max(max, current);
            } else {
                current = 1;
            }
        }
        return max;
    }
}
