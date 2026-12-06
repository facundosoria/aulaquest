package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A service lists the cohorts of the organization it is signed for, the same set an ADMIN
 * sees: never those of another organization nor the logically deactivated ones.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class OrganizationCourseCohortsListingTest {

    private static final String PATH = "/api/course/course-cohorts/by-organization";
    private static final UUID OTHER_ORG = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final UUID EMPTY_ORG = UUID.fromString("00000000-0000-4000-8000-0000000000c3");
    private static final String READ_SCOPE = "MS,course.cohorts.read";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository baseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    private CourseCohort draft;
    private CourseCohort active;
    private CourseCohort archived;
    private CourseCohort deactivated;
    private CourseCohort otherOrganization;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseBase otherBase = baseRepository.save(
                new CourseBase(institution, null, "Otra materia", null, null, null, OTHER_ORG));

        draft = cohort(base, LocalDate.of(2026, 3, 1), CohortStatus.DRAFT, true);
        active = cohort(base, LocalDate.of(2026, 8, 1), CohortStatus.ACTIVE, true);
        active.setSettings(new HashMap<>(Map.of(
                "displayName", "Comision 1K1", "maxStudents", 30, "gitOrganization", "utn-frc")));
        active = cohortRepository.save(active);
        archived = cohort(base, LocalDate.of(2025, 8, 1), CohortStatus.ARCHIVED, true);
        deactivated = cohort(base, LocalDate.of(2026, 9, 1), CohortStatus.ACTIVE, false);
        otherOrganization = cohort(otherBase, LocalDate.of(2026, 8, 1), CohortStatus.ACTIVE, true);
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort cohort(CourseBase base, LocalDate start, CohortStatus status, boolean isActive) {
        CourseCohort cohort = new CourseCohort(base, start, start.plusMonths(4));
        cohort.setStatus(status);
        if (!isActive) {
            cohort.deactivate();
        }
        return cohortRepository.save(cohort);
    }

    private static MockHttpServletRequestBuilder service(UUID organizationId, String scopes) {
        return get(PATH)
                .header("X-Principal-Type", "service")
                .header("X-Organization-Id", organizationId.toString())
                .param("organization_id", organizationId.toString())
                .header("X-Service-Id", "backoffice-service")
                .header("X-Service-Scopes", scopes);
    }

    @Test
    void listsDraftActiveAndArchivedButNotDeactivatedOrOtherOrganizations() throws Exception {
        mockMvc.perform(service(TestOrganization.ID, READ_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.content[*].id", contains(
                        active.getId().toString(), draft.getId().toString(), archived.getId().toString())))
                .andExpect(jsonPath("$.content[0].organization_id", is(TestOrganization.ID.toString())))
                .andExpect(jsonPath("$.content[0].course_base_name", is("Programacion IV")))
                .andExpect(jsonPath("$.content[0].status", is("ACTIVE")))
                .andExpect(jsonPath("$.content[0].start_date", is("2026-08-01")))
                .andExpect(jsonPath("$.content[0].ai_enabled").isBoolean())
                .andExpect(jsonPath("$.content[0].authoring_enabled").isBoolean())
                .andExpect(jsonPath("$.content[0].settings.display_name", is("Comision 1K1")))
                .andExpect(jsonPath("$.content[0].settings.max_students", is(30)))
                .andExpect(jsonPath("$.content[0].settings.git_organization", is("utn-frc")))
                .andExpect(jsonPath("$.content[0].invitation_code").doesNotExist());
    }

    @Test
    void anotherOrganizationOnlySeesItsOwnCohorts() throws Exception {
        mockMvc.perform(service(OTHER_ORG, READ_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].id", is(otherOrganization.getId().toString())))
                .andExpect(jsonPath("$.content[0].organization_id", is(OTHER_ORG.toString())));
    }

    @Test
    void anOrganizationWithoutCohortsGetsAnEmptyPage() throws Exception {
        mockMvc.perform(service(EMPTY_ORG, READ_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.total_elements", is(0)));
    }

    @Test
    void filtersByStatus() throws Exception {
        mockMvc.perform(service(TestOrganization.ID, READ_SCOPE).param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", contains(archived.getId().toString())));
    }

    @Test
    void pagesAreStableAndDoNotRepeatCohorts() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            String body = mockMvc.perform(service(TestOrganization.ID, READ_SCOPE)
                            .param("page", String.valueOf(page))
                            .param("size", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total_pages", is(3)))
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(body, "$.content[*].id");
            assertThat(ids).hasSize(1);
            seen.addAll(ids);
        }
        assertThat(seen).containsExactly(
                active.getId().toString(), draft.getId().toString(), archived.getId().toString());
        assertThat(new HashSet<>(seen)).hasSize(3);
    }

    @Test
    void cohortsWithTheSameStartDateKeepADeterministicOrder() throws Exception {
        CourseCohort twin = cohort(active.getCourseBase(), active.getStartDate(), CohortStatus.ACTIVE, true);
        List<String> expected = active.getId().toString().compareTo(twin.getId().toString()) < 0
                ? List.of(active.getId().toString(), twin.getId().toString())
                : List.of(twin.getId().toString(), active.getId().toString());

        for (int attempt = 0; attempt < 2; attempt++) {
            String body = mockMvc.perform(service(TestOrganization.ID, READ_SCOPE).param("size", "2"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> ids = JsonPath.read(body, "$.content[*].id");
            assertThat(ids).containsExactlyElementsOf(expected);
        }
    }

    @Test
    void aMismatchedOrganizationIdIsRejected() throws Exception {
        mockMvc.perform(get(PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", OTHER_ORG.toString())
                        .header("X-Service-Id", "backoffice-service")
                        .header("X-Service-Scopes", READ_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-mismatch"));
    }

    @Test
    void aServiceWithoutOrganizationIsRejected() throws Exception {
        mockMvc.perform(get(PATH)
                        .header("X-Principal-Type", "service")
                        .header("X-Service-Id", "backoffice-service")
                        .header("X-Service-Scopes", READ_SCOPE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-required"));
    }

    @Test
    void aServiceWithoutTheCohortsScopeIsForbidden() throws Exception {
        mockMvc.perform(service(TestOrganization.ID, "MS,course.enrollment.read"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aPersonCannotCallTheServiceListing() throws Exception {
        mockMvc.perform(get(PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "00000000-0000-4000-8000-0000000000ad")
                        .header("X-User-Roles", "ADMIN")
                        .header("X-Organization-Id", TestOrganization.ID.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aPageLargerThanTheMaximumIsRejected() throws Exception {
        mockMvc.perform(service(TestOrganization.ID, READ_SCOPE).param("size", "101"))
                .andExpect(status().isBadRequest());
    }
}
