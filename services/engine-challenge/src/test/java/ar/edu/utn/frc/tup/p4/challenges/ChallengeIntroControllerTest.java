package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeIntroController;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeIntro;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeIntroResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * HTTP tests for the challenge introduction a student reads before opening an attempt: roles,
 * the identity it checks against the course, snake_case wire names and the error answers.
 */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengeIntroControllerTest.Slice.class})
@AutoConfigureMockMvc
@DisplayName("ChallengeIntroController HTTP Tests")
class ChallengeIntroControllerTest {

    private static final UUID COURSE_ID = UUID.fromString("5a1e0000-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE_ID = UUID.fromString("5a1e0000-0000-4000-8000-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("5a1e0000-0000-4000-8000-000000000003");
    private static final UUID PROFESSOR_ID = UUID.fromString("5a1e0000-0000-4000-8000-000000000004");
    private static final String URL = "/api/engine-challenge/courses/" + COURSE_ID + "/challenges/"
            + CHALLENGE_ID + "/intro";

    @Autowired
    private MockMvc http;

    @MockitoBean
    private ChallengeIntro intro;

    private static ChallengeIntroResponse response() {
        return new ChallengeIntroResponse(CHALLENGE_ID, "Binary search", "<p>Search a <b>sorted</b> array</p>",
                "PRACTICAL", "MEDIUM", 3, 45, LocalDateTime.of(2026, 11, 30, 23, 59), 60, false,
                120, 15, true, false);
    }

    @Test
    @DisplayName("a student reads the introduction with snake_case names")
    void studentReadsTheIntro() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true))).thenReturn(response());

        http.perform(user(get(URL), STUDENT_ID, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.title").value("Binary search"))
                .andExpect(jsonPath("$.description").value("<p>Search a <b>sorted</b> array</p>"))
                .andExpect(jsonPath("$.time_limit_minutes").value(45))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.threshold_inclusive").value(false))
                .andExpect(jsonPath("$.items_allowed").value(true))
                .andExpect(jsonPath("$.llm_allowed").value(false))
                .andExpect(jsonPath("$.due_date").exists())
                .andExpect(jsonPath("$.challengeId").doesNotExist())
                .andExpect(jsonPath("$.timeLimitMinutes").doesNotExist());
    }

    @Test
    @DisplayName("the rewards and the attempt rules travel to the student")
    void rewardsAndRulesTravel() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true))).thenReturn(response());

        http.perform(user(get(URL), STUDENT_ID, "STUDENT"))
                .andExpect(jsonPath("$.xp").value(120))
                .andExpect(jsonPath("$.coins").value(15))
                .andExpect(jsonPath("$.retries").value(3))
                .andExpect(jsonPath("$.type").value("PRACTICAL"))
                .andExpect(jsonPath("$.difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.mandatory").doesNotExist());
    }

    @Test
    @DisplayName("it never exposes the material reference nor the author")
    void neverExposesMaterialNorAuthor() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true))).thenReturn(response());

        http.perform(user(get(URL), STUDENT_ID, "STUDENT"))
                .andExpect(jsonPath("$.content_reference").doesNotExist())
                .andExpect(jsonPath("$.author_id").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist());
    }

    @Test
    @DisplayName("a professor reads it without being checked as a student")
    void professorIsNotCheckedAsStudent() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(false))).thenReturn(response());

        http.perform(user(get(URL), PROFESSOR_ID, "PROFESSOR"))
                .andExpect(status().isOk());
        verify(intro).intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(false));
    }

    @Test
    @DisplayName("a gestor reads it too")
    void gestorReadsIt() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(false))).thenReturn(response());

        http.perform(user(get(URL), PROFESSOR_ID, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Binary search"));
    }

    @Test
    @DisplayName("a role outside the course roles is refused")
    void unknownRoleIsForbidden() throws Exception {
        http.perform(user(get(URL), STUDENT_ID, "GUEST"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("without identity the introduction is unauthorized")
    void withoutIdentityIsUnauthorized() throws Exception {
        http.perform(get(URL))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a challenge that is not published answers 404")
    void unpublishedChallengeIsNotFound() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(URL), STUDENT_ID, "STUDENT"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a student outside the course is refused")
    void studentOutsideTheCourseIsForbidden() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new CourseAccessDeniedException("Student is not enrolled in the requested course"));

        http.perform(user(get(URL), STUDENT_ID, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a malformed challenge id is a bad request")
    void malformedIdIsBadRequest() throws Exception {
        http.perform(user(get("/api/engine-challenge/courses/" + COURSE_ID + "/challenges/not-a-uuid/intro"),
                        STUDENT_ID, "STUDENT"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("the student reaches the read with its identity and organization")
    void passesTheStudentWithItsOrganization() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true))).thenReturn(response());
        ArgumentCaptor<CurrentUser> caller = ArgumentCaptor.forClass(CurrentUser.class);

        http.perform(user(get(URL), STUDENT_ID, "STUDENT")).andExpect(status().isOk());

        verify(intro).intro(eq(COURSE_ID), eq(CHALLENGE_ID), caller.capture(), eq(true));
        assertThat(caller.getValue().id()).isEqualTo(STUDENT_ID);
        assertThat(caller.getValue().organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("a professor is passed with its organization too, so it is scoped like everyone")
    void passesTheProfessorWithItsOrganization() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(false))).thenReturn(response());
        ArgumentCaptor<CurrentUser> caller = ArgumentCaptor.forClass(CurrentUser.class);

        http.perform(user(get(URL), PROFESSOR_ID, "PROFESSOR")).andExpect(status().isOk());

        verify(intro).intro(eq(COURSE_ID), eq(CHALLENGE_ID), caller.capture(), eq(false));
        assertThat(caller.getValue().id()).isEqualTo(PROFESSOR_ID);
        assertThat(caller.getValue().organizationId()).isEqualTo(TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("a person without organization context answers 404 and nothing is read")
    void withoutOrganizationIsNotFound() throws Exception {
        http.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(intro);
    }

    @Test
    @DisplayName("a challenge of another organization answers 404, like an unknown one")
    void anotherOrganizationIsNotFound() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        http.perform(user(get(URL), STUDENT_ID, "STUDENT", TestOrganizations.OTHER_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a service principal cannot read it: it is a person route")
    void serviceIsRefused() throws Exception {
        http.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "roadmap-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "challenges.catalog.read"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(intro);
    }

    @Test
    @DisplayName("Courses being down while checking the enrollment answers 503")
    void coursesDownIsServiceUnavailable() throws Exception {
        when(intro.intro(eq(COURSE_ID), eq(CHALLENGE_ID), any(CurrentUser.class), eq(true)))
                .thenThrow(new CourseServiceUnavailableException());

        http.perform(user(get(URL), STUDENT_ID, "STUDENT")).andExpect(status().isServiceUnavailable());
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role) {
        return user(request, id, role, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request, UUID id, String role,
            String organization) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, id)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, organization);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengeIntroController.class})
    static class Slice {
    }
}
