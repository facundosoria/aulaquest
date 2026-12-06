package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives two person routes through the real Gateway filter, SecurityConfig and permission advisor
 * with a controlled permission source, once per authorization mode. The subclass fixes the mode.
 * Two callers tell the decision maker apart: a role-holder without permissions and a person with the
 * permissions but without the legacy role.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public",
        "authz.users-base-url=http://users.invalid"})
abstract class AbstractAuthorizationModeIntegrationTest {

    private static final String AUDIT_URL = "/api/backoffice/audit";
    private static final String PARAMETERS_URL = "/api/backoffice/parameters";
    private static final UUID ADMIN_WITHOUT_PERMISSIONS = userId("role-without-permissions");
    private static final UUID STUDENT_WITH_PERMISSIONS = userId("permissions-without-role");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CountingPermissionSource permissionSource;

    @MockitoBean
    private GlobalParameterService parameterService;

    @MockitoBean
    private AdministrativeAuditQueryService administrativeAuditQueryService;

    private MockMvc mockMvc;

    private static UUID userId(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /** Permission source that answers from a fixed table and counts its lookups. */
    static class CountingPermissionSource implements PermissionSource {

        private final AtomicInteger loads = new AtomicInteger();

        @Override
        public PermissionSnapshot load(UUID userId) {
            loads.incrementAndGet();
            Set<String> permissions = STUDENT_WITH_PERMISSIONS.equals(userId)
                    ? Set.of(BackofficePermissions.AUDIT_READ, BackofficePermissions.PARAMETERS_READ)
                    : Set.of();
            return new PermissionSnapshot(userId, TestOrganizations.ORGANIZATION_ID, 1L, permissions);
        }
    }

    /** Replaces the remote source of Users with the controlled one. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ModeTestConfiguration {

        @Bean
        @Primary
        CountingPermissionSource countingPermissionSource() {
            return new CountingPermissionSource();
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        permissionSource.loads.set(0);
    }

    /**
     * Status the role-holder without permissions gets on both routes.
     *
     * @return the expected status
     */
    abstract int expectedForRoleWithoutPermissions();

    /**
     * Status the person with permissions and without the legacy role gets on both routes.
     *
     * @return the expected status
     */
    abstract int expectedForPermissionsWithoutRole();

    /**
     * Tells whether the mode asks Users for the permissions of the person.
     *
     * @return true when the permission source is consulted
     */
    abstract boolean consultsThePermissionSource();

    @Test
    void auditRoute_decidesByTheModeOfAuthorization() throws Exception {
        assertStatuses(AUDIT_URL);
    }

    @Test
    void parametersRoute_decidesByTheModeOfAuthorization() throws Exception {
        assertStatuses(PARAMETERS_URL);
    }

    @Test
    void permissionSource_isConsultedOnlyWhenTheModeComputesPermissions() throws Exception {
        // A person nobody asked about yet, so the permission cache cannot answer in place of Users
        mockMvc.perform(as(get(AUDIT_URL), UUID.randomUUID(), "ADMIN"));

        assertThat(permissionSource.loads.get() > 0).isEqualTo(consultsThePermissionSource());
    }

    private void assertStatuses(String url) throws Exception {
        mockMvc.perform(as(get(url), ADMIN_WITHOUT_PERMISSIONS, "ADMIN"))
                .andExpect(status().is(expectedForRoleWithoutPermissions()));
        mockMvc.perform(as(get(url), STUDENT_WITH_PERMISSIONS, "STUDENT"))
                .andExpect(status().is(expectedForPermissionsWithoutRole()));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, UUID userId, String role) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString());
    }
}
