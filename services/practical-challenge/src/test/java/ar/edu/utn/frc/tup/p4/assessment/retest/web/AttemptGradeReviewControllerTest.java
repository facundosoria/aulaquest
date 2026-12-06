package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.GradeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.GradeReviewService.GradeReview;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP and gateway identity around the revisions of a grade: the wire is snake_case, a student is told only that
 * the grade was revised, when and how many times, and another student's attempt is a missing one.
 */
@WebMvcTest(value = AttemptGradeReviewController.class, properties = "app.regrade.enabled=true")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, ChallengeRetestExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfig.class, GatewayIdentityFilter.class})
class AttemptGradeReviewControllerTest {

    private static final String PATH = "/api/practical-challenge/assessment/attempts/attempt-1/grade-review";
    private static final Instant WHEN = Instant.parse("2026-10-30T12:00:00Z");

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private GradeReviewService reviews;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void aStudentIsToldThatTheirGradeWasRevisedWithoutTheReason() throws Exception {
        when(reviews.read("attempt-1", "student-1", true)).thenReturn(new GradeReview(true, WHEN, "TESTS_CHANGED", 1));

        mvc.perform(get(PATH).headers(identity("STUDENT", "student-1"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewed").value(true))
                .andExpect(jsonPath("$.reviewed_at").value("2026-10-30T12:00:00Z"))
                .andExpect(jsonPath("$.reason_kind").value("TESTS_CHANGED"))
                .andExpect(jsonPath("$.review_count").value(1))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(jsonPath("$.previous_quality").doesNotExist());
    }

    @Test
    void aProfessorReadsItWithoutBeingLimitedToTheirOwnAttempts() throws Exception {
        when(reviews.read("attempt-1", "professor-1", false)).thenReturn(new GradeReview(false, null, null, 0));

        mvc.perform(get(PATH).headers(identity("PROFESSOR", "professor-1"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewed").value(false))
                .andExpect(jsonPath("$.review_count").value(0));
    }

    @Test
    void anAttemptOfAnotherStudentAnswersNotFoundAndAnAnonymousCallerIsUnauthorized() throws Exception {
        when(reviews.read("attempt-1", "student-2", true)).thenThrow(new AttemptNotFoundException("attempt-1"));

        mvc.perform(get(PATH).headers(identity("STUDENT", "student-2"))).andExpect(status().isNotFound());
        mvc.perform(get(PATH).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    private static HttpHeaders identity(String role, String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, userId);
        headers.set(IdentityHeaders.USER_ROLES, role);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
