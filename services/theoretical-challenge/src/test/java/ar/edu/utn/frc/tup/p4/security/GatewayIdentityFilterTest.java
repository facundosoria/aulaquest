package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import java.util.Comparator;
import java.util.stream.Collectors;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ejercita la cadena de seguridad completa contra un endpoint protegido de
 * mentira, porque ninguno de los endpoints reales lo esta todavia.
 *
 * <p>Ojo: hay que construir el MockMvc con {@code springSecurity()}. Sin eso la
 * cadena de filtros no se aplica y los tests pasan verdes sin haber probado
 * nada.</p>
 */
@SpringBootTest
class GatewayIdentityFilterTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void protectedEndpointRejectsWithoutIdentityHeaders() throws Exception {
        this.mockMvc.perform(get("/test-protected")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectionUsesTheSameErrorFormatAsTheRestOfTheApi() throws Exception {
        this.mockMvc.perform(get("/test-protected"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.timestamp").exists())
                // No le decimos al que prueba que header le falto.
                .andExpect(jsonPath("$.message", not(containsString("X-"))));
    }

    @Test
    void aUserArrivesWithItsIdAndRoles() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.USER_ROLES, "professor,student"))
                .andExpect(status().isOk())
                .andExpect(content().string("user:42 [ROLE_PROFESSOR, ROLE_STUDENT]"));
    }

    @Test
    void aServiceArrivesAsMsWithItsScopes() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_ID, "motor-desafios")
                        .header(IdentityHeaders.SERVICE_SCOPES, "teoricos:despachar"))
                .andExpect(status().isOk())
                .andExpect(content().string("service:motor-desafios [ROLE_MS, teoricos:despachar]"));
    }

    @Test
    void scopeKeepsItsSpellingAndRoleDoesNot() throws Exception {
        // Los scopes son identificadores acordados con el G12: si los pasamos a
        // mayusculas, un hasAuthority con la grafia real da 403 contra alguien
        // que tiene el permiso. Los roles si se normalizan.
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.SERVICE_ID, "motor-desafios")
                        .header(IdentityHeaders.SERVICE_SCOPES, "Teoricos:Despachar, otro:Scope"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        "service:motor-desafios [ROLE_MS, Teoricos:Despachar, otro:Scope]"));
    }

    @Test
    void anAlreadyPrefixedRoleIsNotDuplicated() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(content().string("user:42 [ROLE_PROFESSOR]"));
    }

    @Test
    void anUnknownPrincipalTypeDoesNotAuthenticate() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "administrador-supremo")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "42"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aUserWithoutIdDoesNotAuthenticate() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, "profesor"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aServiceWithoutIdDoesNotAuthenticate() throws Exception {
        this.mockMvc.perform(get("/test-protected")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void healthStaysOpenBecauseEurekaQueriesIt() throws Exception {
        this.mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @TestConfiguration
    static class FakeEndpoint {

        @Bean
        FakeController fakeController() {
            return new FakeController();
        }
    }

    @RestController
    static class FakeController {

        @GetMapping("/test-protected")
        String whoAmI(final Authentication authentication) {
            String authorities = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .sorted(Comparator.naturalOrder())
                    .collect(Collectors.joining(", "));
            return authentication.getName() + " [" + authorities + "]";
        }
    }
}
