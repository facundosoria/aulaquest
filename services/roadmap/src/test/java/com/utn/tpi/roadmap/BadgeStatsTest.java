package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Estadísticas de insignias para el profesor: cuántos alumnos ganaron cada una en su curso.
 */
@SpringBootTest
class BadgeStatsTest {

    private static final String API = "/api/roadmap";

    /** Explorador (V17): insignia fija del sistema. */
    private static final UUID EXPLORER = UUID.fromString("b0d6e000-0000-4000-8000-000000000006");

    /** Pionero (V17): otra fija, que nadie gana en la prueba. */
    private static final UUID PIONEER = UUID.fromString("b0d6e000-0000-4000-8000-000000000008");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BadgeAwardRepository awards;

    @Autowired
    private StudentCourseRepository studentCourses;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID owner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(owner, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
    }

    /** Cada insignia trae cuántos la ganaron (0 si nadie) y el total de alumnos activos del curso. */
    @Test
    void countsWhoEarnedEachBadgeAgainstTheActiveStudents() throws Exception {
        UUID first = enroll(true);
        UUID second = enroll(true);
        enroll(true);
        enroll(false);
        award(first, EXPLORER);
        award(second, EXPLORER);

        String body = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(List.of(2), JsonPath.read(body, "$.data[?(@.badge_id=='" + EXPLORER + "')].earned"));
        assertEquals(List.of(0), JsonPath.read(body, "$.data[?(@.badge_id=='" + PIONEER + "')].earned"));
        assertEquals(List.of(3), JsonPath.read(body, "$.data[?(@.badge_id=='" + EXPLORER + "')].total_students"));
    }

    /** Un alumno dado de baja no suma: nunca puede haber más ganadores que alumnos activos. */
    @Test
    void doesNotCountWhoLeftTheCourse() throws Exception {
        UUID active = enroll(true);
        UUID left = enroll(false);
        award(active, EXPLORER);
        award(left, EXPLORER);

        String body = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(List.of(1), JsonPath.read(body, "$.data[?(@.badge_id=='" + EXPLORER + "')].earned"));
        assertEquals(List.of(1), JsonPath.read(body, "$.data[?(@.badge_id=='" + EXPLORER + "')].total_students"));
    }

    /** Lo ganado en otro curso no cuenta. */
    @Test
    void doesNotCountAwardsOfAnotherCourse() throws Exception {
        UUID student = enroll(true);
        awards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(UUID.randomUUID()).studentId(student)
                .badgeId(EXPLORER).awardedAt(Instant.now()).build());

        String body = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(List.of(0), JsonPath.read(body, "$.data[?(@.badge_id=='" + EXPLORER + "')].earned"));
    }

    /** Un profesor ajeno al curso no ve sus estadísticas. */
    @Test
    void foreignProfessorCannotSeeTheStats() throws Exception {
        mvc.perform(get(url()).with(actingAs(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    private UUID enroll(boolean active) {
        UUID student = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(active);
        studentCourses.save(state);
        return student;
    }

    private void award(UUID student, UUID badge) {
        awards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(course).studentId(student)
                .badgeId(badge).awardedAt(Instant.now()).build());
    }

    private String url() {
        return API + "/courses/" + course + "/badges/stats";
    }

    private static RequestPostProcessor actingAs(UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
