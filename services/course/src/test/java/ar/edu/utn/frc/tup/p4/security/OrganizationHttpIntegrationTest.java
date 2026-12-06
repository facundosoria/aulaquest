package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP tests verifying tenant isolation and header propagation
 * when app.organization.require-context is enabled.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
@TestPropertySource(properties = "app.organization.require-context=true")
@Transactional
class OrganizationHttpIntegrationTest {

    private static final UUID UBA_ID = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RequestContextHolder.resetRequestAttributes();
        OrganizationScope.setRequireContext(true);
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        OrganizationScope.setRequireContext(false);
    }

    @Test
    void userRequestWithoutOrganizationHeaderReturnsNotFoundWhenContextRequired() throws Exception {
        Institution inst = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(
                new CourseBase(inst, "TUP", "Algoritmos", null, null, null, TestOrganization.ID));

        UUID userId = UUID.randomUUID();
        mockMvc.perform(get("/api/course/course-base/" + base.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .header(IdentityHeaders.USER_ROLES, "GESTOR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void userRequestWithOrganizationHeaderIsTenantIsolated() throws Exception {
        Institution inst = institutionRepository.save(new Institution("Multi-org", true));
        CourseBase tupBase = courseBaseRepository.save(
                new CourseBase(inst, "TUP", "Fisica I", null, null, null, TestOrganization.ID));
        CourseBase ubaBase = courseBaseRepository.save(
                new CourseBase(inst, "UBA", "Fisica II", null, null, null, UBA_ID));

        UUID userId = UUID.randomUUID();

        // Accessing UBA base with UBA header succeeds
        mockMvc.perform(get("/api/course/course-base/" + ubaBase.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .header(IdentityHeaders.USER_ROLES, "GESTOR")
                        .header(OrganizationScope.HEADER, UBA_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ubaBase.getId().toString()));

        // Accessing TUP base with UBA header returns 404
        mockMvc.perform(get("/api/course/course-base/" + tupBase.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .header(IdentityHeaders.USER_ROLES, "GESTOR")
                        .header(OrganizationScope.HEADER, UBA_ID.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void m2mServiceRequestWithoutOrganizationIsRejectedWithOrganizationRequired() throws Exception {
        Institution inst = institutionRepository.save(new Institution("M2M Inst", true));
        CourseBase tupBase = courseBaseRepository.save(
                new CourseBase(inst, "TUP", "Paradigmas", null, null, null, TestOrganization.ID));
        CourseCohort tupCohort = courseCohortRepository.save(
                new CourseCohort(tupBase, LocalDate.now(), LocalDate.now().plusMonths(4)));
        tupCohort.setStatus(CohortStatus.ACTIVE);

        UUID professorId = UUID.randomUUID();
        CourseCohortProfessor assignment = new CourseCohortProfessor(
                tupCohort, professorId, CohortProfessorRole.PROFESSOR);
        assignment.setActive(true);
        courseCohortProfessorRepository.save(assignment);

        // A service principal that sends no organization param/header is rejected: there is no default.
        mockMvc.perform(get("/api/course/course-cohorts/" + tupCohort.getId()
                                + "/teaching-memberships/" + professorId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.teaching-membership.read"))
                .andExpect(status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));
    }

    @Test
    void m2mServiceRequestRequiresHeaderAndRejectsAConflictingQuery() throws Exception {
        Institution inst = institutionRepository.save(new Institution("M2M Tenant Inst", true));
        CourseBase ubaBase = courseBaseRepository.save(
                new CourseBase(inst, "UBA", "Sistemas", null, null, null, UBA_ID));
        CourseCohort ubaCohort = courseCohortRepository.save(
                new CourseCohort(ubaBase, LocalDate.now(), LocalDate.now().plusMonths(4)));
        ubaCohort.setStatus(CohortStatus.ACTIVE);

        UUID professorId = UUID.randomUUID();
        CourseCohortProfessor assignment = new CourseCohortProfessor(
                ubaCohort, professorId, CohortProfessorRole.PROFESSOR);
        assignment.setActive(true);
        courseCohortProfessorRepository.save(assignment);

        // A query cannot replace the signed organization header.
        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId()
                                + "/teaching-memberships/" + professorId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.teaching-membership.read")
                        .param("organization_id", UBA_ID.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));

        // The header supplies the organization; a matching query remains valid.
        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId()
                                + "/teaching-memberships/" + professorId)
                        .param("organization_id", UBA_ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(OrganizationScope.HEADER, UBA_ID.toString())
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.teaching-membership.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(ubaCohort.getId().toString()))
                .andExpect(jsonPath("$.user_id").value(professorId.toString()))
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId()
                                + "/teaching-memberships/" + professorId)
                        .param("organization_id", TestOrganization.ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(OrganizationScope.HEADER, UBA_ID.toString())
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.teaching-membership.read"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-mismatch"));
    }
    @Test
    void m2mServiceRequestCohortByIdEnforcesTenantIsolation() throws Exception {
        Institution inst = institutionRepository.save(new Institution("M2M Cohort Inst", true));
        CourseBase ubaBase = courseBaseRepository.save(
                new CourseBase(inst, "UBA", "Redes", null, null, null, UBA_ID));
        CourseCohort ubaCohort = courseCohortRepository.save(
                new CourseCohort(ubaBase, LocalDate.now(), LocalDate.now().plusMonths(4)));
        ubaCohort.setStatus(CohortStatus.ACTIVE);

        // Without the organization header the request is rejected, even with a valid query.
        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId())
                        .param("organization_id", UBA_ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.cohorts.read"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));

        // The signed organization header scopes the request.
        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId())
                        .param("organization_id", UBA_ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(OrganizationScope.HEADER, UBA_ID.toString())
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.cohorts.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ubaCohort.getId().toString()));

        mockMvc.perform(get("/api/course/course-cohorts/" + ubaCohort.getId())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(OrganizationScope.HEADER, UBA_ID.toString())
                        .header(IdentityHeaders.SERVICE_ID, "llm-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,course.cohorts.read"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-mismatch"));
    }
}
