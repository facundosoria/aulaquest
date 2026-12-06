package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Roster membership lookup tests that deliberately run WITHOUT
 * {@code @Transactional}, reproducing the production setup where
 * {@code spring.jpa.open-in-view} is disabled. The endpoint is
 * micro-to-micro only: every request carries a service principal.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class RosterMembershipApiControllerTest {

    private static final String INVITATION_CODE = "ABCDEF1234";

    private static final String LISTED_EMAIL = "usuario146@example.com";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private StudentRosterRepository studentRosterRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "users-service")
                        .header("X-Service-Scopes", "MS,course.enrollment.read"))
                .build();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        enrollmentRepository.deleteAll();
        studentRosterRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseCohort persistCohortWithRosterEntry() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
        CourseCohort cohort = new CourseCohort(
                courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setInvitationCode(INVITATION_CODE);
        CourseCohort saved = courseCohortRepository.save(cohort);
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(saved)
                .studentNumber("12345")
                .institutionalEmail(LISTED_EMAIL)
                .active(true)
                .build());
        return saved;
    }

    private String rosterMembershipPath(String invitationCode, String email) {
        return "/api/course/course-cohorts/roster-membership?invitationCode="
                + invitationCode + "&email=" + email;
    }

    @Test
    void returnsMembershipWhenEmailIsListed() throws Exception {
        CourseCohort cohort = persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, LISTED_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.email").value(LISTED_EMAIL))
                .andExpect(jsonPath("$.member").value(true));
    }

    @Test
    void reportsTheOrganizationOfTheCohortSoUsersCanBindTheInvitation() throws Exception {
        UUID organizationId = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        Institution institution = institutionRepository.save(new Institution("UBA", true));
        CourseBase courseBase = courseBaseRepository.save(new CourseBase(institution, null,
                "Programacion IV", null, null, UUID.randomUUID(), organizationId));
        CourseCohort cohort = new CourseCohort(
                courseBase, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setInvitationCode(INVITATION_CODE);
        CourseCohort saved = courseCohortRepository.save(cohort);
        studentRosterRepository.save(StudentRoster.builder()
                .courseCohort(saved)
                .studentNumber("12345")
                .institutionalEmail(LISTED_EMAIL)
                .active(true)
                .build());

        // Users always scopes the lookup to the organization of the invitation.
        mockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, LISTED_EMAIL))
                        .header("X-Organization-Id", organizationId.toString())
                        .param("organization_id", organizationId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(saved.getId().toString()))
                .andExpect(jsonPath("$.organization_id").value(organizationId.toString()));
    }

    @Test
    void matchesEmailCaseInsensitively() throws Exception {
        CourseCohort cohort = persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, "usuario146@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()))
                .andExpect(jsonPath("$.member").value(true));
    }

    @Test
    void matchesTheInvitationCodeWhateverItsCase() throws Exception {
        CourseCohort cohort = persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath("abcdef1234", LISTED_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.getId().toString()));
    }

    @Test
    void returnsNotFoundWhenInvitationCodeIsUnknown() throws Exception {
        persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath("NOEXISTE00", LISTED_EMAIL)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Roster entry not found"));
    }

    @Test
    void returnsSameNotFoundWhenEmailIsNotListed() throws Exception {
        persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, "usuario147@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Roster entry not found"));
    }

    @Test
    void returnsConflictWhenTheCohortIsNotActiveSoUsersKeepsWaiting() throws Exception {
        CourseCohort cohort = persistCohortWithRosterEntry();
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        mockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, LISTED_EMAIL)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Course Cohort is not ACTIVE"));
    }

    @Test
    void stillReturnsNotFoundForAnInactiveCohortWhenTheCodeIsUnknown() throws Exception {
        CourseCohort cohort = persistCohortWithRosterEntry();
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        mockMvc.perform(get(rosterMembershipPath("NOEXISTE00", LISTED_EMAIL)))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsBlankParameters() throws Exception {
        persistCohortWithRosterEntry();

        mockMvc.perform(get(rosterMembershipPath("", LISTED_EMAIL)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/course/course-cohorts/roster-membership?invitationCode="
                + INVITATION_CODE))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAPersonPrincipal() throws Exception {
        persistCohortWithRosterEntry();
        MockMvc personMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "99999999-9999-9999-9999-999999999999")
                        .header("X-User-Roles", "GESTOR"))
                .build();

        personMockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, LISTED_EMAIL)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAServiceWithoutTheScope() throws Exception {
        persistCohortWithRosterEntry();
        MockMvc unscopedMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "users-service")
                        .header("X-Service-Scopes", "MS"))
                .build();

        unscopedMockMvc.perform(get(rosterMembershipPath(INVITATION_CODE, LISTED_EMAIL)))
                .andExpect(status().isForbidden());
    }
}
