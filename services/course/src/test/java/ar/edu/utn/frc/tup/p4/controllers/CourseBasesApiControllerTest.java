package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

@SpringBootTest
@Transactional
class CourseBasesApiControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    private static final String UNKNOWN_ID = "00000000-0000-0000-0000-000000000999";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", "GESTOR"))
                .build();
    }

    @Test
    void listsOnlyActiveCourseBasesForAnInstitution() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Active course", null));
        CourseBase inactive = TestOrganization.courseBase(institution, "Inactive course", null);
        inactive.deactivate();
        courseBaseRepository.save(inactive);

        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", institution.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("Active course"))
                .andExpect(jsonPath("$.content[0].active").value(true))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    void listsActiveAndInactiveCourseBasesOrderedByNameWhenIncludeInactiveIsTrue() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "programming", null));
        CourseBase inactive = TestOrganization.courseBase(institution, "Databases", null);
        inactive.deactivate();
        courseBaseRepository.save(inactive);
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Álgebra", null));

        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", institution.getId())
                        .param("include_inactive", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name", contains("Álgebra", "Databases", "programming")))
                .andExpect(jsonPath("$.content[*].active", contains(true, false, true)))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(1));

        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", institution.getId())
                        .param("include_inactive", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name", contains("Álgebra", "programming")))
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    void listsActiveCourseBasesWithPagination() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Course A", null));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Course B", null));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Course C", null));

        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", institution.getId())
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2));

        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", institution.getId())
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.total_pages").value(2));
    }

    @Test
    void updatesACourseBaseAndReturnsItsNewData() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "PROG", "Programming", "Old summary", "Old details", null));
        String body = "{\"short_name\":\" PROG-2 \",\"name\":\" Programming II \","
                + "\"short_description\":\"New summary\",\"long_description\":\"\"}";

        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(courseBase.getId().toString()))
                .andExpect(jsonPath("$.institution_id").value(institution.getId().toString()))
                .andExpect(jsonPath("$.short_name").value("PROG-2"))
                .andExpect(jsonPath("$.name").value("Programming II"))
                .andExpect(jsonPath("$.short_description").value("New summary"))
                .andExpect(jsonPath("$.long_description").value(nullValue()))
                .andExpect(jsonPath("$.active").value(true));

        CourseBase updated = courseBaseRepository.findById(courseBase.getId()).orElseThrow();
        assertEquals("Programming II", updated.getName());
        assertNull(updated.getLongDescription());
        assertEquals(UUID.fromString(USER_ID), updated.getLastUpdatedUser());
    }

    @Test
    void allowsTakingTheNameOfAnInactiveCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase inactive = TestOrganization.courseBase(institution, "Databases", null);
        inactive.deactivate();
        courseBaseRepository.save(inactive);
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));

        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"databases\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("databases"));
    }

    @Test
    void rejectsAnUpdateWithANameTakenByAnotherActiveCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Databases", null));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));

        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"DATABASES\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_BASE_NAME_TAKEN"));

        assertEquals("Programming", courseBaseRepository.findById(courseBase.getId()).orElseThrow().getName());
    }

    @Test
    void rejectsInvalidUpdateBodies() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));

        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"short_name\":\"PROG\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Programming\",\"short_description\":\"" + "x".repeat(151) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("shortDescription"));

        assertEquals("Programming", courseBaseRepository.findById(courseBase.getId()).orElseThrow().getName());
    }

    @Test
    void rejectsUpdatingAnUnknownOrInactiveCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase inactive = TestOrganization.courseBase(institution, "Programming", null);
        inactive.deactivate();
        inactive = courseBaseRepository.save(inactive);

        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", UNKNOWN_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Other\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/course/course-base/{courseBaseId}", inactive.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Other\"}"))
                .andExpect(status().isNotFound());

        assertEquals("Programming", courseBaseRepository.findById(inactive.getId()).orElseThrow().getName());
    }

    @Test
    void rejectsProfessorFromUpdatingCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));

        buildMockMvcForRole("PROFESSOR")
                .perform(put("/api/course/course-base/{courseBaseId}", courseBase.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Other\"}"))
                .andExpect(status().isForbidden());

        assertEquals("Programming", courseBaseRepository.findById(courseBase.getId()).orElseThrow().getName());
    }

    @ParameterizedTest
    @EnumSource(value = CohortStatus.class, names = {"DRAFT", "ACTIVE", "ARCHIVED"})
    void rejectsDeactivatingACourseBaseWithAnyActiveCohort(CohortStatus status) throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));
        saveCohort(courseBase, status, true);

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("COURSE_BASE_HAS_COHORTS"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-base-has-cohorts"));

        assertTrue(courseBaseRepository.findById(courseBase.getId()).orElseThrow().isActive());
    }

    @Test
    void deactivatesACourseBaseWhoseCohortsAreDeleted() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));
        saveCohort(courseBase, CohortStatus.ARCHIVED, false);
        saveCohort(courseBase, CohortStatus.DRAFT, false);
        CourseBase other = courseBaseRepository.save(TestOrganization.courseBase(institution, "Databases", null));
        saveCohort(other, CohortStatus.ACTIVE, true);

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isNoContent());

        assertFalse(courseBaseRepository.findById(courseBase.getId()).orElseThrow().isActive());
    }

    @Test
    void keepsDeactivationIdempotentEvenWhenTheInactiveCourseBaseHasOpenCohorts() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programming", null);
        courseBase.deactivate();
        courseBase = courseBaseRepository.save(courseBase);
        saveCohort(courseBase, CohortStatus.ACTIVE, true);

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isNoContent());
    }

    @Test
    void softDeletesACourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programming", null));

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isNoContent());

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isNoContent());

        CourseBase deleted = courseBaseRepository.findById(courseBase.getId()).orElseThrow();
        assertFalse(deleted.isActive());
        assertEquals(UUID.fromString(USER_ID), deleted.getLastUpdatedUser());
        mockMvc.perform(get("/api/course/course-base/{courseBaseId}", courseBase.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsNotFoundForUnknownResources() throws Exception {
        mockMvc.perform(get("/api/course/course-base/{courseBaseId}", UNKNOWN_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Course Base not found"))
                .andExpect(jsonPath("$.trace").doesNotExist());
        mockMvc.perform(get("/api/course/course-base/institution/{institutionId}", UNKNOWN_ID))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/deactivate", UNKNOWN_ID))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/activate", UNKNOWN_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    void reactivatesAnInactiveCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programming", null);
        courseBase.deactivate();
        courseBase = courseBaseRepository.save(courseBase);

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/activate", courseBase.getId()))
                .andExpect(status().isNoContent());

        CourseBase reactivated = courseBaseRepository.findById(courseBase.getId()).orElseThrow();
        assertTrue(reactivated.isActive());
        assertEquals(UUID.fromString(USER_ID), reactivated.getLastUpdatedUser());

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/activate", courseBase.getId()))
                .andExpect(status().isNoContent());
    }

    @Test
    void allowsProfessorToListActiveCourseBasesForAnInstitution() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        courseBaseRepository.save(TestOrganization.courseBase(institution, "Active course for prof", null));

        buildMockMvcForRole("PROFESSOR")
                .perform(get("/api/course/course-base/institution/{institutionId}", institution.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("Active course for prof"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    void allowsProfessorToGetCourseBaseById() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programming Prof", null));

        buildMockMvcForRole("PROFESSOR")
                .perform(get("/api/course/course-base/{courseBaseId}", courseBase.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Programming Prof"));
    }

    @Test
    void createsCourseBaseSuccessfully() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        String body = "{\"institution_id\":\"" + institution.getId() + "\",\"name\":\"New Base\"}";

        mockMvc.perform(post("/api/course/course-base")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("New Base"));
    }

    @Test
    void rejectsProfessorFromCreatingCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        String body = "{\"institution_id\":\"" + institution.getId() + "\",\"name\":\"New Base\"}";

        buildMockMvcForRole("PROFESSOR")
                .perform(post("/api/course/course-base")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void listsTheCoursesOfASubjectInUseFirstWithoutTheRemovedOnes() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programming", null));
        saveCohort(courseBase, CohortStatus.ARCHIVED, true);
        saveCohort(courseBase, CohortStatus.ACTIVE, true);
        saveCohort(courseBase, CohortStatus.DRAFT, false);
        CourseBase other = courseBaseRepository.save(TestOrganization.courseBase(institution, "Databases", null));
        saveCohort(other, CohortStatus.ACTIVE, true);

        mockMvc.perform(get("/api/course/course-base/{courseBaseId}/course-cohorts", courseBase.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].course_base_name").value("Programming"))
                .andExpect(jsonPath("$[1].status").value("ARCHIVED"));
    }

    @Test
    void returnsNotFoundForTheCoursesOfAnUnknownSubject() throws Exception {
        mockMvc.perform(get("/api/course/course-base/{courseBaseId}/course-cohorts", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsProfessorFromListingTheCoursesOfASubject() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programming", null));

        buildMockMvcForRole("PROFESSOR")
                .perform(get("/api/course/course-base/{courseBaseId}/course-cohorts", courseBase.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsProfessorFromDeactivatingCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programming", null));

        buildMockMvcForRole("PROFESSOR")
                .perform(patch("/api/course/course-base/{courseBaseId}/deactivate", courseBase.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void activatesCourseBaseSuccessfully() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = TestOrganization.courseBase(institution, "Deactivated Course", null);
        courseBase.deactivate();
        courseBase = courseBaseRepository.save(courseBase);

        mockMvc.perform(patch("/api/course/course-base/{courseBaseId}/activate", courseBase.getId()))
                .andExpect(status().isNoContent());

        assertTrue(courseBaseRepository.findById(courseBase.getId()).orElseThrow().isActive());
    }

    @Test
    void rejectsProfessorFromActivatingCourseBase() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programming", null);
        courseBase.deactivate();
        courseBase = courseBaseRepository.save(courseBase);

        buildMockMvcForRole("PROFESSOR")
                .perform(patch("/api/course/course-base/{courseBaseId}/activate", courseBase.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsStudentFromListingCourseBases() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN", true));

        buildMockMvcForRole("STUDENT")
                .perform(get("/api/course/course-base/institution/{institutionId}", institution.getId()))
                .andExpect(status().isForbidden());
    }

    private void saveCohort(CourseBase courseBase, CohortStatus status, boolean active) {
        CourseCohort cohort = new CourseCohort(courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(status);
        cohort.setActive(active);
        courseCohortRepository.save(cohort);
    }

    private MockMvc buildMockMvcForRole(String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", role))
                .build();
    }
}
