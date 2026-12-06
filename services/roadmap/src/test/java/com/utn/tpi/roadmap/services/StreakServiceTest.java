package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.StreakService.StreakView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * HU-73, T-73.2: cálculo de la racha vigente y la máxima. Replica los tres
 * escenarios BDD con reloj fijo en la zona de los alumnos.
 */
@SpringBootTest
class StreakServiceTest {

    /** Mediodía de Argentina en un día fijo. */
    private static final Instant NOON = Instant.parse("2026-10-15T15:00:00Z");

    @Autowired
    private DailyActivityRepository activities;

    @Autowired
    private DailyActivityWriter activityWriter;

    @Autowired
    private StudentCourseRepository studentCourses;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private StreakService fixedDays() {
        return new StreakService(activities, studentCourses, Clock.fixed(NOON, ZoneOffset.UTC));
    }

    @BeforeEach
    void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    @Test
    void threeDaysInARowShowStreakThree() {
        registerDays(2026, 10, 15, 2026, 10, 14, 2026, 10, 13);

        StreakView view = fixedDays().view(student, course);

        assertEquals(3, view.current());
        assertEquals(3, view.max());
    }

    @Test
    void afterSkippingADayTheStreakRestartsAndKeepsTheMax() {
        registerDays(2026, 10, 10, 2026, 10, 9, 2026, 10, 8);
        registerDays(2026, 10, 15);

        StreakView view = fixedDays().view(student, course);

        assertEquals(1, view.current());
        assertEquals(3, view.max());
    }

    @Test
    void yesterdayWithoutTodayKeepsTheLiveStreak() {
        registerDays(2026, 10, 14, 2026, 10, 13);

        StreakView view = fixedDays().view(student, course);

        assertEquals(2, view.current());
        assertEquals(2, view.max());
    }

    @Test
    void withoutActivityTheStreakIsZero() {
        StreakView view = fixedDays().view(UUID.randomUUID(), course);

        assertEquals(0, view.current());
        assertEquals(0, view.max());
    }

    @Test
    void todayAloneCountsAsStreakOne() {
        registerDays(2026, 10, 15);

        StreakView view = fixedDays().view(student, course);

        assertEquals(1, view.current());
        assertEquals(1, view.max());
    }

    @Test
    void twoStudentsInSameCourseAreIndependent() {
        UUID otherStudent = UUID.randomUUID();
        enroll(otherStudent, course);
        registerDays(2026, 10, 15, 2026, 10, 14, 2026, 10, 13);
        activityWriter.save(otherStudent, course, LocalDate.of(2026, 10, 15));

        StreakView mine = fixedDays().view(student, course);
        StreakView other = fixedDays().view(otherStudent, course);

        assertEquals(3, mine.current());
        assertEquals(1, other.current());
        assertEquals(3, mine.max());
        assertEquals(1, other.max());
    }

    @Test
    void sameStudentInDifferentCoursesAreIndependent() {
        UUID otherCourse = UUID.randomUUID();
        enroll(student, otherCourse);
        registerDays(2026, 10, 15, 2026, 10, 14);
        activityWriter.save(student, otherCourse, LocalDate.of(2026, 10, 15));

        StreakView main = fixedDays().view(student, course);
        StreakView secondary = fixedDays().view(student, otherCourse);

        assertEquals(2, main.current());
        assertEquals(1, secondary.current());
        assertEquals(2, main.max());
        assertEquals(1, secondary.max());
    }

    @Test
    void futureActivityDoesNotCount() {
        registerDays(2026, 10, 16);

        StreakView view = fixedDays().view(student, course);

        assertEquals(0, view.current());
        assertEquals(0, view.max());
    }

    @Test
    void maxStreakReflectsHistoryEvenWhenCacheIsHigher() {
        registerDays(2026, 10, 10, 2026, 10, 9, 2026, 10, 8);
        studentCourses.updateMaxStreak(course, student, 5);

        StreakView view = fixedDays().view(student, course);

        assertEquals(0, view.current());
        assertEquals(3, view.max());
    }

    @Test
    void gapOfExactlyOneDayResetsStreakToOne() {
        registerDays(2026, 10, 15, 2026, 10, 13);

        StreakView view = fixedDays().view(student, course);

        assertEquals(1, view.current());
        assertEquals(1, view.max());
    }

    @Test
    void lateNightArgentinaStillCountsAsToday() {
        registerDays(2026, 10, 15);
        Instant lateNightUtc = Instant.parse("2026-10-16T02:59:00Z");

        StreakView view = serviceAt(lateNightUtc).view(student, course);

        assertEquals(1, view.current());
        assertEquals(1, view.max());
    }

    @Test
    void updateMaxStreakPersistsLongestRunFromHistory() {
        registerDays(2026, 10, 10, 2026, 10, 9, 2026, 10, 8);
        registerDays(2026, 10, 15, 2026, 10, 14);

        fixedDays().updateMaxStreak(student, course, LocalDate.of(2026, 10, 15));

        assertEquals(3, storedMax());
    }

    @Test
    void updateMaxStreakIncludesJustRegisteredDayEvenIfNotYetCommitted() {
        registerDays(2026, 10, 15, 2026, 10, 14);

        fixedDays().updateMaxStreak(student, course, LocalDate.of(2026, 10, 13));

        assertEquals(3, storedMax());
    }

    @Test
    void viewDoesNotWriteCache() {
        registerDays(2026, 10, 15, 2026, 10, 14);

        fixedDays().view(student, course);

        assertEquals(0, storedMax());
    }

    @ParameterizedTest
    @CsvSource({
        "2026-10-16T02:59:59Z, 1",
        "2026-10-16T03:00:00Z, 1",
        "2026-10-17T02:59:59Z, 1",
        "2026-10-17T03:00:00Z, 0"
    })
    void localDayBoundaryExpiresCurrentStreakButPreservesMaximum(String instant, int expectedCurrent) {
        registerDays(2026, 10, 15);

        StreakView view = serviceAt(Instant.parse(instant)).view(student, course);

        assertEquals(expectedCurrent, view.current());
        assertEquals(1, view.max());
    }

    @Test
    void lateActivityBridgesHistoricalGapAndRecomputesCurrentAndMaximum() {
        registerDays(2026, 10, 13, 2026, 10, 15);
        assertEquals(new StreakView(1, 1), fixedDays().view(student, course));

        activityWriter.save(student, course, LocalDate.of(2026, 10, 14));
        fixedDays().updateMaxStreak(student, course, LocalDate.of(2026, 10, 14));

        assertEquals(new StreakView(3, 3), fixedDays().view(student, course));
        assertEquals(3, storedMax());
    }

    /**
     * Crea una matrícula extra para tests de aislamiento.
     * @param studentId alumno
     * @param courseCohortId cohorte
     */
    private void enroll(UUID studentId, UUID courseCohortId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseCohortId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    /**
     * Servicio con el reloj fijo en otro instante (para cortes horarios).
     * @param instant instante UTC
     * @return servicio con ese reloj
     */
    private StreakService serviceAt(Instant instant) {
        return new StreakService(activities, studentCourses, Clock.fixed(instant, ZoneOffset.UTC));
    }

    /**
     * Registra días con actividad directo en la tabla.
     * @param dates ternas año, mes, día
     */
    private void registerDays(int... dates) {
        for (int i = 0; i < dates.length; i += 3) {
            activityWriter.save(student, course, LocalDate.of(dates[i], dates[i + 1], dates[i + 2]));
        }
    }

    /**
     * Máxima guardada para el alumno.
     * @return la máxima persistida
     */
    private int storedMax() {
        return studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getMaxStreak();
    }
}
