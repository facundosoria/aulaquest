package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CompletionStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentActivityCompletion;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentActivityCompletionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end (HTTP to database) scenarios of PBI #2198: fixed-score quiz.
 */
@SpringBootTest
@Transactional
class CourseActivitiesApiControllerTest {

    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StudentActivityCompletionRepository completionRepository;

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

    private CourseCohort cohort;

    private CourseSection section;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort newCohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        newCohort.setStatus(CohortStatus.ACTIVE);
        cohort = courseCohortRepository.save(newCohort);
        assignProfessor(PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        CourseSection newSection = new CourseSection(cohort, "Unidad 1", null, 0);
        newSection.setVisible(true);
        section = courseSectionRepository.save(newSection);
    }

    // ------------------------------------------------------------------ helpers

    private MockMvc client(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private MockMvc professor() {
        return client(PROFESSOR_ID, "PROFESSOR");
    }

    private void assignProfessor(UUID professorId, CohortProfessorRole role) {
        courseCohortProfessorRepository.save(CourseCohortProfessor.builder()
                .courseCohort(cohort).professorId(professorId).role(role).active(true).build());
    }

    private UUID enrolledStudent() {
        UUID studentId = UUID.randomUUID();
        enrollmentRepository.save(new Enrollment(cohort, studentId, "ROSTER_MATCH",
                EnrollmentStatus.VALIDATED, studentId));
        return studentId;
    }

    private MockMvc student(UUID studentId) {
        return client(studentId, "STUDENT");
    }

    private MockMvc service() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "roadmap")
                        .header("X-Service-Scopes", "MS,course.activities.read"))
                .build();
    }

    private static String activitiesPath(UUID sectionId) {
        return "/api/course/course-sections/" + sectionId + "/activities";
    }

    private static String activityPath(UUID activityId) {
        return "/api/course/course-activities/" + activityId;
    }

    private Map<String, Object> question(String text, int correctIndex, int optionCount) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (int i = 0; i < optionCount; i++) {
            Map<String, Object> option = new LinkedHashMap<>();
            option.put("text", text + " opcion " + i);
            option.put("is_correct", i == correctIndex);
            options.add(option);
        }
        Map<String, Object> question = new LinkedHashMap<>();
        question.put("text", text);
        question.put("options", options);
        return question;
    }

    private List<Map<String, Object>> questions(int count) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(question("Pregunta " + i, i % 3, 3));
        }
        return list;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createQuiz(int questionCount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "Quiz Unidad 1");
        body.put("description", "Repaso");
        body.put("questions", questions(questionCount));
        return read(professor().perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private void publish(UUID activityId) throws Exception {
        professor().perform(put(activityPath(activityId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "Quiz Unidad 1", "is_visible", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_visible", is(true)));
    }

    private JsonNode createPublishedQuiz(int questionCount) throws Exception {
        JsonNode created = createQuiz(questionCount);
        publish(UUID.fromString(created.get("id").asText()));
        return created;
    }



    // -------------------------------------------- Scenario 1: create and publish

    @Test
    void professorCreatesAHiddenQuizAtTheEndAndPublishesItWithoutExposingKeysToStudents() throws Exception {
        JsonNode first = createQuiz(3);
        JsonNode second = createQuiz(2);

        assertEquals("QUIZ", first.get("activity_type").asText());
        assertFalse(first.get("is_visible").asBoolean(), "a new quiz must be hidden by default");
        assertEquals(0, first.get("order_index").asInt());
        assertEquals(1, second.get("order_index").asInt(), "a new quiz must be appended at the end");
        assertEquals(3, first.get("total_points").asInt());
        assertEquals(1, first.get("quiz_version").asInt());

        UUID studentId = enrolledStudent();
        UUID firstId = UUID.fromString(first.get("id").asText());

        // Oculta: el alumno no la lista ni puede verla.
        student(studentId).perform(get(activitiesPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.total_pages", is(0)));

        publish(firstId);

        student(studentId).perform(get(activitiesPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id", is(firstId.toString())))
                .andExpect(jsonPath("$.content[0].completed_by_me", is(false)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.total_pages", is(1)))
                .andExpect(content().string(not(containsString("is_correct"))));
    }

    @Test
    void professorListsHiddenActivitiesAndSeesTheKeys() throws Exception {
        JsonNode created = createQuiz(2);

        professor().perform(get(activitiesPath(section.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].is_visible", is(false)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(1)))
                .andExpect(jsonPath("$.total_pages", is(1)));

        professor().perform(get(activityPath(UUID.fromString(created.get("id").asText()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.questions[0].options[0].is_correct", is(true)))
                .andExpect(jsonPath("$.questions_locked", is(false)))
                .andExpect(jsonPath("$.submission_count", is(0)));
    }

    @Test
    void professorListsActivitiesWithPagination() throws Exception {
        createQuiz(1);
        createQuiz(2);
        createQuiz(3);

        professor().perform(get(activitiesPath(section.getId()))
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)));

        professor().perform(get(activitiesPath(section.getId()))
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page", is(1)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)));
    }

    @Test
    void readOnlyProfessorCanReadButCannotCreate() throws Exception {
        UUID readOnly = UUID.randomUUID();
        assignProfessor(readOnly, CohortProfessorRole.PROFESSOR_READ_ONLY);
        JsonNode created = createQuiz(1);

        client(readOnly, "PROFESSOR").perform(get(activityPath(UUID.fromString(created.get("id").asText()))))
                .andExpect(status().isOk());
        client(readOnly, "PROFESSOR").perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "x", "questions", questions(1)))))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentCannotUseTheStaffViewNorManageActivities() throws Exception {
        JsonNode created = createPublishedQuiz(1);
        UUID activityId = UUID.fromString(created.get("id").asText());
        UUID studentId = enrolledStudent();

        student(studentId).perform(get(activityPath(activityId)))
                .andExpect(status().isForbidden());
        student(studentId).perform(patch(activityPath(activityId) + "/deactivate"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousRequestsAreRejected() throws Exception {
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build()
                .perform(get(activitiesPath(section.getId())))
                .andExpect(status().isUnauthorized());
    }

    // --------------------------------------- Scenario 2: solve and obtain grade



    // ----------------------------------- Scenario 3: personalization is rejected

    @Test
    void unsupportedActivityTypeIsRejected() throws Exception {
        professor().perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "Archivo", "activity_type", "FILE",
                                "questions", questions(1)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Only QUIZ")));
    }

    @Test
    void invalidQuizDefinitionsAreRejected() throws Exception {
        Map<String, Object> twoCorrect = question("Pregunta", 0, 2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> options = (List<Map<String, Object>>) twoCorrect.get("options");
        options.get(1).put("is_correct", true);
        professor().perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "Quiz", "questions", List.of(twoCorrect)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("exactly one correct option")));

        professor().perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "Quiz", "questions", List.of()))))
                .andExpect(status().isBadRequest());

        professor().perform(post(activitiesPath(section.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
    }

    // --------------------- Scenario 5: activity update and logical delete

    @Test
    void professorCanUpdateTitleDescriptionAndVisibility() throws Exception {
        JsonNode created = createPublishedQuiz(2);
        UUID activityId = UUID.fromString(created.get("id").asText());

        professor().perform(put(activityPath(activityId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "Quiz renombrado", "description", "Nueva",
                                "is_visible", false, "questions", questions(2)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Quiz renombrado")))
                .andExpect(jsonPath("$.is_visible", is(false)))
                .andExpect(jsonPath("$.quiz_version", is(1)))
                .andExpect(jsonPath("$.questions_locked", is(false)))
                .andExpect(jsonPath("$.submission_count", is(0)));
    }

    @Test
    void logicalDeleteDeactivatesTheActivity() throws Exception {
        JsonNode created = createPublishedQuiz(1);
        UUID activityId = UUID.fromString(created.get("id").asText());

        professor().perform(patch(activityPath(activityId) + "/deactivate"))
                .andExpect(status().isNoContent());

        professor().perform(get(activityPath(activityId)))
                .andExpect(status().isNotFound());
    }

    // -------------------------- Scenario 7: service-to-service material batch

    @Test
    void materialBatchExposesOrderIndexAndCourseSectionIdToServiceConsumers() throws Exception {
        JsonNode created = createPublishedQuiz(2);
        UUID activityId = UUID.fromString(created.get("id").asText());

        service().perform(get("/api/course/course-cohorts/" + cohort.getId() + "/activities")
                        .param("sectionIds", section.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is(activityId.toString())))
                .andExpect(jsonPath("$[0].order_index", is(0)))
                .andExpect(jsonPath("$[0].course_section_id", is(section.getId().toString())));
    }

    // ----------------------------------------------------------- misc edge cases

    @Test
    void hiddenSectionHidesItsActivitiesFromStudents() throws Exception {
        createPublishedQuiz(1);
        section.setVisible(false);
        courseSectionRepository.save(section);

        student(enrolledStudent()).perform(get(activitiesPath(section.getId())))
                .andExpect(status().isNotFound());
    }

    @Test
    void unknownSectionOrActivityReturnsNotFound() throws Exception {
        professor().perform(get(activitiesPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        professor().perform(get(activityPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        professor().perform(put(activityPath(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "x"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedIdentifierIsABadRequest() throws Exception {
        professor().perform(get("/api/course/course-activities/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("Invalid value for courseActivityId: UUID expected")));
    }

    @Test
    void userWithoutRoleInTheCohortIsForbidden() throws Exception {
        client(UUID.randomUUID(), "PROFESSOR").perform(get(activitiesPath(section.getId())))
                .andExpect(status().isForbidden());
    }
}
