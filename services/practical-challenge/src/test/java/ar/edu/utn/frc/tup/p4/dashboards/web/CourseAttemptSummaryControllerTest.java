package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseAttemptSummaryService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseAttemptSummaryResponse;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;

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
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web slice of the course attempt dashboard: roles, snake_case contract and denial. */
@WebMvcTest(CourseAttemptSummaryController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({EngineExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class CourseAttemptSummaryControllerTest {

    private static final String PATH = "/api/practical-challenge/courses/course-1/attempts/summary";
    private static final String SCOPE = "practical-challenge.course-attempt-summaries.read";
    private static final String ORG = "7e570000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CourseAttemptSummaryService service;

    /** Boot 4 web slice has no security wiring; bring it in so the gateway filter runs. */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void returnsTheSnakeCaseAggregates() throws Exception {
        when(service.summarize("course-1", "prof-1", false)).thenReturn(response());

        mockMvc.perform(get(PATH).headers(user("prof-1", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.course_id").value("course-1"))
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.attempts.in_progress").value(18))
                .andExpect(jsonPath("$.attempts.pending_review").value(14))
                .andExpect(jsonPath("$.time_to_submit_minutes.median").value(130.0))
                .andExpect(jsonPath("$.tutor.students_using").value(31))
                .andExpect(jsonPath("$.tutor.average_per_attempt").value(4.5))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value("c-1"))
                .andExpect(jsonPath("$.challenges[0].average_score").value(72.1));
    }

    @Test
    void adminAndGestorAreTreatedAsStaff() throws Exception {
        when(service.summarize("course-1", "admin-1", true)).thenReturn(response());
        when(service.summarize("course-1", "gestor-1", true)).thenReturn(response());

        mockMvc.perform(get(PATH).headers(user("admin-1", "ADMIN"))).andExpect(status().isOk());
        mockMvc.perform(get(PATH).headers(user("gestor-1", "GESTOR"))).andExpect(status().isOk());
    }

    @Test
    void aProfessorOfAnotherCourseIsDenied() throws Exception {
        when(service.summarize("course-1", "prof-9", false)).thenThrow(new AssessmentAccessDeniedException());

        mockMvc.perform(get(PATH).headers(user("prof-9", "PROFESSOR"))).andExpect(status().isForbidden());
    }

    @Test
    void aServiceWithTheScopeReadsItsOrganizationWithoutAUserId() throws Exception {
        when(service.summarizeForService("course-1")).thenReturn(response());

        mockMvc.perform(get(PATH).headers(serviceHeaders(SCOPE, ORG)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tutor.attempts_using").value(38));
    }

    @Test
    void aServiceWithoutTheScopeIsRefused() throws Exception {
        mockMvc.perform(get(PATH).headers(serviceHeaders("practical-challenge.ping.read", ORG)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    private static HttpHeaders serviceHeaders(String scopes, String organization) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "backoffice");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS," + scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, organization);
        return headers;
    }

    private static CourseAttemptSummaryResponse response() {
        return new CourseAttemptSummaryResponse("course-1", Instant.parse("2026-10-24T12:00:00Z"), "AVAILABLE",
                new CourseAttemptSummaryResponse.Attempts(120, 96, 18, 9, 14),
                new CourseAttemptSummaryResponse.TimeToSubmit(142.0, 130.0),
                new CourseAttemptSummaryResponse.Tutor(31, 38, 540, 4.5),
                List.of(new CourseAttemptSummaryResponse.ChallengeFigures("c-1", null, 30, 3, 72.1)));
    }

    private static HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
