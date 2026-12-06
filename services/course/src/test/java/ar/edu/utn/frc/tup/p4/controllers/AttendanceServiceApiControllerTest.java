package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The weekly attendance summary is read by other services with the course.attendance.read
 * scope: the range is inclusive, a range without classes has no percentage, and a student who
 * is not in the course is not found.
 */
@SpringBootTest
@Transactional
class AttendanceServiceApiControllerTest {

    private static final String BASE = "/api/course";

    private static final String SCOPE = "MS,course.attendance.read";

    private static final UUID ADMIN_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000003");

    private static final UUID GESTOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000004");

    private static final UUID PROFESSOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000001");

    private static final UUID READ_ONLY_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000002");

    private static final LocalDate TODAY = LocalDate.now();

    private static final LocalDate FROM = TODAY.minusDays(12);

    private static final LocalDate TO = TODAY.minusDays(6);

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    private final JsonMapper json = JsonMapper.builder().build();

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        cohort = courseCohortRepository.save(new CourseCohort(base, TODAY.minusMonths(1), TODAY.plusMonths(3)));
        professorRepository.save(new CourseCohortProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR));
        professorRepository.save(new CourseCohortProfessor(cohort, READ_ONLY_ID,
                CohortProfessorRole.PROFESSOR_READ_ONLY));
    }

    private MockMvc service(String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "notifications-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private MockMvc person(String role, UUID userId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private UUID student(String number, EnrollmentStatus enrollmentStatus) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .institutionalEmail(number + "@frc.utn.edu.ar").firstName("Ana").lastName("Diaz")
                .active(true).build());
        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(enrollmentStatus).active(true).build());
        return studentId;
    }

    private String summaryUrl(UUID studentId, LocalDate from, LocalDate to) {
        return BASE + "/course-cohorts/" + cohort.getId() + "/attendance/students/" + studentId
                + "/summary?from=" + from + "&to=" + to;
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String statusId(MockMvc professor, String code) throws Exception {
        JsonNode settings = body(professor.perform(get(BASE + "/course-cohorts/" + cohort.getId()
                + "/attendance/settings")).andExpect(status().isOk()).andReturn());
        for (JsonNode node : settings.get("statuses")) {
            if (code.equals(node.get("code").asText())) {
                return node.get("id").asText();
            }
        }
        throw new AssertionError("status not found: " + code);
    }

    private void classWithMark(MockMvc professor, LocalDate date, UUID studentId, String statusId) throws Exception {
        MvcResult created = professor.perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/classes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"MANUAL\",\"class_date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        String classId = body(created).get("id").asText();
        professor.perform(put(BASE + "/attendance/classes/" + classId + "/records")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\""
                                + statusId + "\"}]}"))
                .andExpect(status().isOk());
    }

    @Test
    void aServiceWithTheScopeReadsTheSummaryOfTheRange() throws Exception {
        UUID studentId = student("1001", EnrollmentStatus.VALIDATED);
        MockMvc professor = person("PROFESSOR", PROFESSOR_ID);
        String present = statusId(professor, "PRESENT");
        String absent = statusId(professor, "ABSENT");
        classWithMark(professor, FROM, studentId, present);
        classWithMark(professor, TO, studentId, absent);
        classWithMark(professor, TO.plusDays(1), studentId, present);
        classWithMark(professor, FROM.minusDays(1), studentId, present);

        service(SCOPE).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.student_id", is(studentId.toString())))
                .andExpect(jsonPath("$.from", is(FROM.toString())))
                .andExpect(jsonPath("$.to", is(TO.toString())))
                .andExpect(jsonPath("$.present", is(1.0)))
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.attendance_percent", is(50.0)));
    }

    @Test
    void aRangeWithoutClassesHasANullPercentage() throws Exception {
        UUID studentId = student("1002", EnrollmentStatus.VALIDATED);

        service(SCOPE).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.present", is(0)))
                .andExpect(jsonPath("$.total", is(0)))
                .andExpect(content().string(containsString("\"attendance_percent\":null")));
    }

    @Test
    void aStudentWhoIsNotInTheCourseIsNotFound() throws Exception {
        service(SCOPE).perform(get(summaryUrl(UUID.randomUUID(), FROM, TO)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("NOT_IN_ROSTER")));
    }

    @Test
    void aStudentWaitingForValidationIsNotFound() throws Exception {
        UUID studentId = student("1003", EnrollmentStatus.PENDING);

        service(SCOPE).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isNotFound());
    }

    @Test
    void aRangeThatEndsBeforeItStartsIsABadRequest() throws Exception {
        UUID studentId = student("1004", EnrollmentStatus.VALIDATED);

        service(SCOPE).perform(get(summaryUrl(studentId, TO, FROM)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_DATE_RANGE")));
    }

    @Test
    void bothDatesAreRequired() throws Exception {
        UUID studentId = student("1005", EnrollmentStatus.VALIDATED);

        service(SCOPE).perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/students/"
                        + studentId + "/summary?from=" + FROM))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aServiceWithoutTheScopeIsForbidden() throws Exception {
        UUID studentId = student("1006", EnrollmentStatus.VALIDATED);

        service("MS").perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isForbidden());
        service("MS,course.cohorts.read").perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aPlatformAdminAndGestorReadTheSummary() throws Exception {
        UUID studentId = student("1007", EnrollmentStatus.VALIDATED);

        person("ADMIN", ADMIN_ID).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk());
        person("GESTOR", GESTOR_ID).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isForbidden());

        professorRepository.save(new CourseCohortProfessor(cohort, GESTOR_ID, CohortProfessorRole.GESTOR));
        person("GESTOR", GESTOR_ID).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk());
    }

    @Test
    void aProfessorAssignedToTheCohortReadsTheSummary() throws Exception {
        UUID studentId = student("1007", EnrollmentStatus.VALIDATED);

        person("PROFESSOR", PROFESSOR_ID).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk());
    }

    @Test
    void aProfessorReadOnlyCanReadTheSummary() throws Exception {
        UUID studentId = student("1009", EnrollmentStatus.VALIDATED);

        person("PROFESSOR", READ_ONLY_ID).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isOk());
    }

    @Test
    void aProfessorWhoIsNotAssignedToTheCohortIsForbidden() throws Exception {
        UUID studentId = student("1008", EnrollmentStatus.VALIDATED);

        person("PROFESSOR", UUID.fromString("7a1f4c10-0000-4000-8000-000000000099"))
                .perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aStudentCannotReadTheSummary() throws Exception {
        UUID studentId = student("1010", EnrollmentStatus.VALIDATED);

        person("STUDENT", studentId).perform(get(summaryUrl(studentId, FROM, TO)))
                .andExpect(status().isForbidden());
    }
}
