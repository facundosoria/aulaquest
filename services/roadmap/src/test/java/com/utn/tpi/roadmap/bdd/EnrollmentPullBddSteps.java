package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pasos de la reconciliación de matrículas contra Courses. */
public class EnrollmentPullBddSteps {

    /** Matrícula con fallback pull. */
    @Autowired
    private EnrollmentResolver enrollmentResolver;

    /** Doble del lote de participantes. */
    @Autowired
    private InMemoryCourseParticipantsClient participants;

    /** Filas de matrícula. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cohorte del escenario. */
    private UUID cohort;

    /** Alumno del escenario. */
    private UUID student;

    /** Lecturas hechas a Courses. */
    private AtomicInteger reads;

    /** Resultado de la última resolución. */
    private boolean enrolled;

    /** Prepara una cohorte nueva y cuenta las lecturas a Courses. */
    @Before
    public void prepareScenario() {
        cohort = UUID.randomUUID();
        student = UUID.randomUUID();
        reads = new AtomicInteger();
        participants.reset();
        participants.onRead(reads::incrementAndGet);
    }

    /** Devuelve el doble compartido a su estado inicial. */
    @After
    public void clearDouble() {
        participants.reset();
    }

    /** Courses reporta una matrícula que Roadmap no recibió por evento. */
    @Dado("una cohorte donde Courses reporta al alumno que Roadmap no conoce")
    public void coursesReportsTheStudent() {
        participants.setValidatedStudents(cohort, Set.of(student));
    }

    /** Courses reporta a otro alumno. */
    @Dado("una cohorte donde Courses no reporta al alumno")
    public void coursesDoesNotReportTheStudent() {
        participants.setValidatedStudents(cohort, Set.of(UUID.randomUUID()));
    }

    /** Falla la siguiente lectura de Courses. */
    @Dado("Courses no responde al próximo pull")
    public void coursesIsDown() {
        participants.setUnavailable(true);
    }

    /** Resuelve la matrícula con el fallback real. */
    @Cuando("se resuelve la matrícula del alumno")
    public void resolveEnrollment() {
        enrolled = enrollmentResolver.ensureEnrolled(cohort, student);
    }

    /** Repite la resolución dentro de la vigencia de la foto. */
    @Cuando("se resuelve otra vez la matrícula del alumno")
    public void resolveEnrollmentAgain() {
        resolveEnrollment();
    }

    /** La caída sube como indisponibilidad. */
    @Cuando("se resuelve la matrícula del alumno con Courses caído")
    public void resolveEnrollmentWhileCoursesIsDown() {
        assertThrows(ParticipantsUnavailableException.class, this::resolveEnrollment);
    }

    /** El alumno quedó matriculado. */
    @Entonces("el alumno queda matriculado")
    public void studentIsEnrolled() {
        assertTrue(enrolled);
    }

    /** El alumno sigue sin matrícula. */
    @Entonces("el alumno no queda matriculado")
    public void studentIsNotEnrolled() {
        assertFalse(enrolled);
    }

    /**
     * Cantidad de lecturas a Courses del escenario.
     * @param expected lecturas esperadas
     */
    @Entonces("se leyó Courses {int} vez")
    public void coursesWasRead(int expected) {
        assertEquals(expected, reads.get());
    }

    /** Una lectura fallida no dejó filas. */
    @Entonces("la matrícula queda indisponible y no se escribió ninguna fila")
    public void nothingWasWritten() {
        assertTrue(studentCourses.findByCourseCohortIdAndStudentId(cohort, student).isEmpty());
    }
}
