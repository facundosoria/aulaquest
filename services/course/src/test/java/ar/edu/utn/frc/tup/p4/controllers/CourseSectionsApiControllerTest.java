package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CourseSectionsApiControllerTest {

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
    private ContentRestrictionSetRepository contentRestrictionSetRepository;

    @Autowired
    private CourseActivityRepository courseActivityRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void setUp() {
        contentRestrictionSetRepository.deleteAll();
        cohortGroupRepository.deleteAll();
        jdbcTemplate.update("DELETE FROM course_activity");
        courseSectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        courseCohortProfessorRepository.deleteAll();
        courseCohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc client(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private MockMvc professorClient() {
        return client(PROFESSOR_ID, "PROFESSOR");
    }

    private MockMvc anonymousClient() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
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
        // Flush: las actividades se insertan por JDBC y referencian la seccion por FK.
        return courseSectionRepository.saveAndFlush(section);
    }

    private void insertActivity(UUID sectionId, boolean active) {
        jdbcTemplate.update("INSERT INTO course_activity (id, course_section_id, title, activity_type,"
                        + " completion_tracking_mode, order_index, content_version, settings,"
                        + " created_datetime, last_updated_datetime, is_active)"
                        + " VALUES (?, ?, 'Quiz', 'QUIZ', 'AUTO_REQUIREMENTS', 0, 1, JSON '{}',"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?)",
                UUID.randomUUID(), sectionId, active);
    }

    private String sectionsPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/sections";
    }

    private String orderPath(UUID cohortId) {
        return sectionsPath(cohortId) + "/order";
    }

    private String sectionPath(UUID sectionId) {
        return "/api/course/course-sections/" + sectionId;
    }

    private String restrictionPath(UUID sectionId) {
        return sectionPath(sectionId) + "/restrictions";
    }

    private String activityRestrictionPath(UUID activityId) {
        return "/api/course/course-activities/" + activityId + "/restrictions";
    }

    private CourseActivity persistActivity(CourseSection section) {
        CourseActivity activity = new CourseActivity(section, "Quiz", "d", 0, List.of());
        activity.markCreatedBy(PROFESSOR_ID);
        return courseActivityRepository.saveAndFlush(activity);
    }

    private CohortGroup persistGroup(CourseCohort cohort, String name) {
        CohortGroup group = new CohortGroup();
        group.setCourseCohort(cohort);
        group.setName(name);
        group.setActive(true);
        return cohortGroupRepository.save(group);
    }

    private CourseSection editableSection() {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        return persistSection(cohort, 0, true, true);
    }

    private String settingsPath(CourseSection section) {
        return sectionPath(section.getId()) + "/settings";
    }

    private String settingsTag(CourseSection section) {
        return "\"" + section.getRevision() + "\"";
    }

    @Test
    void legacySettingsGetDefaultsWithoutChangingDatabaseOrVisibility() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(get(settingsPath(section)))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"0\""))
                .andExpect(jsonPath("$.schema_version", is(1)))
                .andExpect(jsonPath("$.revision", is(0)))
                .andExpect(jsonPath("$.content.html", is("")))
                .andExpect(jsonPath("$.presentation.display_style", is("CARD")))
                .andExpect(jsonPath("$.presentation.collapsible", is(true)))
                .andExpect(jsonPath("$.navigation.open_mode", is("INLINE")))
                .andExpect(jsonPath("$.student_experience.show_progress", is(true)))
                .andExpect(jsonPath("$.visible").doesNotExist());
        assertEquals(java.util.Map.of("visible", true), section.getSettings());
        professorClient().perform(get(sectionPath(section.getId())))
                .andExpect(jsonPath("$.settings.schema_version", is(1)))
                .andExpect(jsonPath("$.settings.revision", is(0)));
        professorClient().perform(get(sectionsPath(section.getCourseCohort().getId())))
                .andExpect(jsonPath("$.content[0].settings.presentation.icon", is("book")));
    }

    @Test
    void createsSectionWithOptionalSettingsAndPersistsSanitizedHtml() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        professorClient().perform(post(sectionsPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Welcome","settings":{
                                  "content":{"html":"<h2>Hello</h2><script>alert(1)</script>"},
                                  "presentation":{"display_style":"BANNER","accent_color":"#123abc"}}}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.settings.content.html", is("<h2>Hello</h2>")))
                .andExpect(jsonPath("$.settings.presentation.display_style", is("BANNER")))
                .andExpect(jsonPath("$.settings.navigation.open_mode", is("INLINE")))
                .andExpect(jsonPath("$.is_visible", is(false)));
        entityManager.flush();
        entityManager.clear();
        CourseSection persisted = courseSectionRepository.findAll().getFirst();
        assertEquals(1, persisted.getSettings().get("schemaVersion"));
        assertEquals("<h2>Hello</h2>",
                ((java.util.Map<?, ?>) persisted.getSettings().get("content")).get("html"));
        assertFalse(persisted.getSettings().containsKey("revision"));
    }

    @Test
    void acceptsThePaintedDisplayStyle() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"presentation\":{\"display_style\":\"PAINTED\",\"accent_color\":\"#123abc\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presentation.display_style", is("PAINTED")));
        professorClient().perform(put(settingsPath(section)).header("If-Match", "\"1\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"presentation\":{\"display_style\":\"NOT_A_STYLE\"}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void partialUpdatePreservesOtherFieldsAndPutResetsOmissions() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content":{"html":"<p>Keep me</p>"},
                                 "presentation":{"display_style":"BANNER","icon":"calendar"},
                                 "navigation":{"open_mode":"SEPARATE_PAGE"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""));
        professorClient().perform(patch(settingsPath(section)).header("If-Match", "\"1\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"presentation\":{\"accent_color\":\"#ff0000\",\"show_description\":false}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision", is(2)))
                .andExpect(jsonPath("$.presentation.display_style", is("BANNER")))
                .andExpect(jsonPath("$.presentation.icon", is("calendar")))
                .andExpect(jsonPath("$.presentation.show_description", is(false)))
                .andExpect(jsonPath("$.content.html", is("<p>Keep me</p>")))
                .andExpect(jsonPath("$.navigation.open_mode", is("SEPARATE_PAGE")));
        entityManager.clear();
        CourseSection stored = courseSectionRepository.findById(section.getId()).orElseThrow();
        assertTrue(stored.isVisible());
        assertEquals(2, stored.getRevision());
        assertEquals(PROFESSOR_ID, stored.getLastUpdatedUser());
        professorClient().perform(put(settingsPath(section)).header("If-Match", "\"2\"")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.html", is("")))
                .andExpect(jsonPath("$.presentation.display_style", is("CARD")))
                .andExpect(jsonPath("$.navigation.open_mode", is("INLINE")))
                .andExpect(header().string("ETag", "\"3\""));
    }

    @Test
    void rejectsStaleMissingAndMalformedPreconditionsWithoutOverwriting() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is(428));
        professorClient().perform(put(settingsPath(section)).header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        professorClient().perform(put(settingsPath(section)).header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"presentation\":{\"icon\":\"star\"}}"))
                .andExpect(status().isOk());
        professorClient().perform(patch(settingsPath(section)).header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"presentation\":{\"icon\":\"book\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("reload")));
        professorClient().perform(get(settingsPath(section)))
                .andExpect(jsonPath("$.presentation.icon", is("star")))
                .andExpect(jsonPath("$.revision", is(1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"schema_version\":2}",
            "{\"content\":{\"format\":\"UNKNOWN\"}}",
            "{\"content\":{\"html\":\"<img src='data:image/png;base64,AAAA'>\"}}",
            "{\"presentation\":{\"accent_color\":\"red\"}}",
            "{\"presentation\":{\"icon\":\"<svg>\"}}",
            "{\"presentation\":{\"display_style\":\"OTHER\"}}",
            "{\"presentation\":{\"collapsible\":false,\"collapsed_by_default\":true}}",
            "{\"navigation\":{\"open_mode\":\"WINDOW\"}}",
            "{\"restrictions\":{}}",
            "{\"resources\":[{}]}",
            "{\"visible\":true}",
            "{\"revision\":0}",
            "{\"content\":{\"files\":[]}}",
            "{\"navigation\":{\"course_cohort_id\":\"anything\"}}",
            "{\"student_experience\":{\"permissions\":[]}}"
    })
    void rejectsInvalidOrOutOfScopeSettingsAtomically(String body) throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", notNullValue()));
        assertEquals(0, section.getRevision());
        assertEquals(java.util.Map.of("visible", true), section.getSettings());
    }

    @Test
    void acceptsMarkdownSectionSettings() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":{\"format\":\"MARKDOWN\",\"html\":\"# Title\\n* Item\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.format", is("MARKDOWN")))
                .andExpect(jsonPath("$.content.html", is("# Title\n* Item")));
    }

    @Test
    void restrictionsAndSettingsRemainIndependentInBothDirections() throws Exception {
        CourseSection section = editableSection();
        String restrictions = """
                {"operator":"ALL","on_unmet":"HIDDEN",
                 "conditions":[{"type":"DATE","from":"2026-01-01T00:00:00Z"}]}
                """;
        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(restrictions))
                .andExpect(status().isOk());
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"presentation\":{\"icon\":\"star\"}}"))
                .andExpect(status().isOk());
        professorClient().perform(get(restrictionPath(section.getId())))
                .andExpect(jsonPath("$.on_unmet", is("HIDDEN")))
                .andExpect(jsonPath("$.conditions.length()", is(1)));
        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operator\":\"ANY\",\"on_unmet\":\"LOCKED\",\"conditions\":[]}"))
                .andExpect(status().isOk());
        professorClient().perform(get(settingsPath(section)))
                .andExpect(jsonPath("$.presentation.icon", is("star")))
                .andExpect(jsonPath("$.revision", is(1)));
    }

    @Test
    void settingsReadAndWriteHonorExistingCohortMembershipAndVisibility() throws Exception {
        CourseSection section = editableSection();
        UUID student = UUID.randomUUID();
        enroll(section.getCourseCohort(), student);
        client(student, "STUDENT").perform(get(settingsPath(section))).andExpect(status().isOk());
        client(student, "STUDENT").perform(patch(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        // legacyRoles lets STUDENT through for student TAs; the cohort write check is what stops this student.
        client(student, "STUDENT").perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        client(student, "STUDENT").perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operator\":\"ANY\",\"on_unmet\":\"LOCKED\",\"conditions\":[]}"))
                .andExpect(status().isForbidden());
        section.setVisible(false);
        courseSectionRepository.saveAndFlush(section);
        client(student, "STUDENT").perform(get(settingsPath(section))).andExpect(status().isNotFound());
        UUID readOnly = UUID.randomUUID();
        assignProfessor(section.getCourseCohort(), readOnly, CohortProfessorRole.PROFESSOR_READ_ONLY);
        client(readOnly, "PROFESSOR").perform(get(settingsPath(section))).andExpect(status().isOk());
        client(readOnly, "PROFESSOR").perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        client(UUID.randomUUID(), "PROFESSOR").perform(get(settingsPath(section))).andExpect(status().isForbidden());
        anonymousClient().perform(get(settingsPath(section))).andExpect(status().isUnauthorized());
        section.setActive(false);
        courseSectionRepository.saveAndFlush(section);
        professorClient().perform(get(settingsPath(section))).andExpect(status().isNotFound());
    }

    @Test
    void existingSectionUpdateRetainsEditorialSettings() throws Exception {
        CourseSection section = editableSection();
        professorClient().perform(put(settingsPath(section)).header("If-Match", settingsTag(section))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"presentation\":{\"icon\":\"star\"}}"))
                .andExpect(status().isOk());
        professorClient().perform(put(sectionPath(section.getId())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Updated\",\"is_visible\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.presentation.icon", is("star")))
                .andExpect(jsonPath("$.is_visible", is(false)));
    }

    // ---- CA1 / BDD 1 ----
    @Test
    void createsAHiddenSectionAtTheEndAndReturns201() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);

        professorClient().perform(post(sectionsPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Unidad 1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", notNullValue()))
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.title", is("Unidad 1")))
                .andExpect(jsonPath("$.order_index", is(0)))
                .andExpect(jsonPath("$.is_visible", is(false)))
                .andExpect(jsonPath("$.is_active", is(true)));

        List<CourseSection> stored = courseSectionRepository.findAll();
        assertEquals(1, stored.size());
        assertEquals(PROFESSOR_ID, stored.get(0).getCreatedUser());
        assertFalse(stored.get(0).isVisible());
    }

    // ---- CA2: teacher listing shows hidden, excludes inactive ----
    @Test
    void teacherListingShowsHiddenSectionsAndExcludesInactive() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        persistSection(cohort, 0, true, true);
        persistSection(cohort, 1, false, true);
        persistSection(cohort, 2, true, false);

        professorClient().perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.content.length()", is(2)));
    }

    // ---- CA2 / CA5: student view omits hidden and inactive ----
    @Test
    void studentListingOmitsHiddenAndInactiveSections() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        persistSection(cohort, 0, true, true);
        persistSection(cohort, 1, false, true);
        persistSection(cohort, 2, true, false);

        client(studentId, "STUDENT").perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.content[0].is_visible", is(true)));
    }

    @Test
    void teacherCanGetAHiddenSectionButStudentCannot() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        CourseSection hidden = persistSection(cohort, 0, false, true);

        professorClient().perform(get(sectionPath(hidden.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_visible", is(false)));

        client(studentId, "STUDENT").perform(get(sectionPath(hidden.getId())))
                .andExpect(status().isNotFound());
    }

    // ---- CA3: update persists ----
    @Test
    void updatePersistsTitleDescriptionAndVisibility() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, false, true);

        professorClient().perform(put(sectionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Editada\", \"description\": \"nueva\", \"is_visible\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Editada")))
                .andExpect(jsonPath("$.is_visible", is(true)));

        CourseSection stored = courseSectionRepository.findById(section.getId()).orElseThrow();
        assertEquals("Editada", stored.getTitle());
        assertTrue(stored.isVisible());
        assertEquals(PROFESSOR_ID, stored.getLastUpdatedUser());
    }

    // ---- CA3: invalid payload returns 400 without partial changes ----
    @Test
    void updateWithBlankTitleReturns400AndKeepsOriginal() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);

        professorClient().perform(put(sectionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"   \"}"))
                .andExpect(status().isBadRequest());

        assertEquals("Section 0", courseSectionRepository.findById(section.getId()).orElseThrow().getTitle());
    }

    // ---- CA6 / BDD 3: logical delete preserves activities and history ----
    @Test
    void deleteAppliesLogicalDeleteAndPreservesActivities() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);
        insertActivity(section.getId(), true);
        insertActivity(section.getId(), true);
        insertActivity(section.getId(), false);

        // El detalle informa la cantidad de actividades activas para la confirmacion.
        professorClient().perform(get(sectionPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active_activity_count", is(2)));

        professorClient().perform(delete(sectionPath(section.getId())))
                .andExpect(status().isNoContent());

        assertTrue(courseSectionRepository.findByIdAndActiveTrue(section.getId()).isEmpty());
        assertFalse(courseSectionRepository.findById(section.getId()).orElseThrow().isActive());
        Integer activities = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_activity WHERE course_section_id = ?", Integer.class, section.getId());
        assertEquals(3, activities);
    }

    // ---- CA4: reorder persists a stable order ----
    @Test
    void reorderPersistsTheNewStableOrder() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection a = persistSection(cohort, 0, true, true);
        CourseSection b = persistSection(cohort, 1, true, true);
        CourseSection c = persistSection(cohort, 2, true, true);

        professorClient().perform(put(orderPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ordered_section_ids\": [\"" + c.getId() + "\", \""
                                + a.getId() + "\", \"" + b.getId() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id", is(c.getId().toString())))
                .andExpect(jsonPath("$.content[1].id", is(a.getId().toString())))
                .andExpect(jsonPath("$.content[2].id", is(b.getId().toString())));

        assertEquals(0, courseSectionRepository.findById(c.getId()).orElseThrow().getOrderIndex());
        assertEquals(1, courseSectionRepository.findById(a.getId()).orElseThrow().getOrderIndex());
        assertEquals(2, courseSectionRepository.findById(b.getId()).orElseThrow().getOrderIndex());
    }

    // ---- CA4 / BDD 2: foreign section rejected, previous order intact ----
    @Test
    void reorderWithAForeignSectionIsRejectedAndKeepsOrder() throws Exception {
        CourseCohort cohortOne = persistCohort();
        assignProfessor(cohortOne, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection a = persistSection(cohortOne, 0, true, true);
        CourseSection b = persistSection(cohortOne, 1, true, true);
        CourseCohort cohortTwo = persistCohort();
        CourseSection foreign = persistSection(cohortTwo, 0, true, true);

        professorClient().perform(put(orderPath(cohortOne.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ordered_section_ids\": [\"" + a.getId() + "\", \""
                                + foreign.getId() + "\"]}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, courseSectionRepository.findById(a.getId()).orElseThrow().getOrderIndex());
        assertEquals(1, courseSectionRepository.findById(b.getId()).orElseThrow().getOrderIndex());
    }

    // ---- CA7: 401 unauthenticated ----
    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        CourseCohort cohort = persistCohort();
        anonymousClient().perform(get(sectionsPath(cohort.getId())))
                .andExpect(status().isUnauthorized());
    }

    // ---- CA7 / BDD 4: read-only professor can read but not write ----
    @Test
    void readOnlyProfessorCanReadButCannotWrite() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR_READ_ONLY);
        CourseSection section = persistSection(cohort, 0, true, true);

        professorClient().perform(get(sectionPath(section.getId())))
                .andExpect(status().isOk());

        professorClient().perform(put(sectionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Intento\"}"))
                .andExpect(status().isForbidden());

        assertEquals("Section 0", courseSectionRepository.findById(section.getId()).orElseThrow().getTitle());
    }

    // ---- CA7: student cannot write (method security) ----
    @Test
    void studentCannotCreateSections() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);

        client(studentId, "STUDENT").perform(post(sectionsPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Unidad\"}"))
                .andExpect(status().isForbidden());

        assertEquals(0, courseSectionRepository.count());
    }

    // ---- CA7: 404 for a missing section ----
    @Test
    void getMissingSectionReturns404() throws Exception {
        professorClient().perform(get(sectionPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void createOnMissingCohortReturns404() throws Exception {
        professorClient().perform(post(sectionsPath(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Unidad\"}"))
                .andExpect(status().isNotFound());
    }

    // ---- GESTOR bypass ----
    @Test
    void managerCannotCreateWithoutBeingAssignedToTheCohort() throws Exception {
        CourseCohort cohort = persistCohort();
        UUID managerId = UUID.randomUUID();

        client(managerId, "GESTOR").perform(post(sectionsPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Unidad\", \"is_visible\": true}"))
                .andExpect(status().isForbidden());

        assignProfessor(cohort, managerId, CohortProfessorRole.GESTOR);

        client(managerId, "GESTOR").perform(post(sectionsPath(cohort.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Unidad\", \"is_visible\": true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.is_visible", is(true)));

        assertEquals(1, courseSectionRepository.count());
    }

    @Test
    void readOnlyProfessorGetsTheMoodleStyleUnrestrictedDefault() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR_READ_ONLY);
        CourseSection section = persistSection(cohort, 0, true, true);

        professorClient().perform(get(restrictionPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ALL")))
                .andExpect(jsonPath("$.on_unmet", is("LOCKED")))
                .andExpect(jsonPath("$.conditions.length()", is(0)));
    }

    @Test
    void savesAndReopensDateAndGroupRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);
        CohortGroup group = persistGroup(cohort, "2W2");
        String body = """
                {
                  "operator": "ALL",
                  "on_unmet": "HIDDEN",
                  "conditions": [
                    {"type": "DATE", "from": "2026-10-01T09:00:00-03:00",
                     "until": "2026-10-08T18:00:00-03:00"},
                    {"type": "GROUP", "cohort_group_id": "%s"}
                  ]
                }
                """.formatted(group.getId());

        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ALL")))
                .andExpect(jsonPath("$.on_unmet", is("HIDDEN")))
                .andExpect(jsonPath("$.conditions.length()", is(2)));

        professorClient().perform(get(restrictionPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditions[0].type", is("DATE")))
                .andExpect(jsonPath("$.conditions[1].cohort_group_id",
                        is(group.getId().toString())));

        ContentRestrictionSet stored = contentRestrictionSetRepository
                .findByCourseSectionIdAndActiveTrue(section.getId()).orElseThrow();
        assertEquals(2, stored.getActiveConditions().size());
        assertEquals(PROFESSOR_ID, stored.getLastUpdatedUser());
    }

    @Test
    void savesAndReopensASectionCompletionPrerequisite() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection required = persistSection(cohort, 0, true, true);
        CourseSection target = persistSection(cohort, 1, true, true);
        String body = """
                {"operator":"ALL","on_unmet":"LOCKED","conditions":[
                  {"type":"SECTION_COMPLETED","required_section_id":"%s"}
                ]}
                """.formatted(required.getId());

        professorClient().perform(put(restrictionPath(target.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditions[0].type", is("SECTION_COMPLETED")))
                .andExpect(jsonPath("$.conditions[0].required_section_id",
                        is(required.getId().toString())));

        professorClient().perform(get(restrictionPath(target.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conditions[0].required_section_id",
                        is(required.getId().toString())));
    }

    @Test
    void studentListingExposesSafeCompletionMetadataAndRefreshesAfterCompletion() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        CourseSection required = persistSection(cohort, 0, true, true);
        CourseSection dependent = persistSection(cohort, 1, true, true);
        String body = """
                {"operator":"ALL","on_unmet":"LOCKED","conditions":[
                  {"type":"SECTION_COMPLETED","required_section_id":"%s"}
                ]}
                """.formatted(required.getId());
        professorClient().perform(put(restrictionPath(dependent.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        MockMvc student = client(studentId, "STUDENT");
        student.perform(get(sectionsPath(cohort.getId())).param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].is_completion_prerequisite", is(true)))
                .andExpect(jsonPath("$.content[0].is_completed", is(false)))
                .andExpect(jsonPath("$.content[1].access_state", is("LOCKED")))
                .andExpect(jsonPath("$.content[1].blocked_by[0].section_id",
                        is(required.getId().toString())))
                .andExpect(jsonPath("$.content[1].blocked_by[0].title", is(required.getTitle())));

        student.perform(put(sectionPath(required.getId()) + "/completion"))
                .andExpect(status().isOk());
        student.perform(get(sectionsPath(cohort.getId())).param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].is_completion_prerequisite", is(true)))
                .andExpect(jsonPath("$.content[0].is_completed", is(true)))
                .andExpect(jsonPath("$.content[1].access_state", is("AVAILABLE")))
                .andExpect(jsonPath("$.content[1].blocked_by.length()", is(0)));

        student.perform(delete(sectionPath(required.getId()) + "/completion"))
                .andExpect(status().isNoContent());
        student.perform(get(sectionsPath(cohort.getId())).param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[1].access_state", is("LOCKED")));
        student.perform(get(restrictionPath(dependent.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsSelfAndForeignSectionPrerequisites() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection target = persistSection(cohort, 0, true, true);
        CourseSection foreign = persistSection(persistCohort(), 0, true, true);

        for (UUID invalidId : List.of(target.getId(), foreign.getId())) {
            String body = """
                    {"operator":"ALL","on_unmet":"LOCKED","conditions":[
                      {"type":"SECTION_COMPLETED","required_section_id":"%s"}
                    ]}
                    """.formatted(invalidId);
            professorClient().perform(put(restrictionPath(target.getId()))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void invalidDateDoesNotReplaceThePreviousConfiguration() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);
        String valid = """
                {"operator":"ANY","on_unmet":"LOCKED","conditions":[
                  {"type":"DATE","from":"2026-10-01T09:00:00-03:00"}
                ]}
                """;
        String invalid = """
                {"operator":"ALL","on_unmet":"HIDDEN","conditions":[
                  {"type":"DATE","from":"2026-10-08T18:00:00-03:00",
                   "until":"2026-10-01T09:00:00-03:00"}
                ]}
                """;

        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isOk());
        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest());

        professorClient().perform(get(restrictionPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ANY")))
                .andExpect(jsonPath("$.on_unmet", is("LOCKED")))
                .andExpect(jsonPath("$.conditions.length()", is(1)));
    }

    @Test
    void rejectsAGroupFromAnotherCohortAndReadOnlyWrites() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR_READ_ONLY);
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseCohort otherCohort = persistCohort();
        CohortGroup foreignGroup = persistGroup(otherCohort, "Foreign");
        String body = """
                {"operator":"ALL","on_unmet":"LOCKED","conditions":[
                  {"type":"GROUP","cohort_group_id":"%s"}
                ]}
                """.formatted(foreignGroup.getId());

        professorClient().perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        UUID gestorId = UUID.randomUUID();
        assignProfessor(cohort, gestorId, CohortProfessorRole.GESTOR);
        client(gestorId, "GESTOR").perform(put(restrictionPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertTrue(contentRestrictionSetRepository
                .findByCourseSectionIdAndActiveTrue(section.getId()).isEmpty());
    }

    // ---- Bug 7: method-level access rule on the activity restriction write ----
    @Test
    void studentCannotReplaceActivityRestrictionsEvenWhenTheActivityIsMissing()
            throws Exception {
        CourseCohort cohort = persistCohort();
        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseActivity activity = persistActivity(section);
        String body = "{\"operator\":\"ALL\",\"on_unmet\":\"LOCKED\",\"conditions\":[]}";
        MockMvc student = client(studentId, "STUDENT");

        student.perform(put(activityRestrictionPath(activity.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        // Without the method-level rule a missing id reached the service and
        // answered 404, letting a student probe activity existence.
        student.perform(put(activityRestrictionPath(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        assertTrue(contentRestrictionSetRepository
                .findByCourseActivityIdAndActiveTrue(activity.getId()).isEmpty());
    }

    @Test
    void cohortProfessorReplacesActivityRestrictions() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);
        CourseActivity activity = persistActivity(section);

        professorClient().perform(put(activityRestrictionPath(activity.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operator\":\"ANY\",\"on_unmet\":\"HIDDEN\",\"conditions\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operator", is("ANY")))
                .andExpect(jsonPath("$.conditions.length()", is(0)));

        ContentRestrictionSet stored = contentRestrictionSetRepository
                .findByCourseActivityIdAndActiveTrue(activity.getId()).orElseThrow();
        assertEquals(RestrictionOperator.ANY, stored.getOperator());
    }

    @Test
    void cohortRestrictionsCanBeRetrievedByProfessorAndRejectedForStudent() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection section = persistSection(cohort, 0, true, true);
        contentRestrictionSetRepository.saveAndFlush(new ContentRestrictionSet(section, PROFESSOR_ID));

        professorClient().perform(get("/api/course/course-cohorts/" + cohort.getId() + "/restrictions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.sections.length()", is(1)))
                .andExpect(jsonPath("$.sections[0].course_section_id", is(section.getId().toString())));

        UUID studentId = UUID.randomUUID();
        enroll(cohort, studentId);
        client(studentId, "STUDENT")
                .perform(get("/api/course/course-cohorts/" + cohort.getId() + "/restrictions"))
                .andExpect(status().isForbidden());
    }
}
