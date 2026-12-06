package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The service-to-service batch read of activities and materials runs over HTTP
 * and the H2 database with the object storage mocked. Every request carries a
 * service principal; the signed URL is only issued for published material.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class CohortMaterialBatchApiControllerTest {

    /** Author of the seeded rows. */
    private static final UUID AUTHOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    /** Mime type of the seeded file. */
    private static final String PDF = "application/pdf";

    /** Original name of the seeded file. */
    private static final String FILE_NAME = "informe.pdf";

    /** Application context. */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /** Cohorts. */
    @Autowired
    private CourseCohortRepository cohortRepository;

    /** Sections. */
    @Autowired
    private CourseSectionRepository sectionRepository;

    /** Files. */
    @Autowired
    private CourseContentRepository fileRepository;

    /** Activities. */
    @Autowired
    private CourseActivityRepository activityRepository;

    /** Course bases. */
    @Autowired
    private CourseBaseRepository baseRepository;

    /** Institutions. */
    @Autowired
    private InstitutionRepository institutionRepository;

    /** The storage is replaced: no network in this test. */
    @MockitoBean
    private ObjectStorageService storage;

    @BeforeEach
    void setUp() {
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        activityRepository.deleteAll();
        fileRepository.deleteAll();
        sectionRepository.deleteAll();
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc clientWithScope(String scopes) {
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

    private String path(UUID cohortId, UUID... sectionIds) {
        StringBuilder path = new StringBuilder("/api/course/course-cohorts/")
                .append(cohortId).append("/activities?");
        for (int index = 0; index < sectionIds.length; index++) {
            if (index > 0) {
                path.append('&');
            }
            path.append("sectionIds=").append(sectionIds[index]);
        }
        return path.toString();
    }

    @Test
    void returnsPublishedMaterialWithASignedUrlForTheBatch() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, true);
        CourseActivity quiz = persistActivity(section, "Quiz", true, true, 0);
        CourseContent file = persistFile(section, true);
        when(storage.presignDownload(eq(file.getObjectKey()), eq(FILE_NAME), eq(false), any(Duration.class)))
                .thenReturn("https://s3.example.com/read");

        clientWithScope("MS,course.activities.read")
                .perform(get(path(cohort.getId(), section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is(quiz.getId().toString())))
                .andExpect(jsonPath("$[0].type", is("QUIZ")))
                .andExpect(jsonPath("$[0].publication_status", is("PUBLISHED")))
                .andExpect(jsonPath("$[0].access_url", nullValue()))
                .andExpect(jsonPath("$[1].id", is(file.getId().toString())))
                .andExpect(jsonPath("$[1].type", is("FILE")))
                .andExpect(jsonPath("$[1].publication_status", is("PUBLISHED")))
                .andExpect(jsonPath("$[1].access_url", is("https://s3.example.com/read")))
                .andExpect(jsonPath("$[1].access_url_expires_at", notNullValue()));

        verify(storage).presignDownload(eq(file.getObjectKey()), eq(FILE_NAME), eq(false), any(Duration.class));
    }

    @Test
    void reportsDraftsAndGivenDeBajaMaterialAsUnavailableWithoutUrl() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, true);
        persistActivity(section, "Draft quiz", false, true, 0);
        persistActivity(section, "Retired quiz", true, false, 1);
        persistFile(section, false);

        clientWithScope("MS,course.activities.read")
                .perform(get(path(cohort.getId(), section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].publication_status", is("DRAFT")))
                .andExpect(jsonPath("$[0].access_url", nullValue()))
                .andExpect(jsonPath("$[1].publication_status", is("NOT_AVAILABLE")))
                .andExpect(jsonPath("$[1].access_url", nullValue()))
                .andExpect(jsonPath("$[2].publication_status", is("DRAFT")))
                .andExpect(jsonPath("$[2].access_url", nullValue()));
    }

    @Test
    void returnsOnlyTheRequestedSectionsOfTheCohort() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection first = persistSection(cohort, true, 0);
        CourseSection second = persistSection(cohort, true, 1);
        CourseSection notRequested = persistSection(cohort, true, 2);
        persistActivity(first, "First quiz", true, true, 0);
        persistActivity(second, "Second quiz", true, true, 0);
        persistActivity(notRequested, "Not requested quiz", true, true, 0);

        clientWithScope("MS,course.activities.read")
                .perform(get(path(cohort.getId(), first.getId(), second.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].title", is("First quiz")))
                .andExpect(jsonPath("$[1].title", is("Second quiz")));
    }

    @Test
    void rejectsAServiceWithoutTheScope() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, true);

        clientWithScope("MS")
                .perform(get(path(cohort.getId(), section.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAPersonPrincipal() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, true);
        MockMvc person = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", AUTHOR_ID.toString())
                        .header("X-User-Roles", "GESTOR"))
                .build();

        person.perform(get(path(cohort.getId(), section.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseSection section = persistSection(cohort, true);

        MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build()
                .perform(get(path(cohort.getId(), section.getId())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsNotFoundForAnUnknownCohort() throws Exception {
        clientWithScope("MS,course.activities.read")
                .perform(get(path(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsNotFoundForASectionOfAnotherCohort() throws Exception {
        CourseCohort cohort = persistCohort();
        CourseCohort otherCohort = persistCohort();
        CourseSection foreign = persistSection(otherCohort, true);

        clientWithScope("MS,course.activities.read")
                .perform(get(path(cohort.getId(), foreign.getId())))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsABatchWithoutSections() throws Exception {
        CourseCohort cohort = persistCohort();

        clientWithScope("MS,course.activities.read")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/activities"))
                .andExpect(status().isBadRequest());
    }

    private CourseCohort persistCohort() {
        Institution institution = institutionRepository.save(
                new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        return cohortRepository.save(cohort);
    }

    private CourseSection persistSection(CourseCohort cohort, boolean visible) {
        return persistSection(cohort, visible, 0);
    }

    private CourseSection persistSection(CourseCohort cohort, boolean visible, int order) {
        CourseSection section = new CourseSection(cohort, "Section " + order, "d", order);
        section.markCreatedBy(AUTHOR_ID);
        section.setVisible(visible);
        return sectionRepository.saveAndFlush(section);
    }

    private CourseContent persistFile(CourseSection section, boolean ready) {
        CourseContent file = CourseContent.pendingFile(section.getCourseCohort(), section, FILE_NAME,
                new StoredFileInfo("cohorts/" + section.getCourseCohort().getId() + "/" + UUID.randomUUID()
                        + ".pdf", FILE_NAME, PDF, 1000), AUTHOR_ID);
        if (ready) {
            file.markReady(AUTHOR_ID);
        }
        return fileRepository.saveAndFlush(file);
    }

    private CourseActivity persistActivity(CourseSection section, String title,
                                           boolean visible, boolean active, int order) {
        CourseActivity activity = new CourseActivity();
        activity.setCourseSection(section);
        activity.setTitle(title);
        activity.setActivityType(ActivityType.QUIZ);
        activity.setCompletionTrackingMode(CourseActivity.AUTO_COMPLETION_MODE);
        activity.setOrderIndex(order);
        activity.setContentVersion(CourseActivity.INITIAL_CONTENT_VERSION);
        Map<String, Object> settings = new HashMap<>();
        settings.put(CourseActivity.VISIBLE_SETTING_KEY, visible);
        activity.setSettings(settings);
        activity.setActive(active);
        return activityRepository.saveAndFlush(activity);
    }
}
