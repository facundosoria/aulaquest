package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerifier;
import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CohortGitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseIntegrationRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.PendingFlow;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseGitConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
@TestPropertySource(properties = "app.git.github-app.slug=test-git-app")
class CourseCohortGitApiControllerTest {

    private static final String SERVICE_ID = "practical-challenge-service";
    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseIntegrationRepository courseIntegrationRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @MockitoSpyBean
    private CohortGitInstallationFlowRepository installationFlowRepository;

    @Autowired
    private CohortGitInstallationFlowService installationFlowService;

    @MockitoBean
    private GitHubAppInstallationVerifier installationVerifier;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        installationFlowRepository.deleteAll();
        courseIntegrationRepository.deleteAll();
        professorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();

        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void getGitConfig_returns200WithActiveGitHubConfig_whenMicroservicePrincipal() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "tpi-cohort-2026-1", true);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider", is("GITHUB")))
                .andExpect(jsonPath("$.organization", is("tpi-cohort-2026-1")))
                .andExpect(jsonPath("$.configured", is(true)))
                .andExpect(jsonPath("$.enabled", is(true)))
                .andExpect(jsonPath("$.api_base_url", is("https://api.github.com")))
                .andExpect(jsonPath("$.installation_id").doesNotExist())
                .andExpect(jsonPath("$.installationId").doesNotExist())
                .andExpect(jsonPath("$.credential_ref").doesNotExist())
                .andExpect(jsonPath("$.credentialRef").doesNotExist());
    }

    @Test
    void getGitConfig_returns404_whenCohortDoesNotExist() throws Exception {
        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", UUID.randomUUID())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")))
                .andExpect(jsonPath("$.message", is("Course Cohort not found")));
    }

    @Test
    void getGitConfig_returns404_whenCohortIsInactive() throws Exception {
        CourseCohort cohort = seedCohort();
        cohort.setActive(false);
        courseCohortRepository.save(cohort);
        seedIntegration(cohort, "tpi-cohort-2026-1", true);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.code", is("NOT_FOUND")));
    }

    @Test
    void getGitConfig_returns409_whenCohortExistsWithoutGitIntegration() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.code", is("CONFLICT")))
                .andExpect(jsonPath("$.message", is("Git configuration is not configured for this cohort")));
    }

    @Test
    void getGitConfig_returns409_whenIntegrationIsInactive() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "tpi-cohort-2026-1", false);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.code", is("CONFLICT")));
    }

    @Test
    void getGitConfig_returns200_whenManagerOrAdmin() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "canonical-organization", true);
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));

        for (String role : new String[]{"GESTOR", "ADMIN"}) {
            mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", USER_ID)
                            .header("X-User-Roles", role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.organization", is("canonical-organization")))
                    .andExpect(jsonPath("$.installation_id").doesNotExist())
                    .andExpect(jsonPath("$.credential_ref").doesNotExist());
        }
    }

    @Test
    void getGitConfig_returns409_whenAuthorizedUserHasNotLinkedGit() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.PROFESSOR));

        for (String role : new String[]{"GESTOR", "PROFESSOR", "ADMIN"}) {
            mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", USER_ID)
                            .header("X-User-Roles", role))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code", is("CONFLICT")));
        }
    }

    @Test
    void getGitConfig_returns200_whenAssignedProfessorIncludingReadOnly() throws Exception {
        for (CohortProfessorRole role : new CohortProfessorRole[]{
                CohortProfessorRole.PROFESSOR, CohortProfessorRole.PROFESSOR_READ_ONLY}) {
            CourseCohort cohort = seedCohort();
            seedIntegration(cohort, "canonical-organization", true);
            professorRepository.save(new CourseCohortProfessor(cohort, UUID.fromString(USER_ID), role));

            mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", USER_ID)
                            .header("X-User-Roles", "PROFESSOR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.organization", is("canonical-organization")))
                    .andExpect(jsonPath("$.installation_id").doesNotExist())
                    .andExpect(jsonPath("$.credential_ref").doesNotExist());
        }
    }

    @Test
    void getGitConfig_returns403_whenProfessorCannotAccessTargetCohort() throws Exception {
        CourseCohort ownCohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                ownCohort, UUID.fromString(USER_ID), CohortProfessorRole.PROFESSOR));
        CourseCohort otherCohort = seedCohort();
        seedIntegration(otherCohort, "private-organization", true);

        for (UUID cohortId : new UUID[]{otherCohort.getId(), UUID.randomUUID()}) {
            mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohortId)
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", USER_ID)
                            .header("X-User-Roles", "PROFESSOR"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.organization").doesNotExist());
        }
    }

    @Test
    void getGitConfig_returns403_whenStudent() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "private-organization", true);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getGitConfig_returns401_whenUnauthenticated() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getGitConfig_coexistenceOfTwoCohorts() throws Exception {
        CourseCohort cohortA = seedCohort();
        CourseCohort cohortB = seedCohort();
        seedIntegration(cohortA, "org-cohort-a", true);
        seedIntegration(cohortB, "org-cohort-b", true);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohortA.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization", is("org-cohort-a")));

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohortB.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.git-config.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization", is("org-cohort-b")));
    }

    @Test
    void getGitConfig_returns403_whenServiceLacksTheGitConfigScope() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "org-scope", true);

        mockMvc.perform(get("/api/course/course-cohorts/{courseCohortId}/git", cohort.getId())
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", SERVICE_ID)
                        .header("X-Service-Scopes", "MS,course.cohorts.read"))
                .andExpect(status().isForbidden());
    }

    @Test
    void createCohort_associatesGitOrganizationWhenProvided() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programación IV", "Desc"));

        String requestBody = """
                {
                    "course_base_id": "%s",
                    "professor_id": "%s",
                    "start_date": "%s",
                    "end_date": "%s",
                    "organization": "tpi-cohort-create-org"
                }
                """.formatted(
                courseBase.getId(),
                USER_ID,
                LocalDate.now().plusDays(10),
                LocalDate.now().plusMonths(3)
        );

        String responseBody = mockMvc.perform(post("/api/course/course-cohorts")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertTrue(responseBody.contains("id"));
        assertEquals(1, courseIntegrationRepository.count());
        CourseIntegration saved = courseIntegrationRepository.findAll().get(0);
        assertEquals("tpi-cohort-create-org", saved.getOrganizationName());
        assertEquals("GITHUB", saved.getProviderType());
        assertTrue(saved.isActive());
    }

    @Test
    void updateCohort_updatesGitOrganizationWhenProvided() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));
        seedIntegration(cohort, "initial-org", true);

        String updateBody = """
                {
                    "organization": "updated-git-org"
                }
                """;

        mockMvc.perform(patch("/api/course/course-cohorts/{id}", cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk());

        CourseIntegration integration = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(cohort.getId(), "GITHUB")
                .orElseThrow();
        assertEquals("updated-git-org", integration.getOrganizationName());
    }

    @Test
    void startInstallation_returnsRedirect_whenGestorAndConfigured() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));
        seedIntegration(cohort, "tpi-cohort-2026-1", true);

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flow_id").isNotEmpty())
                .andExpect(jsonPath("$.redirect_url",
                        startsWith("https://github.com/apps/test-git-app/installations/new?state=")))
                .andExpect(jsonPath("$.expires_at").isNotEmpty());
    }

    @Test
    void startInstallation_returns403_whenStudent() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "tpi-cohort-2026-1", true);

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void startInstallation_returns401_whenUnauthenticated() throws Exception {
        CourseCohort cohort = seedCohort();

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void startInstallation_returnsRedirect_whenCohortHasNoGitIntegration() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flow_id").isNotEmpty())
                .andExpect(jsonPath("$.redirect_url",
                        startsWith("https://github.com/apps/test-git-app/installations/new?state=")))
                .andExpect(jsonPath("$.expires_at").isNotEmpty());
    }

    @Test
    void startInstallation_returns409_whenAnotherFlowIsPending() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));
        seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)));

        CohortGitInstallationFlow pending = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, pending.getStatus());
    }

    @Test
    void startInstallation_returns409_whenAnotherActorFlowIsPending() throws Exception {
        CourseCohort cohort = seedCohort();
        professorRepository.save(new CourseCohortProfessor(
                cohort, UUID.fromString(USER_ID), CohortProfessorRole.GESTOR));
        seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.randomUUID());

        mockMvc.perform(post("/api/course/course-cohorts/{courseCohortId}/git/installations/github/start",
                        cohort.getId())
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .andExpect(status().isConflict());

        CohortGitInstallationFlow pending = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, pending.getStatus());
    }

    @Test
    void callback_persistsCanonicalVerifiedOrganization_whenExistingIntegration() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "stale-organization", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "Canonical-Org", "Organization"));

        String location = mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678")
                        .param("setup_action", "install"))
                .andExpect(status().isFound())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        assertEquals(linkedLocation(cohort), location);
        assertFalse(location.contains("12345678"));
        assertFalse(location.contains(started.state()));

        verify(installationVerifier).verify(12345678L, TestOrganization.ID);
        CourseIntegration integration = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(cohort.getId(), "GITHUB")
                .orElseThrow();
        assertEquals("12345678", integration.getInstallationId());
        assertEquals("Canonical-Org", integration.getOrganizationName());
    }

    @Test
    void callback_createsIntegration_whenCohortHadNoGitConfiguration() throws Exception {
        CourseCohort cohort = seedCohort();
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "canonical-org", "Organization"));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678")
                        .param("setup_action", "install"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, linkedLocation(cohort)));

        verify(installationVerifier).verify(12345678L, TestOrganization.ID);
        CourseIntegration integration = courseIntegrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(cohort.getId(), "GITHUB")
                .orElseThrow();
        assertEquals("canonical-org", integration.getOrganizationName());
        assertEquals("12345678", integration.getInstallationId());
        assertTrue(integration.isActive());
    }

    @Test
    void callback_returnsTerminalNotFoundCode_andCancelsFlow_whenInstallationIsNotOwned() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.NOT_FOUND, "installation_not_found_for_app",
                "No se encontró una instalación de esta GitHub App para ese ID.", false));

        String location = mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        assertEquals(errorLocation(cohort, "installation_not_found_for_app"), location);
        assertFalse(location.contains("12345678"));
        assertFalse(location.contains(started.state()));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.CANCELLED, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
        assertEquals("tpi-cohort-2026-1", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getOrganizationName());

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "87654321"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        fallbackErrorLocation("installation_state_invalid")));
        verify(installationVerifier, never()).verify(eq(87654321L), any());
    }

    @Test
    void callback_returnsTerminalTargetCode_whenInstallationIsNotAnOrganization() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.valueOf(422), "installation_target_not_organization",
                "La instalación no pertenece a una organización.", false));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "installation_target_not_organization")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.CANCELLED, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
    }

    @Test
    void callback_returnsTerminalInvalidCode_whenVerifierRejectsTheInstallationId() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.BAD_REQUEST, "installation_id_invalid",
                "El identificador de instalación no es válido.", false));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "installation_id_invalid")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.CANCELLED, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
    }

    @Test
    void callback_returnsRetryableUnavailable_andKeepsFlowPending_whenGitHubIsUnavailable() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable",
                "El servicio de verificación no está disponible; reintentá más tarde.", true));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "github_unavailable")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());

        doReturn(new VerifiedGitHubAppInstallationDto(12345678L, "canonical-org", "Organization"))
                .when(installationVerifier).verify(12345678L, TestOrganization.ID);
        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, linkedLocation(cohort)));
        assertEquals("canonical-org", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getOrganizationName());
    }

    @Test
    void callback_returnsServiceAuthFailure_andKeepsFlowPending_whenVerificationAuthIsMisconfigured() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.BAD_GATEWAY, "verification_service_auth_failed",
                "No se pudo autenticar el servicio de verificación.", true));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "verification_service_auth_failed")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
    }

    @Test
    void callback_returnsRetryableMalformedResponse_andKeepsFlowPending() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(verificationFailure(
                HttpStatus.BAD_GATEWAY, "github_installation_response_invalid",
                "La respuesta del servicio de verificación no es válida.", true));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "github_installation_response_invalid")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
    }

    @Test
    void callback_propagatesRateLimitCode_whenGitHubRateLimitsVerification() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(
                new GitHubAppInstallationVerificationException(
                        HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited",
                        "GitHub limitó temporalmente las verificaciones; reintentá más tarde.", true, "120"));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "github_rate_limited")));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, flow.getStatus());
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());
    }

    @Test
    void callback_cancelsTheFlowWithoutMutatingTheIntegrationWhenInstallationIdIsMissing() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration integration = seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("setup_action", "cancel"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, cancelledLocation(cohort)));

        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.CANCELLED, flow.getStatus());
        assertTrue(flow.getConsumedAt() == null);
        assertEquals("inst-999", courseIntegrationRepository.findById(integration.getId())
                .orElseThrow().getInstallationId());

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        fallbackErrorLocation("installation_state_invalid")));
        verify(installationVerifier, never()).verify(anyLong(), any());
    }

    @Test
    void callback_returns400_whenCancellationStateIsUnknown() throws Exception {
        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", "not-a-state")
                        .param("setup_action", "cancel"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        fallbackErrorLocation("installation_state_invalid")));
        verify(installationVerifier, never()).verify(anyLong(), any());
    }

    @Test
    void callback_returnsStateError_whenStateIsUnknown() throws Exception {
        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", "not-a-state")
                        .param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        fallbackErrorLocation("installation_state_invalid")));
        verify(installationVerifier, never()).verify(anyLong(), any());
    }

    @Test
    void callback_returnsInvalidIdCode_whenInstallationIdIsInvalid() throws Exception {
        CourseCohort cohort = seedCohort();
        seedIntegration(cohort, "tpi-cohort-2026-1", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state())
                        .param("installation_id", "abc"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "installation_id_invalid")));

        assertNotNull(installationFlowRepository.findById(started.flowId()).orElseThrow().getStatus());
        verify(installationVerifier, never()).verify(anyLong(), any());
    }

    @Test
    void callback_preservesSafeTerminalHttpErrorWhenCancellationDatabaseFails() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration existing = seedIntegration(cohort, "old-org", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(
                new GitHubAppInstallationVerificationException(HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app", "Rechazo seguro de la instalacion", false, "120"));
        doThrow(new DataAccessResourceFailureException("sensitive database diagnostic"))
                .when(installationFlowRepository).cancelIfPendingAndNotExpiredById(any(), any());

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state()).param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "installation_not_found_for_app")));
        assertEquals("old-org", courseIntegrationRepository.findById(existing.getId())
                .orElseThrow().getOrganizationName());
        assertEquals(CohortGitInstallationFlowStatus.PENDING,
                installationFlowRepository.findById(started.flowId()).orElseThrow().getStatus());
    }

    @Test
    void callback_rejectsOversizedOrganizationFromMockedVerifierWithoutConsumingOrOverwriting() throws Exception {
        CourseCohort cohort = seedCohort();
        CourseIntegration existing = seedIntegration(cohort, "old-org", true);
        CohortGitInstallationFlowService.StartResult started = installationFlowService.start(
                cohort.getId(), UUID.fromString(USER_ID));
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenReturn(
                new VerifiedGitHubAppInstallationDto(12345678L, " " + "x".repeat(201) + " ", "Organization"));

        mockMvc.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", started.state()).param("installation_id", "12345678"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        errorLocation(cohort, "github_installation_response_invalid")));
        assertEquals("old-org", courseIntegrationRepository.findById(existing.getId())
                .orElseThrow().getOrganizationName());
        CohortGitInstallationFlow flow = installationFlowRepository.findById(started.flowId()).orElseThrow();
        assertEquals(CohortGitInstallationFlowStatus.PENDING, flow.getStatus());
        assertTrue(flow.getConsumedAt() == null);
    }

    @Test
    void callback_usesConfiguredBaseUrl_forAnAbsoluteLocation() throws Exception {
        UUID cohortId = UUID.randomUUID();
        CourseGitConfigService service = mock(CourseGitConfigService.class);
        CohortGitInstallationFlowService flowService = mock(CohortGitInstallationFlowService.class);
        when(flowService.requirePending("state")).thenReturn(new PendingFlow(
                UUID.randomUUID(), cohortId, UUID.randomUUID(), "GITHUB"));
        when(service.completeInstallation("state", "12345678", "install")).thenReturn(cohortId);
        MockMvc standalone = MockMvcBuilders.standaloneSetup(
                new CourseCohortGitPublicApiController(service, flowService, "https://courses.example.test/"))
                .build();

        standalone.perform(get("/api/course/public/course-cohorts/git/installations/github/callback")
                        .param("state", "state")
                        .param("installation_id", "12345678")
                        .param("setup_action", "install"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "https://courses.example.test/courses/" + cohortId + "/settings?git=linked"));
    }

    private String linkedLocation(CourseCohort cohort) {
        return "/courses/" + cohort.getId() + "/settings?git=linked";
    }

    private String cancelledLocation(CourseCohort cohort) {
        return "/courses/" + cohort.getId() + "/settings?git=cancelled";
    }

    private String errorLocation(CourseCohort cohort, String code) {
        return "/courses/" + cohort.getId() + "/settings?git=error&code=" + code;
    }

    private String fallbackErrorLocation(String code) {
        return "/courses?git=error&code=" + code;
    }

    private GitHubAppInstallationVerificationException verificationFailure(HttpStatus status, String code,
            String detail, boolean retryable) {
        return new GitHubAppInstallationVerificationException(status, code, detail, retryable);
    }

    private CourseCohort seedCohort() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programación IV", "Descripción"));
        return courseCohortRepository.save(
                new CourseCohort(courseBase, LocalDate.now().plusDays(1), LocalDate.now().plusMonths(3)));
    }

    private CourseIntegration seedIntegration(CourseCohort cohort, String organizationName, boolean active) {
        CourseIntegration integration = CourseIntegration.builder()
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName(organizationName)
                .installationId("inst-999")
                .credentialRef("vault:ref/123")
                .active(active)
                .createdDatetime(LocalDateTime.now())
                .lastUpdatedDatetime(LocalDateTime.now())
                .createdUser(UUID.fromString(USER_ID))
                .lastUpdatedUser(UUID.fromString(USER_ID))
                .build();
        return courseIntegrationRepository.save(integration);
    }
}
