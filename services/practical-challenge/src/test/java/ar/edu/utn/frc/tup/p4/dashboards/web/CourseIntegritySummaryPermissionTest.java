package ar.edu.utn.frc.tup.p4.dashboards.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationRequestFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseIntegritySummaryService;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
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
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The integrity summary with authorization on: the evidence permission opens it, as it opens the integrity board;
 * a teacher of another course is refused and an invalid page is a bad request, never a server error.
 */
@WebMvcTest(CourseIntegritySummaryController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, OrganizationRequestFilter.class, AuthzConfiguration.class,
        EngineExceptionHandler.class, CourseDashboardExceptionHandler.class})
class CourseIntegritySummaryPermissionTest {

    private static final UUID USER = UUID.fromString("30000000-0000-4000-8000-000000000011");
    private static final UUID ORGANIZATION = UUID.fromString("30000000-0000-4000-8000-000000000012");
    private static final String SUMMARY = "/api/practical-challenge/courses/course-1/attempts/integrity/summary";
    private static final String EVIDENCE_READ = "practical-challenge.assessment-evidence.read";

    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties properties;
    @Autowired private PermissionCache cache;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private ServiceTokenProvider serviceTokens;
    @MockitoBean private CourseIntegritySummaryService summaries;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecurity {
    }

    @BeforeEach
    void enablesAuthorization() {
        properties.setMode(AuthzProperties.Mode.ON);
        cache.invalidateAll();
    }

    @Test
    void withoutTheEvidencePermissionItIsRefused() throws Exception {
        grants("practical-challenge.course-attempt-summary.read");

        mvc.perform(get(SUMMARY).headers(person("PROFESSOR"))).andExpect(status().isForbidden());
        mvc.perform(get(SUMMARY).headers(person("STUDENT"))).andExpect(status().isForbidden());
        verifyNoInteractions(summaries);
    }

    @Test
    void theEvidencePermissionReadsTheAlertsPerChallenge() throws Exception {
        grants(EVIDENCE_READ);
        when(summaries.summarize("course-1", USER.toString(), null, null)).thenReturn(
                new CourseIntegritySummaryResponse("course-1", Instant.now(),
                        new CourseIntegritySummaryResponse.Counts(3), null,
                        List.of(new CourseIntegritySummaryResponse.ChallengeCounts("challenge-1", 3))));

        mvc.perform(get(SUMMARY).headers(person("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.totals.attempts_with_similarity_alert").value(3))
                .andExpect(jsonPath("$.challenges[0].challenge_id").value("challenge-1"))
                .andExpect(jsonPath("$.next_cursor").isEmpty());
    }

    @Test
    void aTeacherOfAnotherCourseIsRefused() throws Exception {
        grants(EVIDENCE_READ);
        when(summaries.summarize(anyString(), anyString(), isNull(), isNull()))
                .thenThrow(new AssessmentAccessDeniedException());

        mvc.perform(get(SUMMARY).headers(person("PROFESSOR"))).andExpect(status().isForbidden());
    }

    @Test
    void anInvalidPageIsABadRequest() throws Exception {
        grants(EVIDENCE_READ);
        when(summaries.summarize(anyString(), anyString(), isNull(), any()))
                .thenThrow(new IllegalArgumentException("limit must be between 1 and 100"));

        mvc.perform(get(SUMMARY).queryParam("limit", "0").headers(person("PROFESSOR")))
                .andExpect(status().isBadRequest());
    }

    private void grants(String... codes) {
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, ORGANIZATION, 1, Set.of(codes)));
    }

    private static HttpHeaders person(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, USER.toString());
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        return headers;
    }
}
