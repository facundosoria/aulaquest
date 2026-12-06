package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentRosterProcessingService;
import ar.edu.utn.frc.tup.p4.services.studentRoster.StudentTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "authz.mode=on",
        "authz.users-base-url=http://localhost:9999"
})
class StudentTemplatesApiControllerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortService courseCohortService;

    @MockitoBean
    private PermissionSource permissionSource;

    /** Secured MockMvc without gateway headers used for unauthenticated scenarios. */
    private MockMvc anonymousMockMvc;

    /** Gestor identifier used in the scenarios. */
    private static final UUID GESTOR_ID = UUID.randomUUID();

    /** Administrator with the read-only course enrollment pack. */
    private static final UUID ADMIN_ID = UUID.randomUUID();

    /** Student without the enrollment roster permission. */
    private static final UUID STUDENT_ID = UUID.randomUUID();

    /** Professor identifier used in the scenarios. */
    private static final UUID PROFESSOR_ID = UUID.randomUUID();

    /** Professor identifier unattached to any cohort. */
    private static final UUID UNATTACHED_ID = UUID.randomUUID();

    /** Organization used to prove tenant isolation. */
    private static final UUID FOREIGN_ORGANIZATION_ID = UUID.randomUUID();

    @BeforeEach
    void cleanDatabase() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID userId = invocation.getArgument(0);
            Set<String> permissions = userId.equals(ADMIN_ID)
                    ? Set.of("course.enrollments.read", "course.cohort-scope.read")
                    : userId.equals(GESTOR_ID) || userId.equals(PROFESSOR_ID)
                    ? Set.of("course.enrollments.read", "course.enrollment.write",
                            "course.cohort-management.write", "course.cohort-lifecycle.write")
                    : Set.of();
            return new PermissionSnapshot(userId, TestOrganization.ID, 1L, permissions);
        });
        anonymousMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
        studentRosterRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @Test
    void downloadsCsvTemplateAsGestor() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(StudentTemplateService.STUDENT_TEMPLATE_HEADER))
                .andExpect(header().string("Content-Disposition",
                        containsString("student-template-" + cohortId + ".csv")));
    }

    @Test
    void downloadsCsvTemplateAsProfessorWithWriteAccess() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(StudentTemplateService.STUDENT_TEMPLATE_HEADER));
    }

    @Test
    void templateNeverIncludesStudentsAlreadyRegistered() throws Exception {
        UUID cohortId = createCohort(GESTOR_ID);
        uploadCsv(cohortId, "institutional_email\nb@test.com\na@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(StudentTemplateService.STUDENT_TEMPLATE_HEADER));
    }

    @Test
    void templateNeverIncludesTheNamesLoadedFromTheCsv() throws Exception {
        UUID cohortId = createCohort(GESTOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com", GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().string(StudentTemplateService.STUDENT_TEMPLATE_HEADER));
    }

    @Test
    void rosterIsTheOnlyDownloadThatCarriesTheStudents() throws Exception {
        UUID cohortId = createCohort(GESTOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com", GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        StudentTemplateService.STUDENT_TEMPLATE_HEADER
                                + "\na@test.com"));
    }

    @Test
    void downloadsStudentRosterAsGestor() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com\nb@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(
                        StudentTemplateService.STUDENT_TEMPLATE_HEADER
                                + "\na@test.com\nb@test.com"))
                .andExpect(header().string("Content-Disposition",
                        containsString("student-roster-" + cohortId + ".csv")));
    }

    @Test
    void downloadsStudentRosterAsProfessorWithWriteAccess() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(
                        StudentTemplateService.STUDENT_TEMPLATE_HEADER + "\na@test.com"));
    }

    @Test
    void exportedRosterCanBeUploadedAgainWithoutEditing() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com", GESTOR_ID, "GESTOR");

        String exportedCsv = securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        MockMultipartFile file = csvFile("round-trip.csv", exportedCsv);

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed_count").value(1))
                .andExpect(jsonPath("$.added_count").value(0))
                .andExpect(jsonPath("$.duplicate_count").value(1));
    }

    @Test
    void returnsForbiddenWhenRosterExportHasNoAccess() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(UNATTACHED_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsNotFoundWhenRosterExportCohortDoesNotExist() throws Exception {
        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/00000000-0000-0000-0000-000000000000/student-roster"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsUnauthorizedWhenRosterExportHasNoGatewayHeaders() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        anonymousMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsForbiddenWhenUserHasNoAccessToTheCohort() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(UNATTACHED_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsNotFoundWhenCohortDoesNotExist() throws Exception {
        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/00000000-0000-0000-0000-000000000000/student-template"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsUnauthorizedWhenUserHeadersAreMissing() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        anonymousMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsForbiddenWhenRoleIsNotAllowed() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(STUDENT_ID, "STUDENT")
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadTheRosterButCannotWriteIt() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com", GESTOR_ID, "GESTOR");
        MockMvc adminMockMvc = securedMockMvc(ADMIN_ID, "ADMIN");

        adminMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/student-template", cohortId))
                .andExpect(status().isOk());
        adminMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/student-roster", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().string("institutional_email\na@test.com"));
        adminMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].institutional_email").value("a@test.com"));
        adminMockMvc
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(csvFile("students.csv", "institutional_email\na@test.com")))
                .andExpect(status().isForbidden());
        assertEquals(1, studentRosterRepository.countByCourseCohortIdAndActiveTrue(cohortId));
    }

    @Test
    void adminCannotReadARosterFromAnotherOrganization() throws Exception {
        UUID foreignCohortId = createCohort(PROFESSOR_ID, FOREIGN_ORGANIZATION_ID);

        securedMockMvc(ADMIN_ID, "ADMIN")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", foreignCohortId))
                .andExpect(status().isNotFound());
    }

    @Test
    void listsTheStudentsOfTheCohortAsGestor() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\nb@test.com\na@test.com", GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content[0].institutional_email").value("a@test.com"))
                .andExpect(jsonPath("$.content[0].student_number").doesNotExist())
                .andExpect(jsonPath("$.content[0].first_name").doesNotExist())
                .andExpect(jsonPath("$.content[0].last_name").doesNotExist())
                .andExpect(jsonPath("$.content[1].institutional_email").value("b@test.com"));
    }

    @Test
    void listsTheStudentsOfTheCohortAsProfessorWithWriteAccess() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].institutional_email").value("a@test.com"))
                .andExpect(jsonPath("$.content[0].student_number").doesNotExist());
    }

    @Test
    void returnsNullNamesForRostersUploadedWithoutThem() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].first_name").doesNotExist())
                .andExpect(jsonPath("$.content[0].last_name").doesNotExist());
    }

    @Test
    void searchesTheStudentsByInstitutionalEmailIgnoringCase() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com\nb@test.com", GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId)
                        .param("search", "B@TEST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].institutional_email").value("b@test.com"));
    }

    @Test
    void returnsAnEmptyContentWhenTheSearchMatchesNobody() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId)
                        .param("search", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.total_elements").value(0))
                .andExpect(jsonPath("$.total_pages").value(0));
    }

    @Test
    void paginatesTheStudentsOfTheCohort() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        uploadCsv(cohortId, "institutional_email\na@test.com\nb@test.com\nc@test.com",
                GESTOR_ID, "GESTOR");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId)
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].institutional_email").value("c@test.com"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2));
    }

    @Test
    void returnsBadRequestWhenThePageSizeIsZero() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId)
                        .param("size", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsBadRequestWhenThePageSizeExceedsTheMaximum() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId)
                        .param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsForbiddenWhenTheUserCannotListTheStudents() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        securedMockMvc(UNATTACHED_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        securedMockMvc(STUDENT_ID, "STUDENT")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isForbidden());

        securedMockMvc(UNATTACHED_ID, "ADMIN")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsNotFoundWhenTheCohortToListDoesNotExist() throws Exception {
        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(get("/api/course/course-cohorts/00000000-0000-0000-0000-000000000000/students"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsUnauthorizedWhenTheListingHasNoGatewayHeaders() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);

        anonymousMockMvc
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadsEmailOnlyAndLeavesOptionalRosterMetadataEmpty() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added_count").value(1))
                .andExpect(jsonPath("$.rejected_count").value(0));

        StudentRoster saved = studentRosterRepository
                .findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(cohortId, "a@test.com")
                .orElseThrow();
        assertNull(saved.getStudentNumber());
        assertNull(saved.getFirstName());
        assertNull(saved.getLastName());
    }

    @Test
    void rejectsCsvWithTheRemovedRosterColumns() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv",
                "student_number,institutional_email\n101,a@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadsAValidCsvAsGestorPersistingTheStudents() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv",
                "institutional_email\na@test.com\nb@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.processed_count").value(2))
                .andExpect(jsonPath("$.added_count").value(2))
                .andExpect(jsonPath("$.duplicate_count").value(0))
                .andExpect(jsonPath("$.rejected_count").value(0))
                .andExpect(jsonPath("$.errors", hasSize(0)));

        assertEquals(2, studentRosterRepository.countByCourseCohortIdAndActiveTrue(cohortId));
    }

    @Test
    void uploadsAValidCsvAsProfessorWithWriteAccess() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added_count").value(1));
    }

    @Test
    void uploadsCsvWithInvalidAndDuplicatedRowsKeepingTheValidOnes() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv",
                "institutional_email\n"
                        + "a@test.com\n"
                        + "a@test.com\n"
                        + "invalid-email\n"
                        + "d@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed_count").value(4))
                .andExpect(jsonPath("$.added_count").value(2))
                .andExpect(jsonPath("$.duplicate_count").value(1))
                .andExpect(jsonPath("$.rejected_count").value(1))
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[0].row_number").value(3))
                .andExpect(jsonPath("$.errors[0].field").value("institutional_email"));

        assertEquals(2, studentRosterRepository.countByCourseCohortIdAndActiveTrue(cohortId));
    }

    @Test
    void uploadsAnEmailOnlyCsvAndListsTheEntriesWithoutStudentNumber() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv",
                "institutional_email\nAna@Test.com\nbeto@test.com\nana@test.com");

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added_count").value(2))
                .andExpect(jsonPath("$.duplicate_count").value(1));

        securedMockMvc(PROFESSOR_ID, "PROFESSOR")
                .perform(get("/api/course/course-cohorts/{cohortId}/students", cohortId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.content[0].institutional_email").value("ana@test.com"))
                .andExpect(jsonPath("$.content[0].student_number").doesNotExist());
    }

    @Test
    void reportsRowsAlreadyUploadedAsDuplicatesWithoutAddingThemAgain() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile firstUpload = csvFile("students.csv",
                "institutional_email\na@test.com");
        MockMultipartFile secondUpload = csvFile("students.csv",
                "institutional_email\n"
                        + "a@test.com\n"
                        + "b@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(firstUpload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added_count").value(1));

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(secondUpload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed_count").value(2))
                .andExpect(jsonPath("$.added_count").value(1))
                .andExpect(jsonPath("$.duplicate_count").value(1));

        assertEquals(2, studentRosterRepository.countByCourseCohortIdAndActiveTrue(cohortId));
    }

    @Test
    void returnsBadRequestWhenTheStructureDoesNotMatchTheTemplate() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv", "name,email\n101,a@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void returnsBadRequestWhenTheFileIsNotACsv() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = new MockMultipartFile("file", "students.txt",
                "text/csv",
                "institutional_email\ntxt@test.com".getBytes(StandardCharsets.UTF_8));

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aStudentWithoutAProfessorAssignmentCannotWriteTheRoster() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        // legacyRoles lets STUDENT through for student TAs; the cohort write check is what stops this student.
        MockMvc student = securedMockMvc(UNATTACHED_ID, "STUDENT");

        student.perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(csvFile("students.csv", "institutional_email\na@test.com")))
                .andExpect(status().isForbidden());
        student.perform(post("/api/course/course-cohorts/{cohortId}/student-roster/entries", cohortId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"institutional_email\":\"a@test.com\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsForbiddenWhenProfessorHasNoAccessToTheUpload() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(UNATTACHED_ID, "PROFESSOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsNotFoundWhenUploadingToANonExistingCohort() throws Exception {
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/00000000-0000-0000-0000-000000000000/student-template")
                        .file(file))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsUnauthorizedWhenUploadingWithoutGatewayHeaders() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        anonymousMockMvc
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTheUploadWhenTheCohortExceedsItsCapacity() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        seedActiveStudents(cohortId, StudentRosterProcessingService.MAX_ACTIVE_STUDENTS);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        assertEquals(StudentRosterProcessingService.MAX_ACTIVE_STUDENTS,
                studentRosterRepository
                        .findStudentNumbersByCourseCohortIdAndActiveTrue(cohortId).size());
    }

    @Test
    void acceptsTheUploadThatFillsTheCohortUpToItsCapacity() throws Exception {
        UUID cohortId = createCohort(PROFESSOR_ID);
        seedActiveStudents(cohortId, StudentRosterProcessingService.MAX_ACTIVE_STUDENTS - 1);
        MockMultipartFile file = csvFile("students.csv", "institutional_email\na@test.com");

        securedMockMvc(GESTOR_ID, "GESTOR")
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added_count").value(1));

        assertEquals(StudentRosterProcessingService.MAX_ACTIVE_STUDENTS,
                studentRosterRepository
                        .findStudentNumbersByCourseCohortIdAndActiveTrue(cohortId).size());
    }

    private MockMvc securedMockMvc(UUID userId, String... roles) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(post("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header(OrganizationScope.HEADER, TestOrganization.ID.toString())
                        .header("X-User-Roles", String.join(",", roles)))
                .build();
    }

    private UUID createCohort(UUID professorId) {
        return createCohort(professorId, TestOrganization.ID);
    }

    private UUID createCohort(UUID professorId, UUID organizationId) {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                new CourseBase(institution, null, "Programación", "Inicial", null, null, organizationId));
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto()
                .courseBaseId(courseBase.getId())
                .professorId(professorId)
                .startDate(LocalDate.now().plusDays(1))
                .endDate(LocalDate.now().plusMonths(4));
        return courseCohortService.create(request).getId();
    }

    private MockMultipartFile csvFile(String filename, String content) {
        return new MockMultipartFile("file", filename, "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
    }

    private void seedActiveStudents(UUID cohortId, int count) {
        List<StudentRoster> rows = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            rows.add(StudentRoster.builder()
                    .courseCohort(CourseCohort.builder().id(cohortId).build())
                    .studentNumber(String.format("100000%03d", index))
                    .institutionalEmail(String.format("student%03d@test.com", index))
                    .createdUser(GESTOR_ID)
                    .active(true)
                    .build());
        }
        studentRosterRepository.saveAll(rows);
    }

    private void uploadCsv(UUID cohortId, String content, UUID userId, String... roles)
            throws Exception {
        securedMockMvc(userId, roles)
                .perform(multipart("/api/course/course-cohorts/{cohortId}/student-template", cohortId)
                        .file(csvFile("students.csv", content)))
                .andExpect(status().isOk());
    }
}
