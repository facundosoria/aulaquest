package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #508: el alumno matriculado abre su SSE del curso y recibe solo avisos que no revelan datos de otros. El
 * ranking cambia para todo el curso; una insignia ganada, solo para quien la ganó. Seguridad y autorización
 * reales; la matrícula se controla con un doble.
 */
@SpringBootTest
class StudentEventsTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    /** El router que usan todos los emisores del servicio. */
    @Autowired
    private CourseEventSink events;

    /** Courses: la organización de la cohorte. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Matrícula: todos matriculados salvo {@link #outsider}. */
    @MockitoBean
    private EnrollmentResolver enrollments;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID otherCourse = UUID.randomUUID();

    private final UUID ana = UUID.randomUUID();

    private final UUID beto = UUID.randomUUID();

    private final UUID outsider = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        RoadmapTestSupport.allowTestOrganization(ownership);
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", course))
                .when(enrollments).requireEnrolled(course, outsider);
    }

    /** El alumno matriculado recibe el evento de conexión. */
    @Test
    void anEnrolledStudentOpensTheStreamAndGetsConnected() throws Exception {
        MvcResult stream = open(course, ana);

        assertThat(contentOf(stream)).contains("event:connected").contains(course.toString());
    }

    /** Un cambio de progreso invalida el ranking de todos los alumnos del curso, y de ningún otro curso. */
    @Test
    void progressChangesTheRankingOfEveryStudentOfTheCourseOnly() throws Exception {
        MvcResult anaStream = open(course, ana);
        MvcResult betoStream = open(course, beto);
        MvcResult otherCourseStream = open(otherCourse, ana);

        events.publish(course, CourseEventSink.PROGRESS_CHANGED, Map.of("student_id", beto));

        assertThat(contentOf(anaStream)).contains("event:ranking_changed").doesNotContain(beto.toString());
        assertThat(contentOf(betoStream)).contains("event:ranking_changed").doesNotContain(beto.toString());
        assertThat(contentOf(otherCourseStream)).doesNotContain("ranking_changed");
    }

    /** Una insignia ganada se avisa solo al alumno que la ganó, sin ids. */
    @Test
    void anAwardedBadgeNotifiesOnlyTheStudentWhoEarnedIt() throws Exception {
        MvcResult anaStream = open(course, ana);
        MvcResult betoStream = open(course, beto);
        UUID badge = UUID.randomUUID();

        events.badgesChanged(course, CourseEventSink.AWARDED, badge, ana);

        assertThat(contentOf(anaStream)).contains("event:badges_changed").contains("\"change\":\"awarded\"")
                .doesNotContain(badge.toString());
        assertThat(contentOf(betoStream)).doesNotContain("badges_changed");
    }

    /** Un cambio del catálogo se avisa a todos los alumnos del curso, sin el id de la insignia. */
    @Test
    void aCatalogChangeNotifiesEveryStudentWithoutTheBadgeId() throws Exception {
        MvcResult anaStream = open(course, ana);
        MvcResult betoStream = open(course, beto);
        UUID badge = UUID.randomUUID();

        events.badgesChanged(course, CourseEventSink.CATALOG, badge, null);

        for (MvcResult stream : new MvcResult[] {anaStream, betoStream}) {
            assertThat(contentOf(stream)).contains("event:badges_changed").contains("\"change\":\"catalog\"")
                    .doesNotContain(badge.toString());
        }
    }

    /** Los avisos de roadmaps y los de recuperación son solo del staff: el alumno no los recibe. */
    @Test
    void staffOnlyEventsDoNotReachStudents() throws Exception {
        MvcResult anaStream = open(course, ana);

        events.roadmapsChanged(course, CourseEventSink.CREATED, UUID.randomUUID());
        events.publish(course, "recovery_job_updated", Map.of("job_id", UUID.randomUUID()));

        assertThat(contentOf(anaStream)).doesNotContain("roadmaps_changed").doesNotContain("recovery_job_updated");
    }

    /** Un alumno sin matrícula activa no abre el stream. */
    @Test
    void aStudentWithoutEnrollmentIsForbidden() throws Exception {
        mvc.perform(get(url(course)).with(actingAs(Roles.STUDENT, outsider))).andExpect(status().isForbidden());
    }

    /** El stream de alumno es solo para alumnos: el 403 sale del rol, aunque el usuario esté matriculado. */
    @Test
    void onlyStudentsCanOpenTheStudentStream() throws Exception {
        for (String role : new String[] {Roles.COURSE_PROFESSOR, Roles.ADMIN, Roles.GESTOR}) {
            UUID enrolledStaff = UUID.randomUUID();
            mvc.perform(get(url(course)).with(actingAs(role, enrolledStaff))).andExpect(status().isForbidden());
            verify(enrollments, never()).requireEnrolled(course, enrolledStaff);
        }
    }

    /** Un token de servicio no abre el stream de alumno: lo corta {@code PERSONS_ONLY}, antes de la matrícula. */
    @Test
    void aServiceTokenCannotOpenTheStudentStream() throws Exception {
        mvc.perform(get(url(course)).with(request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.student-progress.read");
            return request;
        })).andExpect(status().isForbidden());
    }

    /** Un curso de otra organización responde el mismo 404 que uno inexistente, sin revelar que existe. */
    @Test
    void aCourseOfAnotherOrganizationIsNotFound() throws Exception {
        UUID foreignCourse = UUID.randomUUID();
        when(ownership.isInOrganization(foreignCourse, TestOrganization.ID)).thenReturn(false);

        mvc.perform(get(url(foreignCourse)).with(actingAs(Roles.STUDENT, ana))).andExpect(status().isNotFound());
    }

    /** Un alumno no puede abrir el stream del staff del curso. */
    @Test
    void aStudentCannotOpenTheStaffStream() throws Exception {
        mvc.perform(get(API + "/courses/" + course + "/events").with(actingAs(Roles.STUDENT, ana)))
                .andExpect(status().isForbidden());
    }

    private MvcResult open(UUID courseId, UUID studentId) throws Exception {
        return mvc.perform(get(url(courseId)).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(request().asyncStarted())
                .andReturn();
    }

    private static String url(UUID courseId) {
        return API + "/courses/" + courseId + "/students/me/events";
    }

    private static String contentOf(MvcResult stream) throws Exception {
        return stream.getResponse().getContentAsString();
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }
}
