package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.CourseCohortSyncService;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pasos del orden de los eventos de matrícula de Courses. */
public class EnrollmentEventsBddSteps {

    /** Aplica los eventos de matrícula. */
    @Autowired
    private CourseCohortSyncService enrollments;

    /** Filas de matrícula. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cohorte del escenario. */
    private UUID cohort;

    /** Alumno del escenario. */
    private UUID student;

    /** Prepara una matrícula nueva para cada escenario. */
    @Before
    public void prepareScenario() {
        cohort = UUID.randomUUID();
        student = UUID.randomUUID();
    }

    private static Instant at(int hour) {
        return Instant.parse("2026-10-01T%02d:00:00Z".formatted(hour));
    }

    private boolean active() {
        return studentCourses.findByCourseCohortIdAndStudentId(cohort, student)
                .map(StudentCourseEntity::isActive).orElse(false);
    }

    /**
     * Alta inicial.
     * @param hour hora del hecho
     */
    @Dado("un alumno inscripto por un evento de las {int}:00")
    public void enrolled(int hour) {
        enrollments.enrollStudent(cohort, student, at(hour));
    }

    /**
     * Alta de otra matrícula del mismo alumno.
     * @param hour hora del hecho
     */
    @Dado("Roadmap recibe el alta de su reinscripción de las {int}:00")
    public void reenrolled(int hour) {
        enrollments.enrollStudent(cohort, student, at(hour));
    }

    /**
     * Baja recibida en orden.
     * @param hour hora del hecho
     */
    @Dado("Roadmap recibe la baja de las {int}:00")
    public void unenrolled(int hour) {
        enrollments.unenrollStudent(cohort, student, at(hour));
    }

    /**
     * Baja recibida después de un hecho más nuevo.
     * @param hour hora del hecho
     */
    @Cuando("llega tarde la baja de las {int}:00")
    public void lateUnenrollment(int hour) {
        enrollments.unenrollStudent(cohort, student, at(hour));
    }

    /**
     * Reentrega de un alta ya aplicada.
     * @param hour hora del hecho
     */
    @Cuando("se repite el alta de las {int}:00")
    public void replayedEnrollment(int hour) {
        enrollments.enrollStudent(cohort, student, at(hour));
    }

    /**
     * Alta nueva.
     * @param hour hora del hecho
     */
    @Cuando("llega el alta de las {int}:00")
    public void newerEnrollment(int hour) {
        enrollments.enrollStudent(cohort, student, at(hour));
    }

    /**
     * Baja recibida sin que Roadmap conozca la matrícula.
     * @param hour hora del hecho
     */
    @Dado("Roadmap recibe primero la baja de las {int}:00")
    public void unenrolledBeforeTheEnrollment(int hour) {
        enrollments.unenrollStudent(cohort, student, at(hour));
    }

    /**
     * Alta publicada después de su baja.
     * @param hour hora del hecho
     */
    @Cuando("llega el alta atrasada de las {int}:00")
    public void lateEnrollment(int hour) {
        enrollments.enrollStudent(cohort, student, at(hour));
    }

    /** La matrícula quedó activa. */
    @Entonces("el alumno sigue con matrícula activa")
    public void stillActive() {
        assertTrue(active());
    }

    /** La matrícula quedó inactiva. */
    @Entonces("el alumno sigue sin matrícula activa")
    public void stillInactive() {
        assertFalse(active());
    }
}
