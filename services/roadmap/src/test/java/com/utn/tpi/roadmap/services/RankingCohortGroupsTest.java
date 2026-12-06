package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.dtos.GraphDtos;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-45 (T-45.1, T-45.8): el ranking es de la cohorte por defecto y usa la XP de
 * la cohorte. Un parámetro opcional {@code group_id} filtra por comisión y
 * recalcula los puestos entre los alumnos de esa comisión.
 */
@SpringBootTest
class RankingCohortGroupsTest {

    /** Comisión 2W1 de la cohorte. */
    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    /** Comisión 2W2 de la cohorte. */
    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    /** Servicio bajo prueba. */
    @Autowired
    private RankingService ranking;

    /** Matrículas reales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Doble de las comisiones de Courses (mode=stub en los tests). */
    @Autowired
    private InMemoryCourseGroupsClient courses;

    /** Cohorte del escenario, distinta en cada test. */
    private final UUID cohort = UUID.randomUUID();

    @Test
    void comparisonUsesTheSelectedGroupSampleInsteadOfTheLargerCohort() {
        UUID own = enroll(900);
        UUID other = enroll(500);
        courses.assign(cohort, own, GROUP_2W1);
        courses.assign(cohort, other, GROUP_2W1);
        for (int i = 0; i < 4; i++) {
            courses.assign(cohort, enroll(100), GROUP_2W2);
        }

        assertEquals("AVAILABLE", ranking.configuredStudentView(XpScope.ofCourse(cohort), own, null, null).comparison().status());
        var groupView = ranking.configuredStudentView(XpScope.ofCourse(cohort), own, GROUP_2W1.id(), null);
        assertEquals("INSUFFICIENT_SAMPLE", groupView.comparison().status());
        org.junit.jupiter.api.Assertions.assertNull(groupView.comparison().courseAverage());
        assertEquals(2, groupView.totalEnrolled());
    }

    @AfterEach
    void resetGroups() {
        courses.reset();
    }

    @Test
    @DisplayName("Un alumno en dos comisiones aparece una sola vez, con la XP de la cohorte")
    void studentInTwoGroupsAppearsOnce() {
        UUID inBoth = enroll(900);
        UUID inOne = enroll(500);
        courses.assign(cohort, inBoth, GROUP_2W1, GROUP_2W2);
        courses.assign(cohort, inOne, GROUP_2W1);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(2, view.totalEnrolled());
        assertEquals(List.of(inBoth, inOne), view.rows().stream().map(RankingRow::studentId).toList());
        assertEquals(900, view.rows().get(0).xpTotal());
        assertEquals(List.of(1, 2), view.rows().stream().map(RankingRow::position).toList());
    }

