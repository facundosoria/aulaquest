package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStreakSettingsRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Streak settings of a cohort (issue #244) through the security chain: the
 * challenge engine reads them with its service token and organization_id, the
 * members of the cohort read them, and only who may configure it replaces them.
 */
@SpringBootTest
@Transactional
class CourseCohortStreakSettingsControllerTest {

    private static final UUID GESTOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID READ_ONLY_ID = UUID.randomUUID();
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String ENGINE_SCOPES = "MS,course.cohorts.read";

    private static final String SETTINGS = """
            {
              "timezone": "UTC",
              "daily_goal": {"enabled": true, "target_challenges": 4, "bonus_xp": 60, "bonus_coins": 0},
              "daily_streak": {"enabled": true, "day_rule": "DAILY_GOAL", "min_days": 2, "bonus_xp": 0,
                "bonus_coins": 15, "boost_every_days": 7, "boost_step_percent": 3, "boost_max_percent": 21},
              "challenge_streak": {"enabled": false, "min_challenges": 6, "bonus_xp": 8, "bonus_coins": 9,
                "boost_every_challenges": 4, "boost_step_percent": 2, "boost_max_percent": 12}
            }
            """;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private InstitutionRepository institutions;
    @Autowired
    private CourseBaseRepository bases;
    @Autowired
    private CourseCohortRepository cohorts;
    @Autowired
    private CourseCohortProfessorRepository professors;
    @Autowired
    private CourseCohortStreakSettingsRepository settings;
    @Autowired
    private EnrollmentRepository enrollments;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = bases.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = cohorts.saveAndFlush(created);
        professors.save(new CourseCohortProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR));
        professors.save(new CourseCohortProfessor(cohort, READ_ONLY_ID, CohortProfessorRole.PROFESSOR_READ_ONLY));
        professors.save(new CourseCohortProfessor(cohort, GESTOR_ID, CohortProfessorRole.GESTOR));
    }

    private String path() {
        return "/api/course/course-cohorts/" + cohort.getId() + "/streak-settings";
    }

    private MockMvc engine(String scopes) {
        return engine(scopes, null);
    }

    private MockMvc engine(String scopes, UUID organizationId) {
        var request = get("/")
                .header("X-Principal-Type", "service")
                .header("X-Service-Id", "engine-challenge-service")
                .header("X-Service-Scopes", scopes);
        if (organizationId != null) {
            request.header("X-Organization-Id", organizationId.toString());
        }
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(request)
                .build();
    }

    private MockMvc person(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role)
                        .header("X-Organization-Id", TestOrganization.ID.toString()))
                .build();
    }

    private MockHttpServletRequestBuilder save(String body) {
        return put(path()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void theEngineReadsTheDefaultsOfACohortNeverConfigured() throws Exception {
        engine(ENGINE_SCOPES, TestOrganization.ID)
                .perform(get(path()).param("organization_id", TestOrganization.ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timezone", is("America/Argentina/Cordoba")))
                .andExpect(jsonPath("$.daily_goal.enabled", is(false)))
                .andExpect(jsonPath("$.daily_goal.target_challenges", is(3)))
                .andExpect(jsonPath("$.daily_goal.bonus_xp", is(50)))
                .andExpect(jsonPath("$.daily_goal.bonus_coins", is(100)))
                .andExpect(jsonPath("$.daily_streak.day_rule", is("ANY_PASSED")))
                .andExpect(jsonPath("$.daily_streak.min_days", is(3)))
                .andExpect(jsonPath("$.daily_streak.boost_every_days", is(10)))
                .andExpect(jsonPath("$.daily_streak.boost_max_percent", is(30)))
                .andExpect(jsonPath("$.challenge_streak.enabled", is(false)))
                .andExpect(jsonPath("$.challenge_streak.boost_every_challenges", is(5)))
                .andExpect(jsonPath("$.challenge_streak.boost_step_percent", is(1)))
                .andExpect(jsonPath("$.challenge_streak.boost_max_percent", is(20)));
    }

    @Test
    void theEngineReadsWhatTheTeacherSavedWithEitherScope() throws Exception {
        person(PROFESSOR_ID, "PROFESSOR").perform(save(SETTINGS)).andExpect(status().isOk());

        for (String scopes : new String[] {ENGINE_SCOPES, "MS,course.enrollment.read"}) {
            engine(scopes, TestOrganization.ID)
                    .perform(get(path()).param("organization_id", TestOrganization.ID.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.timezone", is("UTC")))
                    .andExpect(jsonPath("$.daily_goal.target_challenges", is(4)))
                    .andExpect(jsonPath("$.daily_streak.day_rule", is("DAILY_GOAL")))
                    .andExpect(jsonPath("$.challenge_streak.boost_max_percent", is(12)));
        }
    }

    @Test
    void theEngineNeedsItsScopeAndTheOrganizationOfTheCohort() throws Exception {
        engine("MS,course.parameters.read", TestOrganization.ID)
                .perform(get(path()).param("organization_id", TestOrganization.ID.toString()))
                .andExpect(status().isForbidden());
        engine(ENGINE_SCOPES).perform(get(path()))
                .andExpect(status().isForbidden());
        engine(ENGINE_SCOPES, OTHER_ORGANIZATION)
                .perform(get(path()).param("organization_id", OTHER_ORGANIZATION.toString()))
                .andExpect(status().isNotFound());
        engine(ENGINE_SCOPES, TestOrganization.ID)
                .perform(get("/api/course/course-cohorts/" + UUID.randomUUID() + "/streak-settings")
                        .param("organization_id", TestOrganization.ID.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aServiceNeverChangesThem() throws Exception {
        engine(ENGINE_SCOPES, TestOrganization.ID)
                .perform(save(SETTINGS).param("organization_id", TestOrganization.ID.toString()))
                .andExpect(status().isForbidden());
        assertThat(settings.findById(cohort.getId())).isEmpty();
    }

    @Test
    void aTeacherWithWriteAccessAndTheGestorReadAndReplaceThem() throws Exception {
        person(PROFESSOR_ID, "PROFESSOR").perform(save(SETTINGS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daily_streak.min_days", is(2)));
        person(GESTOR_ID, "GESTOR").perform(get(path()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daily_goal.bonus_xp", is(60)));

        person(GESTOR_ID, "GESTOR").perform(save(SETTINGS.replace("\"min_days\": 2", "\"min_days\": 5")))
                .andExpect(status().isOk());

        assertThat(settings.findById(cohort.getId()).orElseThrow().getDailyStreakMinDays()).isEqualTo(5);
    }

    @Test
    void aReadOnlyTeacherAndThePlatformAdminReadThemButDoNotReplaceThem() throws Exception {
        person(READ_ONLY_ID, "PROFESSOR").perform(get(path())).andExpect(status().isOk());
        person(READ_ONLY_ID, "PROFESSOR").perform(save(SETTINGS)).andExpect(status().isForbidden());
        person(UUID.randomUUID(), "ADMIN").perform(get(path())).andExpect(status().isOk());
        person(UUID.randomUUID(), "ADMIN").perform(save(SETTINGS)).andExpect(status().isForbidden());
        person(UUID.randomUUID(), "GESTOR").perform(get(path())).andExpect(status().isForbidden());
        person(UUID.randomUUID(), "GESTOR").perform(save(SETTINGS)).andExpect(status().isForbidden());
        assertThat(settings.findById(cohort.getId())).isEmpty();
    }

    @Test
    void anEnrolledStudentReadsThemButDoesNotReplaceThem() throws Exception {
        UUID studentId = UUID.randomUUID();
        enrollments.save(new Enrollment(cohort, studentId, Enrollment.TYPE_INVITATION_CODE,
                EnrollmentStatus.VALIDATED, studentId));

        person(studentId, "STUDENT").perform(get(path())).andExpect(status().isOk());
        person(studentId, "STUDENT").perform(save(SETTINGS)).andExpect(status().isForbidden());
        assertThat(settings.findById(cohort.getId())).isEmpty();
    }

    @Test
    void aStudentOutsideTheCohortCannotReadThem() throws Exception {
        person(UUID.randomUUID(), "STUDENT").perform(get(path())).andExpect(status().isForbidden());
    }

    @Test
    void invalidSettingsAreRejectedFieldByField() throws Exception {
        String invalid = SETTINGS
                .replace("\"timezone\": \"UTC\"", "\"timezone\": \"Mars/Olympus\"")
                .replace("\"target_challenges\": 4", "\"target_challenges\": 0")
                .replace("\"bonus_coins\": 15", "\"bonus_coins\": -1");

        person(PROFESSOR_ID, "PROFESSOR").perform(save(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(
                        "dailyGoal.targetChallenges", "dailyStreak.bonusCoins")));
        assertThat(settings.findById(cohort.getId())).isEmpty();

        person(PROFESSOR_ID, "PROFESSOR")
                .perform(save(SETTINGS.replace("\"timezone\": \"UTC\"", "\"timezone\": \"Mars/Olympus\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.errors[0].field", is("timezone")))
                .andExpect(jsonPath("$.errors[0].code", is("VALIDATION_INVALID_VALUE")));
        assertThat(settings.findById(cohort.getId())).isEmpty();
    }

    @Test
    void aMissingPartOrAnUnknownDayRuleIsRejected() throws Exception {
        person(PROFESSOR_ID, "PROFESSOR")
                .perform(save("{\"timezone\": \"UTC\", \"daily_goal\": {\"enabled\": true}}"))
                .andExpect(status().isBadRequest());
        person(PROFESSOR_ID, "PROFESSOR")
                .perform(save(SETTINGS.replace("DAILY_GOAL", "WEEKLY")))
                .andExpect(status().isBadRequest());
        assertThat(settings.findById(cohort.getId())).isEmpty();
    }

    @Test
    void aFieldOutsideTheContractIsIgnoredAsInTheRestOfTheApi() throws Exception {
        person(PROFESSOR_ID, "PROFESSOR")
                .perform(save(SETTINGS.replace("\"timezone\": \"UTC\",", "\"timezone\": \"UTC\", \"weekly\": 1,")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekly").doesNotExist());
    }

    @Test
    void anArchivedCohortIsReadButNotChanged() throws Exception {
        cohort.setStatus(CohortStatus.ARCHIVED);
        cohorts.saveAndFlush(cohort);

        person(GESTOR_ID, "GESTOR").perform(get(path())).andExpect(status().isOk());
        person(GESTOR_ID, "GESTOR").perform(save(SETTINGS)).andExpect(status().isConflict());
    }
}
