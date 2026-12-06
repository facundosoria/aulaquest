package ar.edu.utn.frc.tup.p4.attempts;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptAnnulmentController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptReversalController;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReversal;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Exercises real staff scope guards with route permissions enabled and disabled. */
class StaffAttemptAuthorizationHttpTest {
    private static final UUID CALLER = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final String PATH = "/api/engine-challenge/challenges/" + CHALLENGE + "/intentos/" + ATTEMPT;

    @Nested
    @SpringBootTest(classes = WebSlice.class)
    @AutoConfigureMockMvc
    @TestPropertySource(properties = {"authz.mode=off",
            "spring.datasource.url=jdbc:h2:mem:staff-attempt-off;DB_CLOSE_ON_EXIT=FALSE"})
    @DirtiesContext
    class Off extends ScopeChecks { }

    @Nested
    @SpringBootTest(classes = WebSlice.class)
    @AutoConfigureMockMvc
    @TestPropertySource(properties = {"authz.mode=on",
            "spring.datasource.url=jdbc:h2:mem:staff-attempt-on;DB_CLOSE_ON_EXIT=FALSE"})
    @DirtiesContext
    class On extends ScopeChecks { }

    abstract static class ScopeChecks {
        @Autowired MockMvc http;
        @MockitoBean AttemptRepository attempts;
        @MockitoBean CourseAccessClient courses;
        @MockitoBean AttemptExceptionalClosure closures;
        @MockitoBean AttemptClosureOutbox outbox;
        @MockitoBean OutboxEventRepository events;
        @MockitoBean AttemptReversalRepository reversals;
        @MockitoBean AttemptLiquidationConfirmationRepository confirmations;
        @MockitoBean AttemptGradeRevisionRepository revisions;
        @MockitoBean PermissionSource permissions;

        private AttemptEntity attempt;

        @BeforeEach
        void authorizedRouteButNoAssignment() {
            attempt = AttemptEntity.builder().id(ATTEMPT).challengeId(CHALLENGE).courseId(COURSE)
                    .organizationId(TestOrganizations.TEST_ORGANIZATION).status(AttemptStatus.STARTED).build();
            when(attempts.findByIdAndOrganizationIdForUpdate(ATTEMPT, TestOrganizations.TEST_ORGANIZATION))
                    .thenReturn(Optional.of(attempt));
            when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
            when(permissions.load(any())).thenReturn(new PermissionSnapshot(CALLER,
                    TestOrganizations.TEST_ORGANIZATION, 1, Set.of("engine-challenge.attempt.annul",
                    "engine-challenge.attempt.reverse", "engine-challenge.course-attempt.read")));
        }

        @Test
        void unassignedProfessorCannotWriteOrReadReversal() throws Exception {
            for (String action : new String[]{"anulacion", "reversion"}) {
                http.perform(person(post(PATH + "/" + action), "PROFESSOR")
                                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Invalid submission\"}"))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("ENGINE_COURSE_ACCESS_DENIED"));
            }
            http.perform(person(get(PATH + "/reversion"), "PROFESSOR"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ENGINE_COURSE_ACCESS_DENIED"));
        }

        @Test
        void readOnlyTeacherCannotWriteButCanLookUpReversal() throws Exception {
            when(courses.belongsToProfessor(CALLER, COURSE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
            for (String action : new String[]{"anulacion", "reversion"}) {
                http.perform(person(post(PATH + "/" + action), "PROFESSOR")
                                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Invalid submission\"}"))
                        .andExpect(status().isForbidden());
            }
            http.perform(person(get(PATH + "/reversion"), "PROFESSOR"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/reversal-not-found"));
        }

        @Test
        void anotherOrganizationsAttemptRemainsNotFound() throws Exception {
            attempt.setOrganizationId(TestOrganizations.OTHER);
            for (String action : new String[]{"anulacion", "reversion"}) {
                http.perform(person(post(PATH + "/" + action), "ADMIN")
                                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Invalid submission\"}"))
                        .andExpect(status().isNotFound());
            }
            http.perform(person(get(PATH + "/reversion"), "ADMIN")).andExpect(status().isNotFound());
        }

        private MockHttpServletRequestBuilder person(MockHttpServletRequestBuilder request, String role) {
            return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                    .header(IdentityHeaders.USER_ID, CALLER.toString()).header(IdentityHeaders.USER_ROLES, role)
                    .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({AttemptAnnulmentController.class, AttemptReversalController.class, AttemptAnnulment.class,
            AttemptReversal.class, SecurityConfig.class, GatewayIdentityFilter.class, CorrectionSignatureFilter.class,
            ProblemDetailsFactory.class, GlobalExceptionHandler.class, EngineAuthzProblemFactory.class})
    static class WebSlice { }
}
