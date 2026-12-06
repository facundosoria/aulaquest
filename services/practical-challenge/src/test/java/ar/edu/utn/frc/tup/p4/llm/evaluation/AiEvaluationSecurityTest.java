package ar.edu.utn.frc.tup.p4.llm.evaluation;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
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
import java.util.Optional;

/** Real gateway and starter enforcement of the student-owned evaluation contract. */
@WebMvcTest(AiEvaluationController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class AiEvaluationSecurityTest {
    private static final UUID USER = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("30000000-0000-4000-8000-000000000002");
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties properties;
    @Autowired private ar.edu.utn.frc.tup.p4.authz.PermissionCache cache;
    @MockitoBean private PermissionSource permissions;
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
    @MockitoBean private AiEvaluationQueryService service;
    private static final String PATH = "/api/practical-challenge/attempts/attempt/ai-evaluation";
    @Test void studentCanReadTheirEvaluationWithTheCorrectionReadPermission() throws Exception {
        grants("practical-challenge.correction.read");
        when(service.find("attempt", USER.toString(), true)).thenReturn(Optional.empty());
        mvc.perform(get(PATH).headers(person("STUDENT"))).andExpect(status().isNotFound());
        verify(service).find("attempt", USER.toString(), true);
    }
    @Test void aStudentWithOnlyTheOwnAttemptPermissionIsRefused() throws Exception {
        grants("practical-challenge.my-attempt.read");
        mvc.perform(get(PATH).headers(person("STUDENT"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void professorCanReadWithTheCorrectionReadPermission() throws Exception {
        grants("practical-challenge.correction.read");
        when(service.find("attempt", USER.toString(), false)).thenReturn(Optional.empty());
        mvc.perform(get(PATH).headers(person("PROFESSOR"))).andExpect(status().isNotFound());
        verify(service).find("attempt", USER.toString(), false);
    }
    @ParameterizedTest @ValueSource(strings = {"OFF", "SHADOW"})
    void professorKeepsTheLegacyRoleWhileEnforcementIsNotOn(String mode) throws Exception {
        properties.setMode(AuthzProperties.Mode.valueOf(mode));
        grants();
        when(service.find("attempt", USER.toString(), false)).thenReturn(Optional.empty());
        mvc.perform(get(PATH).headers(person("PROFESSOR"))).andExpect(status().isNotFound());
        verify(service).find("attempt", USER.toString(), false);
    }
    @Test void professorWithoutThePermissionIsRefusedWhenEnforcementIsOn() throws Exception {
        grants();
        mvc.perform(get(PATH).headers(person("PROFESSOR"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void servicePrincipalsNeverReachTheOwnerQuery() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "assessment-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "PERSON,ROLE_PERSON");
        mvc.perform(get(PATH).headers(headers)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
}
