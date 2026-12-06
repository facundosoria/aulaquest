package ar.edu.utn.frc.tup.p4.progress;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.StreakProgressController;
import ar.edu.utn.frc.tup.p4.progress.service.StreakProgressQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StreakProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** HTTP contract and access boundaries of the streak progress endpoint. */
@SpringBootTest(classes = {ProgressWebFixture.class, StreakProgressController.class})
@AutoConfigureMockMvc
class StreakProgressWebTest {

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final String PATH = "/api/engine-challenge/courses/" + COURSE_ID + "/streaks/me";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StreakProgressQueries streakProgressQueries;

    @Test
    void returnsTheWireContractForAnAuthenticatedStudent() throws Exception {
        when(streakProgressQueries.getStreakProgress(
                TestOrganizations.TEST_ORGANIZATION, COURSE_ID, STUDENT_ID))
                .thenReturn(new StreakProgressResponse(
                        new StreakProgressResponse.DailyGoal(true, 2, 3, false, 50, 100),
                        new StreakProgressResponse.Daily(true, "ANY_PASSED", 12, 3, true, 5, 20, 20, 40),
                        new StreakProgressResponse.Challenges(true, 6, 3, 1, 10, 5, 10)));

        mvc.perform(studentRequest(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daily_goal.passed_today").value(2))
                .andExpect(jsonPath("$.daily_goal.target").value(3))
                .andExpect(jsonPath("$.daily_goal.bonus_xp").value(50))
                .andExpect(jsonPath("$.daily.days").value(12))
                .andExpect(jsonPath("$.daily.next_boost_at_days").value(20))
                .andExpect(jsonPath("$.challenges.count").value(6))
                .andExpect(jsonPath("$.challenges.next_boost_at_count").value(10));
    }

    @Test
    void requiresAnAuthenticatedIdentity() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    void keepsTheRouteForStudents() throws Exception {
        mvc.perform(get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void hidesACourseFromAnotherOrganization() throws Exception {
        when(streakProgressQueries.getStreakProgress(any(), eq(COURSE_ID), eq(STUDENT_ID)))
                .thenThrow(new CourseNotFoundException("not visible"));

        mvc.perform(studentRequest(PATH)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsAStudentOutsideTheCourse() throws Exception {
        when(streakProgressQueries.getStreakProgress(any(), eq(COURSE_ID), eq(STUDENT_ID)))
                .thenThrow(new CourseAccessDeniedException("not enrolled"));

        mvc.perform(studentRequest(PATH))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    private MockHttpServletRequestBuilder studentRequest(String path) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
