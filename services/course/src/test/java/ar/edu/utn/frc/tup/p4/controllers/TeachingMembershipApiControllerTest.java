package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Teaching membership lookup tests verifying micro-to-micro authorization.
 * The endpoint is accessible only by services holding the MS role and
 * the course.teaching-membership.read scope.
 */
@SpringBootTest(properties = {
        "spring.jpa.open-in-view=false",
        "app.organization.require-context=true",
        "authz.mode=on",
        "authz.users-base-url=http://localhost:9999"
})
class TeachingMembershipApiControllerTest {

    private static final String SERVICE_ID = "practical-challenge-service";
    private static final String REQUIRED_SCOPE = "MS,course.teaching-membership.read";
    private static final UUID ORGANIZATION_ID = TestOrganization.ID;
    private static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider authzServiceTokenProvider;

    @MockitoBean
    private PermissionSource permissionSource;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        OrganizationScope.setRequireContext(true);
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", REQUIRED_SCOPE)
                        .header("X-Organization-Id", ORGANIZATION_ID.toString())
                        .param("organization_id", ORGANIZATION_ID.toString()))
                .build();
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation ->
                new PermissionSnapshot(invocation.getArgument(0), ORGANIZATION_ID, 1L, Set.of()));
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
        OrganizationScope.setRequireContext(false);
    }

    private void cleanDatabase() {
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort persistCohort(CohortStatus status, boolean active) {
        AtomicReference<CourseCohort> persisted = new AtomicReference<>();
        OrganizationScope.withEventOrganization(ORGANIZATION_ID, () -> {
            Institution institution = institutionRepository.save(new Institution("UTN", true));
            CourseBase courseBase = courseBaseRepository.save(
                    TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
            CourseCohort cohort = new CourseCohort(
                    courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
            cohort.setStatus(status);
            cohort.setActive(active);
            persisted.set(courseCohortRepository.save(cohort));
        });
        return persisted.get();
    }

    private CourseCohortProfessor assignProfessor(
            CourseCohort cohort, UUID professorId, CohortProfessorRole role, boolean active) {
        AtomicReference<CourseCohortProfessor> persisted = new AtomicReference<>();
        OrganizationScope.withEventOrganization(ORGANIZATION_ID, () -> {
            CourseCohortProfessor assignment = new CourseCohortProfessor(cohort, professorId, role);
            assignment.setActive(active);
            persisted.set(courseCohortProfessorRepository.save(assignment));
        });
        return persisted.get();
    }

    private String teachingMembershipPath(UUID cohortId, UUID userId) {
        return "/api/course/course-cohorts/" + cohortId + "/teaching-memberships/" + userId;
    }

    private MockMvc serviceClient(String scopes, boolean organization) {
        var request = get("/")
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", SERVICE_ID)
                .header("X-Service-Scopes", scopes);
        if (organization) {
            request.header("X-Organization-Id", ORGANIZATION_ID.toString());
            request.param("organization_id", ORGANIZATION_ID.toString());
        }
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(request)
                .build();
    }

    @Test
    void returnsOkForAssignedActiveProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.user_id").value(professorId.toString()))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.role").value("PROFESSOR"));
    }

    @Test
    void authzOnContextHasTheStarterTokenProvider() {
        assertNotNull(authzServiceTokenProvider);
    }

    @Test
    void teachingMembershipScopesServicePrincipalsByOrganization() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        // Without organization_id a service is rejected: there is no default organization.
        serviceClient(REQUIRED_SCOPE, false)
                .perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isForbidden());

        serviceClient(REQUIRED_SCOPE, true)
                .perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isOk());

        serviceClient(REQUIRED_SCOPE, false)
                .perform(get(teachingMembershipPath(cohort.getId(), professorId))
                        .header("X-Organization-Id", OTHER_ORGANIZATION_ID.toString())
                        .param("organization_id", OTHER_ORGANIZATION_ID.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void annotatedCohortReadAllowsScopedServiceAndDeniesPersonWithoutPermission() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);

        serviceClient("MS,course.enrollment.read", true)
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk());

        MockMvc personClient = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", UUID.randomUUID().toString())
                        .header("X-User-Roles", "STUDENT")
                        .header("X-Organization-Id", ORGANIZATION_ID.toString()))
                .build();

        personClient.perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsOkForReadOnlyProfessor() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR_READ_ONLY, true);

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.user_id").value(professorId.toString()))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.role").value("PROFESSOR_READ_ONLY"));
    }

    @Test
    void returnsOkForArchivedCohortWithActiveAssignment() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ARCHIVED, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.user_id").value(professorId.toString()))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.role").value("PROFESSOR"));
    }

    @Test
    void returnsNotFoundWhenProfessorIsNotAssignedToCohort() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID unrelatedUser = UUID.randomUUID();

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), unrelatedUser)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Teaching assignment not found"));
    }

    @Test
    void returnsNotFoundWhenProfessorAssignmentIsInactive() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, false);

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Teaching assignment not found"));
    }

    @Test
    void returnsNotFoundWhenCohortIsLogicallyDeleted() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, false);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        mockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Teaching assignment not found"));
    }

    @Test
    void returnsNotFoundWhenCohortDoesNotExist() throws Exception {
        UUID randomCohortId = UUID.randomUUID();
        UUID randomUserId = UUID.randomUUID();

        mockMvc.perform(get(teachingMembershipPath(randomCohortId, randomUserId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Teaching assignment not found"));
    }

    @Test
    void rejectsPersonPrincipal() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        MockMvc personMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", professorId.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Organization-Id", ORGANIZATION_ID.toString()))
                .build();

        personMockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsServiceWithoutRequiredScope() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();
        assignProfessor(cohort, professorId, CohortProfessorRole.PROFESSOR, true);

        MockMvc unscopedMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Organization-Id", ORGANIZATION_ID.toString())
                        .header("X-Service-Scopes", "MS"))
                .build();

        unscopedMockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsUnauthenticatedRequest() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);
        UUID professorId = UUID.randomUUID();

        MockMvc noAuthMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        noAuthMockMvc.perform(get(teachingMembershipPath(cohort.getId(), professorId)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsBadRequestForInvalidUuidFormat() throws Exception {
        CourseCohort cohort = persistCohort(CohortStatus.ACTIVE, true);

        mockMvc.perform(get("/api/course/course-cohorts/" + cohort.getId() + "/teaching-memberships/not-a-valid-uuid"))
                .andExpect(status().isBadRequest());
    }
}
