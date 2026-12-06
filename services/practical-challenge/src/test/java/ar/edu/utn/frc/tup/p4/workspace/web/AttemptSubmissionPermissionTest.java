package ar.edu.utn.frc.tup.p4.workspace.web;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionDiffQueryService;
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
import java.util.List;

/** Enforces all three frozen-submission handlers through the real starter. */
@WebMvcTest(AttemptSubmissionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, OrganizationRequestFilter.class, AuthzConfiguration.class})
class AttemptSubmissionPermissionTest {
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
    @MockitoBean private AttemptSubmissionQueryService service;
    @MockitoBean private AttemptSubmissionDiffQueryService diffs;
    private static final String PATH = "/api/practical-challenge/attempts/attempt/submission";
    @ParameterizedTest @ValueSource(strings = {"", "/files", "/diff"})
    void permittedStudentReachesEveryHandler(String suffix) throws Exception {
        grants("practical-challenge.attempt.read");
        when(service.files("attempt", USER.toString(), true, false)).thenReturn(
                new AttemptSubmissionQueryService.Files("attempt", "a".repeat(40), List.of()));
        when(diffs.diff("attempt", USER.toString(), true, false)).thenReturn(
                new AttemptSubmissionDiffQueryService.Diff("attempt", "b".repeat(40), "a".repeat(40), false, List.of()));
        mvc.perform(get(PATH + suffix).headers(person("STUDENT"))).andExpect(status().isOk());
        if (suffix.equals("/diff")) { verify(diffs).diff("attempt", USER.toString(), true, false); }
        else if (suffix.equals("/files")) { verify(service).files("attempt", USER.toString(), true, false); }
        else { verify(service).metadata("attempt", USER.toString(), true, false); }
    }
    @ParameterizedTest @ValueSource(strings = {"", "/files", "/diff"})
    void permissionDenialStopsEveryHandler(String suffix) throws Exception {
        grants();
        mvc.perform(get(PATH + suffix).headers(person("STUDENT"))).andExpect(status().isForbidden());
        verifyNoInteractions(service, diffs);
    }
    @ParameterizedTest @ValueSource(strings = {"", "/files", "/diff"})
    void unrelatedLegacyRoleCannotReadAnySubmissionHandler(String suffix) throws Exception {
        properties.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(get(PATH + suffix).headers(person("ADMIN"))).andExpect(status().isForbidden());
        verifyNoInteractions(service, diffs);
    }
}
