package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes.Route;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.RecordingDecisionLogger;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.StubPermissionSource;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * {@code authz.mode} left at its default (no property is set): {@code off}. The legacy role decision applies, read
 * like the role check it replaced, and Users is never asked for a permission. A person whose id is not a UUID is
 * refused on a migrated route even here, because the starter validates the identity in every mode (question 13 of
 * docs/identity-questions.md).
 */
@SpringBootTest
@Import(AuthzTestConfig.class)
@DisplayName("authz.mode=off (default): the role decides and Users is never asked")
class AuthzOffModeAcceptanceTest {

    private static final String ROUTE = "/api/market/templates";

    @MockitoBean private CourseCohortClient cohorts;

    @Autowired private WebApplicationContext context;
    @Autowired private AuthzProperties properties;
    @Autowired private StubPermissionSource users;
    @Autowired private RecordingDecisionLogger decisions;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        CourseCohortClientStub.install(cohorts);
        decisions.clear();
    }

    private MvcResult read(String userId, String roles) throws Exception {
        return mvc.perform(get(ROUTE)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())).andReturn();
    }

    @Test
    @DisplayName("The default mode is off")
    void defaultModeIsOff() {
        assertThat(properties.getMode()).isEqualTo(AuthzProperties.Mode.OFF);
    }

    @ParameterizedTest(name = "role [{0}] reads the templates")
    @ValueSource(strings = {"PROFESSOR", "ROLE_PROFESSOR", "ADMIN", "GESTOR", "STUDENT, GESTOR"})
    @DisplayName("A role the route accepted is allowed, with or without the ROLE_ prefix")
    void acceptedRolesAreAllowed(String roles) throws Exception {
        MvcResult result = read(AuthzRoutes.uuidOf("off:" + roles).toString(), roles);

        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
    }

    @ParameterizedTest(name = "role [{0}] is refused")
    @ValueSource(strings = {"STUDENT", "MS", "ROLE_MS", "NOT_ADMIN", "ADMINISTRATIVE", "GESTORA", ""})
    @DisplayName("Any other role, a decoy or no role is refused with the access-denied body")
    void otherRolesAreRefused(String roles) throws Exception {
        MvcResult result = read(AuthzRoutes.uuidOf("off:" + roles).toString(), roles);

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":\"FORBIDDEN\"");
    }

    @Test
    @DisplayName("Users is never asked for a permission, whatever the outcome")
    void usersIsNeverAsked() throws Exception {
        read(AuthzRoutes.uuidOf("off:admin").toString(), "ADMIN");
        read(AuthzRoutes.uuidOf("off:student").toString(), "STUDENT");

        assertThat(users.calls()).isZero();
        assertThat(decisions.diffs()).isEmpty();
    }

    @Test
    @DisplayName("An X-User-Id that is not a UUID is refused on a migrated route, even for an allowed role")
    void nonUuidUserIdIsRefused() throws Exception {
        MvcResult result = read("prof-1", "PROFESSOR");

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":\"FORBIDDEN\"");
    }

    private static final List<String> ROLE_HEADERS = List.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR", "ROLE_ADMIN",
            "STUDENT, PROFESSOR", "MS", "ROLE_MS", "NOT_ADMIN", "ADMINISTRATIVE", "");

    static Stream<Arguments> everyRouteWithEveryRoleHeader() {
        return AuthzRoutes.all().stream()
                .flatMap(route -> ROLE_HEADERS.stream().map(roles -> Arguments.of(route, roles)));
    }

    @ParameterizedTest(name = "{0} as [{1}]")
    @MethodSource("everyRouteWithEveryRoleHeader")
    @DisplayName("The 58 routes x the role headers: allowed exactly for the roles each route accepted")
    void everyRouteKeepsItsRoles(Route route, String roles) throws Exception {
        boolean accepted = UserRole.fromHeader(roles).stream()
                .anyMatch(role -> role != UserRole.MS && route.legacyRoles().contains(role.name()));
        var builder = MockMvcRequestBuilders.request(route.method(), route.path());
        MockHttpServletRequestBuilder request = route.body() == null ? builder
                : builder.contentType(MediaType.APPLICATION_JSON).content(route.body());

        MvcResult result = mvc.perform(request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, AuthzRoutes.uuidOf("matrix:" + roles).toString())
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())).andReturn();

        String body = result.getResponse().getContentAsString();
        boolean denied = result.getResponse().getStatus() == 403
                && body.contains("/access-denied") && body.contains("\"code\":\"FORBIDDEN\"");
        assertThat(denied).as("%s as [%s] -> %s %s", route.label(), roles, result.getResponse().getStatus(), body)
                .isEqualTo(!accepted);
    }
}
