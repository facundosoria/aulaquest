package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.support.AuthzRoutes;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.RecordingDecisionLogger;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.ShadowDiff;
import ar.edu.utn.frc.tup.p4.support.AuthzTestConfig.StubPermissionSource;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * {@code authz.mode=shadow}: the permission is calculated next to the role decision, a mismatch is only recorded (the
 * starter would log it as {@code authz.shadow.diff}) and the request still follows the role decision, in both
 * directions. The route is {@code GET /templates} ({@code market.template.read}; PROFESSOR, ADMIN and GESTOR).
 */
@SpringBootTest(properties = "authz.mode=shadow")
@Import(AuthzTestConfig.class)
@DisplayName("authz.mode=shadow: a mismatch is recorded, the role decision still applies")
class AuthzShadowAcceptanceTest {

    private static final String ROUTE = "/api/market/templates";
    private static final String PERMISSION = MarketPermissions.TEMPLATE_READ;

    @Autowired private WebApplicationContext context;
    @Autowired private StubPermissionSource users;
    @Autowired private RecordingDecisionLogger decisions;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        decisions.clear();
    }

    private UUID person(String name, Set<String> permissions) {
        UUID id = AuthzRoutes.uuidOf("shadow:" + name);
        users.grant(id, TestOrganizations.ORG_A, permissions);
        return id;
    }

    private MvcResult read(UUID userId, String roles) throws Exception {
        return mvc.perform(get(ROUTE)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, roles)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())).andReturn();
    }

    @Test
    @DisplayName("Permission yes, role no: the request is refused as the role decides, and the difference is recorded")
    void permissionAllowsButTheRoleDenies() throws Exception {
        UUID student = person("student-with-permission", Set.of(PERMISSION));

        MvcResult result = read(student, "STUDENT");

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("access-denied");
        assertThat(decisions.diffs()).containsExactly(new ShadowDiff(student, PERMISSION, true, false));
    }

    @Test
    @DisplayName("Role yes, permission no: the request goes through as the role decides, and the difference is recorded")
    void theRoleAllowsButThePermissionDenies() throws Exception {
        UUID admin = person("admin-without-permission", Set.of(MarketPermissions.STORE_READ));

        MvcResult result = read(admin, "ADMIN");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(decisions.diffs()).containsExactly(new ShadowDiff(admin, PERMISSION, false, true));
    }

    @Test
    @DisplayName("Users does not know the person: the role decision applies and the difference is recorded")
    void usersRejectsThePerson() throws Exception {
        UUID unknown = AuthzRoutes.uuidOf("shadow:unknown-to-users");

        MvcResult result = read(unknown, "PROFESSOR");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(decisions.diffs()).containsExactly(new ShadowDiff(unknown, PERMISSION, false, true));
    }

    @Test
    @DisplayName("Both decisions agree: nothing is recorded, whether they allow or deny")
    void agreementRecordsNothing() throws Exception {
        UUID admin = person("admin-with-permission", Set.of(PERMISSION));
        UUID student = person("student-without-permission", Set.of());

        assertThat(read(admin, "ADMIN").getResponse().getStatus()).isEqualTo(200);
        assertThat(read(student, "STUDENT").getResponse().getStatus()).isEqualTo(403);

        assertThat(decisions.diffs()).isEmpty();
    }

    @Test
    @DisplayName("The role is read like the gateway filter does: ROLE_ADMIN is ADMIN and a decoy is nothing")
    void rolesAreReadLikeTheGatewayFilter() throws Exception {
        UUID withPermission = person("prefixed-role-with-permission", Set.of(PERMISSION));
        UUID decoy = person("decoy-with-permission", Set.of(PERMISSION));

        assertThat(read(withPermission, "ROLE_ADMIN").getResponse().getStatus()).isEqualTo(200);
        assertThat(decisions.diffs()).as("no false difference for a ROLE_ prefix").isEmpty();

        assertThat(read(decoy, "NOT_ADMIN").getResponse().getStatus()).isEqualTo(403);
        assertThat(decisions.diffs()).containsExactly(new ShadowDiff(decoy, PERMISSION, true, false));
    }
}