    @Test
    @DisplayName("Cohorte sin comisiones: el ranking se arma igual")
    void cohortWithoutGroupsIsRanked() {
        UUID first = enroll(700);
        UUID second = enroll(300);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), second, null, null);

        assertEquals(2, view.totalEnrolled());
        assertEquals(2, view.me().position());
        assertEquals(first, ranking.staffView(cohort).rows().get(0).studentId());
    }

    @Test
    @DisplayName("Alumnos de comisiones distintas compiten en el mismo ranking de la cohorte")
    void studentsOfDifferentGroupsShareTheRanking() {
        UUID from2w1 = enroll(400);
        UUID from2w2 = enroll(800);
        UUID withoutGroup = enroll(600);
        courses.assign(cohort, from2w1, GROUP_2W1);
        courses.assign(cohort, from2w2, GROUP_2W2);

        List<UUID> order = ranking.staffView(cohort).rows().stream().map(RankingRow::studentId).toList();

        assertEquals(List.of(from2w2, withoutGroup, from2w1), order);
    }

    @Test
    @DisplayName("El ranking no depende de Courses: con las comisiones caídas responde igual")
    void rankingDoesNotCallCourses() {
        UUID me = enroll(500);
        courses.assign(cohort, me, GROUP_2W1);
        courses.setUnavailable(true);

        assertEquals(1, ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null).me().position());
    }

    @Test
    @DisplayName("Con group_id solo aparecen los de la comisión, con puestos recalculados (D1)")
    void filteredByGroupRecalculatesPositions() {
        UUID ana = enroll(900);
        UUID beto = enroll(500);
        UUID caro = enroll(1200);
        courses.assign(cohort, ana, GROUP_2W1);
        courses.assign(cohort, beto, GROUP_2W1);
        courses.assign(cohort, caro, GROUP_2W2);

        StaffRankingView staff = ranking.staffView(cohort, GROUP_2W1.id());

        assertEquals(2, staff.totalEnrolled());
        assertEquals(List.of(ana, beto), staff.rows().stream().map(RankingRow::studentId).toList());
        assertEquals(1, staff.rows().get(0).position());
        assertEquals(2, staff.rows().get(1).position());

        StudentRankingView student = ranking.configuredStudentView(XpScope.ofCourse(cohort), ana, GROUP_2W1.id(), null);
        assertEquals(2, student.totalEnrolled());
        assertEquals(1, student.me().position());
        assertEquals(2, student.list().size());
    }

    @Test
    @DisplayName("Un alumno en dos comisiones aparece en el ranking filtrado de cada una")
    void studentInTwoGroupsAppearsInEachFilteredGroup() {
        UUID inBoth = enroll(900);
        UUID in2w1 = enroll(700);
        UUID in2w2 = enroll(1100);
        courses.assign(cohort, inBoth, GROUP_2W1, GROUP_2W2);
        courses.assign(cohort, in2w1, GROUP_2W1);
        courses.assign(cohort, in2w2, GROUP_2W2);

        StaffRankingView view2w1 = ranking.staffView(cohort, GROUP_2W1.id());
        StaffRankingView view2w2 = ranking.staffView(cohort, GROUP_2W2.id());

        assertTrue(view2w1.rows().stream().anyMatch(r -> r.studentId().equals(inBoth)));
        assertTrue(view2w2.rows().stream().anyMatch(r -> r.studentId().equals(inBoth)));
        assertEquals(1, view2w1.rows().stream().filter(r -> r.studentId().equals(inBoth))
                .findFirst().orElseThrow().position());
        assertEquals(2, view2w2.rows().stream().filter(r -> r.studentId().equals(inBoth))
                .findFirst().orElseThrow().position());
    }

    @Test
    @DisplayName("Alumno con comisión ajena lanza 403 group.not-member (D2)")
    void studentFilteringByForeignGroupThrows403() {
        UUID ana = enroll(900);
        courses.assign(cohort, ana, GROUP_2W1);

        ApiException ex = assertThrows(ApiException.class,
                () -> ranking.configuredStudentView(XpScope.ofCourse(cohort), ana, GROUP_2W2.id(), null));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        assertEquals("error.group.not-member", ex.getDetailMessageCode());
    }

    @Test
    @DisplayName("Staff con comisión inexistente lanza 404 group.not-found (D2)")
    void staffFilteringByNonExistentGroupThrows404() {
        UUID missing = UUID.randomUUID();

        ApiException ex = assertThrows(ApiException.class,
                () -> ranking.staffView(cohort, missing));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals("error.group.not-found", ex.getDetailMessageCode());
    }

    @Test
    @DisplayName("Alumno: available_groups trae solo sus comisiones (id y name)")
    void studentAvailableGroupsHasOnlyStudentGroups() {
        UUID ana = enroll(900);
        UUID beto = enroll(500);
        UUID inBoth = enroll(700);
        courses.assign(cohort, ana, GROUP_2W1);
        courses.assign(cohort, beto, GROUP_2W2);
        courses.assign(cohort, inBoth, GROUP_2W1, GROUP_2W2);

        StudentRankingView anaView = ranking.configuredStudentView(XpScope.ofCourse(cohort), ana, null, null);
        assertEquals(1, anaView.availableGroups().size());
        assertEquals(GROUP_2W1.id(), anaView.availableGroups().get(0).id());
        assertEquals(GROUP_2W1.name(), anaView.availableGroups().get(0).name());

        StudentRankingView bothView = ranking.configuredStudentView(XpScope.ofCourse(cohort), inBoth, null, null);
        assertEquals(2, bothView.availableGroups().size());
        assertEquals(List.of(GROUP_2W1.id(), GROUP_2W2.id()),
                bothView.availableGroups().stream().map(GraphDtos.GroupOption::id).toList());
        assertEquals(List.of(GROUP_2W1.name(), GROUP_2W2.name()),
                bothView.availableGroups().stream().map(GraphDtos.GroupOption::name).toList());
    }

    @Test
    @DisplayName("Staff: available_groups trae todas las comisiones de la cohorte")
    void staffAvailableGroupsHasAllCohortGroups() {
        UUID ana = enroll(900);
        UUID beto = enroll(500);
        courses.assign(cohort, ana, GROUP_2W1);
        courses.assign(cohort, beto, GROUP_2W2);

        StaffRankingView staff = ranking.staffView(cohort);
        assertEquals(2, staff.availableGroups().size());
        assertEquals(List.of(GROUP_2W1.id(), GROUP_2W2.id()),
                staff.availableGroups().stream().map(GraphDtos.GroupOption::id).toList());
        assertEquals(List.of(GROUP_2W1.name(), GROUP_2W2.name()),
                staff.availableGroups().stream().map(GraphDtos.GroupOption::name).toList());

        StaffRankingView staffFiltered = ranking.staffView(cohort, GROUP_2W1.id());
        assertEquals(2, staffFiltered.availableGroups().size());
        assertEquals(List.of(GROUP_2W1.id(), GROUP_2W2.id()),
                staffFiltered.availableGroups().stream().map(GraphDtos.GroupOption::id).toList());
    }

    @Test
    @DisplayName("Courses caído: con group_id lanza 503; sin group_id degrada con available_groups vacío")
    void coursesDownBehaviorWithAndWithoutGroupId() {
        UUID me = enroll(500);
        courses.assign(cohort, me, GROUP_2W1);
        courses.setUnavailable(true);

        StudentRankingView student = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);
        assertEquals(1, student.me().position());
        assertTrue(student.availableGroups().isEmpty());

        StaffRankingView staff = ranking.staffView(cohort);
        assertEquals(1, staff.totalEnrolled());
        assertTrue(staff.availableGroups().isEmpty());

        ApiException studentEx = assertThrows(ApiException.class,
                () -> ranking.configuredStudentView(XpScope.ofCourse(cohort), me, GROUP_2W1.id(), null));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, studentEx.getStatusCode());

        ApiException staffEx = assertThrows(ApiException.class,
                () -> ranking.staffView(cohort, GROUP_2W1.id()));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, staffEx.getStatusCode());
    }

    @Test
    @DisplayName("Courses responde 404: sin group_id el ranking degrada con available_groups vacío")
    void coursesCohortNotFoundWithoutGroupIdDegrades() {
        UUID me = enroll(500);
        courses.assign(cohort, me, GROUP_2W1);
        courses.setCohortMissing(true);

        StudentRankingView student = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);
        assertEquals(1, student.me().position());
        assertTrue(student.availableGroups().isEmpty());

        StaffRankingView staff = ranking.staffView(cohort);
        assertEquals(1, staff.totalEnrolled());
        assertTrue(staff.availableGroups().isEmpty());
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
