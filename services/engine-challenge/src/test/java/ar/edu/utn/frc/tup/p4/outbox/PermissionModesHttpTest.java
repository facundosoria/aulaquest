package ar.edu.utn.frc.tup.p4.outbox;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Real authz-starter decisions over HTTP, with Users replaced by a fixed permission source.
 * The failed-events route is ADMIN-only by role and needs engine-challenge.outbox.read by permission.
 * Each mode runs on its own database and closes its context, so the shared H2 schema and the
 * context cache of the other suites are left alone.
 */
class PermissionModesHttpTest {

    private static final String FAILED_PATH = "/api/engine-challenge/admin/outbox/failed";
    private static final String OUTBOX_READ = "engine-challenge.outbox.read";
    /** Effective permissions Users would answer, by account. */
    private static final Map<UUID, PermissionSnapshot> USERS = new ConcurrentHashMap<>();

    /** Permissions decide; the role header no longer does. */
    @Nested
    @SpringBootTest(classes = WebSlice.class, properties = "app.outbox.publisher-enabled=false")
    @AutoConfigureMockMvc
    @TestPropertySource(properties = {"authz.mode=on",
            "spring.datasource.url=jdbc:h2:mem:permission-modes-on;DB_CLOSE_ON_EXIT=FALSE"})
    @DirtiesContext
    class On {

        @Autowired
        private MockMvc http;
        @MockitoBean
        private OutboxEventRepository events;
        @MockitoBean
        private OutboxPurgeService purge;

        @BeforeEach
        void emptyPage() {
            when(events.findStuckSummaries(any(), anyInt(), any(), any())).thenReturn(Page.empty());
        }

        @Test
        void aGrantedPermissionOpensTheRouteWhateverTheRole() throws Exception {
            UUID student = account(TestOrganizations.TEST_ORGANIZATION, OUTBOX_READ);

            asPerson(student, "STUDENT").andExpect(status().isOk());
        }

        @Test
        void theRoleAloneNoLongerOpensTheRoute() throws Exception {
            UUID admin = account(TestOrganizations.TEST_ORGANIZATION);

            deniedLikeTheEngine(asPerson(admin, "ADMIN"));
        }

        @Test
        void aPermissionOfAnotherOrganizationDoesNotCount() throws Exception {
            UUID admin = account(TestOrganizations.OTHER, OUTBOX_READ);

            deniedLikeTheEngine(asPerson(admin, "ADMIN"));
        }

        @Test
        void aServiceNeverReachesAPersonRoute() throws Exception {
            http.perform(get(FAILED_PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                            .header(IdentityHeaders.SERVICE_ID, "course-service")
                            .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        }

        private ResultActions asPerson(UUID user, String role) throws Exception {
            return person(http, user, role);
        }
    }

    /** Roles still decide; permissions are only compared. */
    @Nested
    @SpringBootTest(classes = WebSlice.class, properties = "app.outbox.publisher-enabled=false")
    @AutoConfigureMockMvc
    @TestPropertySource(properties = {"authz.mode=shadow",
            "spring.datasource.url=jdbc:h2:mem:permission-modes-shadow;DB_CLOSE_ON_EXIT=FALSE"})
    @DirtiesContext
    class Shadow {

        @Autowired
        private MockMvc http;
        @MockitoBean
        private OutboxEventRepository events;
        @MockitoBean
        private OutboxPurgeService purge;

        @BeforeEach
        void emptyPage() {
            when(events.findStuckSummaries(any(), anyInt(), any(), any())).thenReturn(Page.empty());
        }

        @Test
        void anAdminWithoutThePermissionKeepsAccess() throws Exception {
            UUID admin = account(TestOrganizations.TEST_ORGANIZATION);

            person(http, admin, "ADMIN").andExpect(status().isOk());
        }

        @Test
        void aStudentWithThePermissionIsStillDenied() throws Exception {
            UUID student = account(TestOrganizations.TEST_ORGANIZATION, OUTBOX_READ);

            deniedLikeTheEngine(person(http, student, "STUDENT"));
        }
    }

    private static UUID account(UUID organization, String... permissions) {
        UUID user = UUID.randomUUID();
        USERS.put(user, new PermissionSnapshot(user, organization, 1, Set.of(permissions)));
        return user;
    }

    private static ResultActions person(MockMvc http, UUID user, String role) throws Exception {
        return http.perform(get(FAILED_PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID));
    }

    private static void deniedLikeTheEngine(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(jsonPath("$.title").value("Access denied"))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({OutboxConfiguration.class, ClockConfig.class, SecurityConfig.class, GatewayIdentityFilter.class,
            CorrectionSignatureFilter.class, ProblemDetailsFactory.class, GlobalExceptionHandler.class,
            EngineAuthzProblemFactory.class})
    static class WebSlice {

        @Bean
        PermissionSource permissions() {
            return USERS::get;
        }
    }
}
