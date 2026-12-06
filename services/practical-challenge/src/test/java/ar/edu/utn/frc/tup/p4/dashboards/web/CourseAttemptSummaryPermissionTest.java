package ar.edu.utn.frc.tup.p4.dashboards.web;
import ar.edu.utn.frc.tup.p4.dashboards.application.CourseAttemptSummaryService;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationRequestFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.Set;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runtime permission tests omitted by role-only dashboard slices. */
@WebMvcTest(CourseAttemptSummaryController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, OrganizationRequestFilter.class, AuthzConfiguration.class})
class CourseAttemptSummaryPermissionTest {
    private static final UUID USER = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("30000000-0000-4000-8000-000000000002");
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties properties;
    @Autowired private ar.edu.utn.frc.tup.p4.authz.PermissionCache cache;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private ServiceTokenProvider serviceTokens;
    @TestConfiguration @EnableWebSecurity static class WebSecurity { }
    @BeforeEach void enablesAuthorization() { properties.setMode(AuthzProperties.Mode.ON); cache.invalidateAll(); }
    private static HttpHeaders person(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, USER.toString());
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        return headers;
    }
    private void grants(String... codes) {
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, ORGANIZATION, 1, Set.of(codes)));
    }
    @MockitoBean private CourseAttemptSummaryService service;
    private static final String PATH = "/api/practical-challenge/courses/course-1/attempts/summary";
    @Test void studentsAreRefused() throws Exception {
        grants();
        mvc.perform(get(PATH).headers(person("STUDENT"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void staffWithThePermissionCanReadTheDashboard() throws Exception {
        grants("practical-challenge.course-attempt-summary.read");
        mvc.perform(get(PATH).headers(person("PROFESSOR"))).andExpect(status().isOk());
        verify(service).summarize("course-1", USER.toString(), false);
    }    private static HttpHeaders service(String scopes, String organization) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "backoffice");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS," + scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, organization);
        return headers;
    }
    @Test void aServiceWithTheScopeReadsItsOrganization() throws Exception {
        mvc.perform(get(PATH).headers(service("practical-challenge.course-attempt-summaries.read", ORGANIZATION.toString())))
                .andExpect(status().isOk());
        verify(service).summarizeForService("course-1");
    }
    @Test void aServiceWithAMalformedOrganizationIsRefusedByTheOrganizationFilter() throws Exception {
        mvc.perform(get(PATH).headers(service("practical-challenge.course-attempt-summaries.read", "not-a-uuid")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void aGrantedPersonNeedsNoLegacyRoleToReachTheHandler() throws Exception {
        grants("practical-challenge.course-attempt-summary.read");
        mvc.perform(get(PATH).headers(person(""))).andExpect(status().isOk());
        verify(service).summarize("course-1", USER.toString(), false);
    }
}
