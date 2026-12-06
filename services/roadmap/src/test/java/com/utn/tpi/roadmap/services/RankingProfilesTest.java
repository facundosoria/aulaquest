package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.users.InMemoryUserProfilesClient;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-24 (T-24.3): el ranking del profesor suma el perfil de Users a cada
 * fila y, si Users no lo tiene o no responde, la fila sale con el seudónimo
 * «Estudiante #NN». El ranking se ve aunque Users esté caído.
 */
@SpringBootTest
class RankingProfilesTest {

    /** Servicio bajo prueba. */
    @Autowired
    private RankingService ranking;

    /** Matrículas reales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Doble de los perfiles de Users (mode=stub en los tests). */
    @Autowired
    private InMemoryUserProfilesClient users;

    /** Cohorte del escenario, distinta en cada test. */
    private final UUID cohort = UUID.randomUUID();

    @BeforeEach
    @AfterEach
    void resetUsers() {
        users.reset();
    }

    @Test
    @DisplayName("El profesor ve nombre, apellido, legajo y avatar de cada alumno")
    void staffRowsCarryTheProfile() {
        UUID ana = enroll(900);
        users.register(new UserProfile(ana, "Camila", "Sosa", "404909", "https://cdn/ana.png"));

        RankingRow row = ranking.staffView(cohort).rows().get(0);

        assertEquals(ana, row.studentId());
        assertEquals(new RowProfile("Camila", "Sosa", "404909", "https://cdn/ana.png"), row.profile());
        assertNull(row.pseudonym());
    }

    @Test
    @DisplayName("Un alumno que Users no tiene sale con seudónimo; el resto, con su perfil")
    void unknownStudentFallsBackToThePseudonym() {
        UUID ana = enroll(900);
        UUID beto = enroll(500);
        users.register(new UserProfile(ana, "Camila", "Sosa", null, null));

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals("Camila", view.rows().get(0).profile().firstNames());
        assertEquals(beto, view.rows().get(1).studentId());
        assertNull(view.rows().get(1).profile());
        assertEquals("Estudiante #02", view.rows().get(1).pseudonym());
    }

    @Test
    @DisplayName("Con Users caído el ranking se ve igual, con seudónimos y sin insistir por cada alumno")
    void rankingSurvivesUsersDown() {
        UUID first = enroll(900);
        enroll(700);
        enroll(500);
        users.setUnavailable(true);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(3, view.totalEnrolled());
        assertEquals(first, view.rows().get(0).studentId());
        assertEquals("Estudiante #01", view.rows().get(0).pseudonym());
        assertTrue(view.rows().stream().allMatch(row -> row.profile() == null && row.pseudonym() != null));
        assertEquals(1, users.calls());
    }

    @Test
    @DisplayName("La vista del alumno lleva perfiles públicos sin legajo y avisa si falta alguno")
    void studentViewUsesPublicProfilesWithoutFileNumbers() {
        UUID me = enroll(900);
        UUID neighbor = enroll(500);
        users.register(new UserProfile(me, "Camila", "Sosa", "404909", null));

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertEquals(new RowProfile("Camila", "Sosa", null, null), view.me().profile());
        assertEquals(neighbor, view.list().getLast().studentId());
        assertEquals("Estudiante #02", view.list().getLast().pseudonym());
        assertEquals(com.utn.tpi.roadmap.models.RankingDataStatus.DEGRADED, view.dataStatus());
    }

    private UUID enroll(long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        studentCourses.saveAndFlush(enrollment);
        return enrollment.getStudentId();
    }
}
