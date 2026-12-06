package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the list of cohort sections for a microservice principal, which the
 * Roadmap service uses with the {@code course.sections.read} scope, next to the
 * unchanged person scoping.
 */
@SpringBootTest
@Transactional
class CourseSectionsServicePrincipalTest {

    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseSectionRepository courseSectionRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository courseCohortProfessorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CohortGroupRepository cohortGroupRepository;

    @Autowired
    private CohortGroupMemberRepository cohortGroupMemberRepository;

    @Autowired
    private CourseActivityRepository courseActivityRepository;

    @Autowired
    private ContentRestrictionSetRepository contentRestrictionSetRepository;


    @BeforeEach
    void setUp() {
        courseSectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc serviceClient(String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "roadmap-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private MockMvc personClient(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private CourseCohort persistCohort() {
        Institution institution = institutionRepository.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        return courseCohortRepository.save(cohort);
    }

    private void assignProfessor(CourseCohort cohort, UUID professorId, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort).professorId(professorId).role(role).active(true).build());
    }

    private void enroll(CourseCohort cohort, UUID studentId) {
        enrollmentRepository.save(new Enrollment(cohort, studentId,
                "INVITATION_CODE", EnrollmentStatus.VALIDATED, studentId));
    }

    private CourseSection persistSection(CourseCohort cohort, int order, boolean visible, boolean active) {
        CourseSection section = new CourseSection(cohort, "Section " + order, "d", order);
        section.markCreatedBy(PROFESSOR_ID);
        section.setVisible(visible);
        section.setActive(active);
        return courseSectionRepository.saveAndFlush(section);
    }

    private CourseActivity persistActivity(CourseSection section) {
        CourseActivity activity = new CourseActivity(section, "Quiz", "d", 0, List.of());
        activity.markCreatedBy(PROFESSOR_ID);
        return courseActivityRepository.saveAndFlush(activity);
    }

    private String sectionsPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/sections";
    }

    @Test
    void serviceWithScopeGetsActiveSectionsIncludingHidden() throws Exception {
        CourseCohort cohort = persistCohort();
        persistSection(cohort, 0, true, true);
        persistSection(cohort, 1, false, true);
        persistSection(cohort, 2, true, false);

        serviceClient("MS,course.sections.read").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content.length()", is(2)))
                .andExpect(jsonPath("$.content[0].is_visible", is(true)))
                .andExpect(jsonPath("$.content[0].is_active", is(true)))
                .andExpect(jsonPath("$.content[1].is_visible", is(false)))
                .andExpect(jsonPath("$.content[1].is_active", is(true)));
    }

    @Test
    void serviceWithoutTheScopeIsForbidden() throws Exception {
        CourseCohort cohort = persistCohort();
        persistSection(cohort, 0, true, true);

        serviceClient("MS").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void professorStillSeesHiddenSections() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        persistSection(cohort, 0, true, true);
        persistSection(cohort, 1, false, true);
        persistSection(cohort, 2, true, false);

        personClient(PROFESSOR_ID, "PROFESSOR").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)));
    }

    @Test
    void studentStillSeesOnlyVisibleSections() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        persistSection(cohort, 0, true, true);
        persistSection(cohort, 1, false, true);
        persistSection(cohort, 2, true, false);

        personClient(studentId, "STUDENT").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].is_visible", is(true)));
    }

    @Test
    void serviceOnAMissingCohortReturns404() throws Exception {
        serviceClient("MS,course.sections.read").perform(get(sectionsPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceOnAnInactiveCohortReturns404() throws Exception {
        CourseCohort cohort = persistCohort();
        persistSection(cohort, 0, true, true);
        cohort.setActive(false);
        courseCohortRepository.saveAndFlush(cohort);

        serviceClient("MS,course.sections.read").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceWithScopeCanGetSectionRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);

        serviceClient("MS,course.sections.read")
                .perform(get("/api/course/course-sections/" + section.getId() + "/restrictions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ALL")))
                .andExpect(jsonPath("$.on_unmet", is("LOCKED")));
    }

    @Test
    void serviceWithoutScopeCannotGetSectionRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);

        serviceClient("MS")
                .perform(get("/api/course/course-sections/" + section.getId() + "/restrictions"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceWithRestrictionsScopeCanGetSectionRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);

        serviceClient("MS,course.restrictions.read")
                .perform(get("/api/course/course-sections/" + section.getId() + "/restrictions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ALL")))
                .andExpect(jsonPath("$.on_unmet", is("LOCKED")));
    }

    @Test
    void serviceWithScopeCanGetActivityRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseActivity activity = persistActivity(section);

        serviceClient("MS,course.restrictions.read")
                .perform(get("/api/course/course-activities/" + activity.getId() + "/restrictions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ALL")))
                .andExpect(jsonPath("$.on_unmet", is("LOCKED")))
                .andExpect(jsonPath("$.conditions.length()", is(0)));
    }

    @Test
    void serviceWithoutScopeCannotGetActivityRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseActivity activity = persistActivity(section);

        serviceClient("MS")
                .perform(get("/api/course/course-activities/" + activity.getId() + "/restrictions"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceOnMissingActivityReturns404() throws Exception {
        serviceClient("MS,course.restrictions.read")
                .perform(get("/api/course/course-activities/" + UUID.randomUUID() + "/restrictions"))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceWithScopeCanGetCohortRestrictionsInOneCall() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseActivity activity = persistActivity(section);
        contentRestrictionSetRepository.saveAndFlush(new ContentRestrictionSet(section, PROFESSOR_ID));
        contentRestrictionSetRepository.saveAndFlush(new ContentRestrictionSet(activity, PROFESSOR_ID));

        serviceClient("MS,course.restrictions.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/restrictions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.sections.length()", is(1)))
                .andExpect(jsonPath("$.sections[0].course_section_id", is(section.getId().toString())))
                .andExpect(jsonPath("$.activities.length()", is(1)))
                .andExpect(jsonPath("$.activities[0].course_activity_id",
                        is(activity.getId().toString())));
    }

    @Test
    void serviceWithoutScopeCannotGetCohortRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/restrictions"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceOnMissingCohortRestrictionsReturns404() throws Exception {
        serviceClient("MS,course.restrictions.read")
                .perform(get("/api/course/course-cohorts/" + UUID.randomUUID() + "/restrictions"))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceWithScopeCanGetCohortGroups() throws Exception {
        CourseCohort cohort = persistCohort();
        ar.edu.utn.frc.tup.p4.entities.CohortGroup group = new ar.edu.utn.frc.tup.p4.entities.CohortGroup();
        group.setCourseCohort(cohort);
        group.setName("Comision A");
        group.setActive(true);
        cohortGroupRepository.saveAndFlush(group);

        serviceClient("MS,course.sections.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].name", is("Comision A")));

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)));
    }

    @Test
    void serviceWithCourseGroupsReadScopeCanGetCohortGroups() throws Exception {
        CourseCohort cohort = persistCohort();
        ar.edu.utn.frc.tup.p4.entities.CohortGroup group = new ar.edu.utn.frc.tup.p4.entities.CohortGroup();
        group.setCourseCohort(cohort);
        group.setName("Comision A");
        group.setActive(true);
        cohortGroupRepository.saveAndFlush(group);

        serviceClient("MS,course.groups.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].name", is("Comision A")));

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/groups"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceWithoutScopeCannotGetCohortGroups() throws Exception {
        CourseCohort cohort = persistCohort();

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/groups"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceWithScopeCanGetCohortParticipants() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/participants"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].user_id", is(studentId.toString())));
    }

    @Test
    void serviceWithoutScopeCannotGetCohortParticipants() throws Exception {
        CourseCohort cohort = persistCohort();

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/participants"))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceWithScopeCanGetCohortMembershipForValidatedStudent() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/membership?user_id=" + studentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.cohort_status", is("ACTIVE")))
                .andExpect(jsonPath("$.role", is("STUDENT")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(false)));
    }

    @Test
    void serviceWithScopeCanGetCohortMembershipForAssignedProfessor() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/membership?user_id=" + PROFESSOR_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.cohort_status", is("ACTIVE")))
                .andExpect(jsonPath("$.role", is("PROFESSOR")))
                .andExpect(jsonPath("$.can_read", is(true)))
                .andExpect(jsonPath("$.can_write", is(true)));
    }

    @Test
    void serviceWithScopeCanGetCohortMembershipForNonMember() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID nonMemberId = UUID.randomUUID();

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/membership?user_id=" + nonMemberId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.cohort_status", is("ACTIVE")))
                .andExpect(jsonPath("$.can_read", is(false)))
                .andExpect(jsonPath("$.can_write", is(false)));
    }

    @Test
    void serviceWithoutScopeCannotGetCohortMembership() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID anyUser = UUID.randomUUID();

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/membership?user_id=" + anyUser))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonMemberUserGetsBusinessForbiddenCodeOnOwnMembership() throws Exception {
        CourseCohort cohort = persistCohort();

        personClient(UUID.randomUUID(), "STUDENT")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/membership"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("FORBIDDEN")));
    }

    @Test
    void serviceOnMissingCohortMembershipReturns404() throws Exception {
        UUID anyUser = UUID.randomUUID();

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + UUID.randomUUID() + "/membership?user_id=" + anyUser))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceWithScopeCanGetActiveCohortById() throws Exception {
        CourseCohort cohort = persistCohort();

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.status", is("ACTIVE")));
    }

    @Test
    void serviceWithScopeCanGetDraftCohortById() throws Exception {
        CourseCohort cohort = persistCohort();
        cohort.setStatus(CohortStatus.DRAFT);
        courseCohortRepository.saveAndFlush(cohort);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.status", is("DRAFT")));
    }

    @Test
    void serviceWithScopeCanGetArchivedCohortById() throws Exception {
        CourseCohort cohort = persistCohort();
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.saveAndFlush(cohort);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.status", is("ARCHIVED")));
    }

    @Test
    void serviceWithoutScopeCannotGetCohortById() throws Exception {
        CourseCohort cohort = persistCohort();

        serviceClient("MS")
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceOnDeactivatedCohortByIdReturns404() throws Exception {
        CourseCohort cohort = persistCohort();
        cohort.setActive(false);
        courseCohortRepository.saveAndFlush(cohort);

        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void serviceOnMissingCohortByIdReturns404() throws Exception {
        serviceClient("MS,course.enrollment.read")
                .perform(get("/api/course/course-cohorts/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }
}
