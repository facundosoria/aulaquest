package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceSettingsRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.services.courseParameter.MinimumSampleThreshold;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The counters of the cohort dashboards, through the real endpoints. */
@SpringBootTest
@Transactional
class CohortSummaryApiControllerTest {

    private static final String BASE = "/api/course";

    private static final UUID MANAGER_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    private static final UUID PROFESSOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000011");

    private static final UUID READ_ONLY_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000012");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private CourseCohortRepository courseCohortRepository;

    @Autowired
    private EnrollmentRepository enrollmentRepository;

    @Autowired
    private EnrollmentWithdrawalRepository withdrawalRepository;

    @Autowired
    private StudentRosterRepository rosterRepository;

    @Autowired
    private CohortGroupRepository groupRepository;

    @Autowired
    private AttendanceSettingsRepository attendanceSettingsRepository;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    @MockitoBean
    private MinimumSampleThreshold minimumSample;

    private final JsonMapper json = JsonMapper.builder().build();

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Base Course", "Desc"));
        cohort = new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4));
        cohort.setStatus(CohortStatus.ACTIVE);
        // Through the cohort, so its professors list sees them in this same transaction.
        cohort.addProfessor(PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        cohort.addProfessor(READ_ONLY_ID, CohortProfessorRole.PROFESSOR_READ_ONLY);
        cohort = courseCohortRepository.save(cohort);
        when(minimumSample.isReachedBy(any(), anyLong())).thenReturn(true);
    }

    private MockMvc as(String role, UUID userId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private MockMvc professor() {
        return as("PROFESSOR", PROFESSOR_ID);
    }

    private MockMvc gestor() {
        return as("GESTOR", MANAGER_ID);
    }

    private String summaryUrl() {
        return BASE + "/course-cohorts/" + cohort.getId() + "/summary";
    }

    private UUID student(String number, EnrollmentStatus enrollmentStatus) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .institutionalEmail(number + "@frc.utn.edu.ar").firstName("Name " + number).lastName("Last " + number)
                .invitationStatus(InvitationStatus.ENROLLED).active(true).build());
        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(enrollmentStatus).active(true).build());
        return studentId;
    }

    private void withdrawn(String number) {
        Enrollment enrollment = enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(UUID.randomUUID()).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(EnrollmentStatus.VALIDATED).active(false).build());
        withdrawalRepository.save(new EnrollmentWithdrawal(enrollment, "Left the course", PROFESSOR_ID));
    }

    private void invited(String email, InvitationStatus invitationStatus) {
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).institutionalEmail(email).invitationStatus(invitationStatus)
                .active(true).build());
    }

    private void group(String name) {
        CohortGroup group = new CohortGroup();
        group.setCourseCohort(cohort);
        group.setName(name);
        group.setActive(true);
        groupRepository.save(group);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String statusId(MockMvc mvc, String code) throws Exception {
        JsonNode settings = body(mvc.perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/settings"))
                .andExpect(status().isOk()).andReturn());
        for (JsonNode node : settings.get("statuses")) {
            if (code.equals(node.get("code").asText())) {
                return node.get("id").asText();
            }
        }
        throw new AssertionError("status not found: " + code);
    }

    private void giveClass(MockMvc mvc, UUID studentId, String statusId) throws Exception {
        MvcResult created = mvc.perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/classes")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MANUAL\"}"))
                .andExpect(status().isCreated()).andReturn();
        String classId = body(created).get("id").asText();
        mvc.perform(put(BASE + "/attendance/classes/" + classId + "/records")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\""
                                + statusId + "\"}]}"))
                .andExpect(status().isOk());
    }

    private String createClass(MockMvc mvc, LocalDate date) throws Exception {
        return body(mvc.perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/classes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"MANUAL\",\"class_date\":\"" + date + "\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private long enrollmentsListed(String enrollmentStatus) throws Exception {
        return body(professor().perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/enrollments")
                        .param("status", enrollmentStatus))
                .andExpect(status().isOk()).andReturn()).get("total_elements").asLong();
    }

    // ---------------------------------------------------------------- one cohort

    @Test
    void counts_match_the_enrollments_listing_and_the_invitations_summary() throws Exception {
        student("L1", EnrollmentStatus.VALIDATED);
        student("L2", EnrollmentStatus.VALIDATED);
        student("L3", EnrollmentStatus.PENDING);
        withdrawn("L4");
        invited("usuario94@example.com", InvitationStatus.SENT);
        invited("usuario95@example.com", InvitationStatus.BOUNCED);
        group("Grupo A");
        group("Grupo B");

        JsonNode summary = body(professor().perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.cohort_status", is("ACTIVE")))
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.enrollments.total", is(3)))
                .andExpect(jsonPath("$.enrollments.by_status.VALIDATED", is(2)))
                .andExpect(jsonPath("$.enrollments.by_status.PENDING", is(1)))
                .andExpect(jsonPath("$.enrollments.by_status.REJECTED", is(0)))
                .andExpect(jsonPath("$.enrollments.withdrawn", is(1)))
                .andExpect(jsonPath("$.groups", is(2)))
                .andExpect(jsonPath("$.professors", is(2)))
                .andExpect(jsonPath("$.last_connection_buckets", nullValue()))
                .andExpect(jsonPath("$.generated_at", endsWith("Z")))
                .andReturn());

        for (String enrollmentStatus : new String[] {"VALIDATED", "PENDING", "REJECTED"}) {
            assertThat(summary.get("enrollments").get("by_status").get(enrollmentStatus).asLong())
                    .isEqualTo(enrollmentsListed(enrollmentStatus));
        }
        JsonNode invitations = body(professor()
                .perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/invitations/summary"))
                .andExpect(status().isOk()).andReturn());
        assertThat(summary.get("invitations")).isEqualTo(invitations);
    }

    @Test
    void summary_carries_no_name_email_nor_person_id() throws Exception {
        UUID studentId = student("L1", EnrollmentStatus.VALIDATED);

        String response = professor().perform(get(summaryUrl()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain(studentId.toString(), PROFESSOR_ID.toString(),
                "usuario141@example.com", "Name L1", "Last L1");
    }

    @Test
    void cohort_without_students_nor_invitations_has_no_data() throws Exception {
        professor().perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("NO_DATA")))
                .andExpect(jsonPath("$.enrollments.total", is(0)))
                .andExpect(jsonPath("$.attendance.status", is("NO_DATA")))
                .andExpect(jsonPath("$.attendance.classes_given", is(0)))
                .andExpect(jsonPath("$.attendance.average_percent", nullValue()));
    }

    @Test
    void attendance_totals_match_the_history_summary() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", EnrollmentStatus.VALIDATED);
        giveClass(mvc, ana, statusId(mvc, "PRESENT"));

        mvc.perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.status", is("OK")))
                .andExpect(jsonPath("$.attendance.classes_given", is(1)))
                .andExpect(jsonPath("$.attendance.average_percent", is(100.0)))
                .andExpect(jsonPath("$.attendance.flagged_students", is(0)));
        mvc.perform(get(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/history"))
                .andExpect(jsonPath("$.summary.classes_given", is(1)))
                .andExpect(jsonPath("$.summary.average_attendance_percent", is(100.0)));
    }

    @Test
    void attendance_counts_absences_by_default() throws Exception {
        MockMvc mvc = professor();
        statusId(mvc, "PRESENT");

        mvc.perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.max_absences", is(AttendanceSettings.DEFAULT_THRESHOLD_COUNT)))
                .andExpect(jsonPath("$.attendance.minimum_percent", nullValue()));
    }

    @Test
    void attendance_minimum_is_the_complement_of_the_absence_percent() throws Exception {
        MockMvc mvc = professor();
        statusId(mvc, "PRESENT");
        AttendanceSettings settings = attendanceSettingsRepository.findByCourseCohortId(cohort.getId()).orElseThrow();
        settings.setAbsenceThresholdType(AbsenceThresholdType.PERCENT);
        settings.setAbsenceThresholdPercent(30);
        attendanceSettingsRepository.save(settings);

        mvc.perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.minimum_percent", is(70)))
                .andExpect(jsonPath("$.attendance.max_absences", nullValue()));
    }

    @Test
    void attendance_of_today_is_null_without_a_class_today() throws Exception {
        professor().perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.taken_today", nullValue()));
    }

    @Test
    void attendance_of_today_is_pending_on_a_class_day_without_a_class() throws Exception {
        cohort.getSettings().put("classDays", List.of(today().getDayOfWeek().name()));
        courseCohortRepository.save(cohort);

        professor().perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.taken_today", is(false)));
    }

    @Test
    void attendance_of_today_is_taken_once_a_class_exists_today() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", EnrollmentStatus.VALIDATED);
        giveClass(mvc, ana, statusId(mvc, "PRESENT"));

        mvc.perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.taken_today", is(true)));
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("America/Argentina/Cordoba"));
    }

    @Test
    void average_below_par_18_is_hidden() throws Exception {
        when(minimumSample.isReachedBy(any(), anyLong())).thenReturn(false);
        MockMvc mvc = professor();
        UUID ana = student("L1", EnrollmentStatus.VALIDATED);
        giveClass(mvc, ana, statusId(mvc, "PRESENT"));

        mvc.perform(get(summaryUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.status", is("INSUFFICIENT_SAMPLE")))
                .andExpect(jsonPath("$.attendance.classes_given", is(1)))
                .andExpect(jsonPath("$.attendance.average_percent", nullValue()));
    }

    @Test
    void aPeriodScopesAttendanceToTheClassesInsideTheRange() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", EnrollmentStatus.VALIDATED);
        // 3 manual classes: 1 before, 1 inside, 1 after the period
        createClass(mvc, LocalDate.of(2026, 10, 1));
        String class2 = createClass(mvc, LocalDate.of(2026, 10, 10));
        createClass(mvc, LocalDate.of(2026, 10, 20));
        mvc.perform(put(BASE + "/attendance/classes/" + class2 + "/records")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\"" + statusId(mvc, "PRESENT") + "\"}]}"))
                .andExpect(status().isOk());

        var settings = attendanceSettingsRepository.findByCourseCohortId(cohort.getId()).orElseThrow();
        settings.setAbsenceThresholdCount(1);
        attendanceSettingsRepository.save(settings);

        // Without from/to: the cumulative attendance (3 classes)
        JsonNode cumulative = body(professor().perform(get(summaryUrl())).andExpect(status().isOk()).andReturn());
        assertThat(cumulative.get("attendance").get("classes_given").asInt()).isEqualTo(3);
        assertThat(cumulative.get("attendance").get("flagged_students").asInt()).isEqualTo(1);

        // With the period: only the classes inside [from, to]
        JsonNode period = body(mvc.perform(get(summaryUrl() + "?from=2026-10-10&to=2026-10-15"))
                .andExpect(status().isOk()).andReturn());
        assertThat(period.get("from").asText()).isEqualTo("2026-10-10");
        assertThat(period.get("to").asText()).isEqualTo("2026-10-15");
        assertThat(period.get("attendance").get("classes_given").asInt()).isEqualTo(1);
        assertThat(period.get("attendance").get("average_percent").asDouble()).isEqualTo(100.0);
        assertThat(period.get("attendance").get("flagged_students").asInt()).isEqualTo(0);
    }

    @Test
    void aPeriodKeepsCumulativeEnrollmentsWithoutValidationTimestamps() throws Exception {
        UUID outside = UUID.randomUUID();
        enrollmentRepository.save(Enrollment.builder().courseCohort(cohort).studentId(outside).enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED).active(true)
                .enrolledDatetime(LocalDateTime.of(2026, 9, 30, 10, 0)).build());
        UUID inside1 = UUID.randomUUID();
        enrollmentRepository.save(Enrollment.builder().courseCohort(cohort).studentId(inside1).enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED).active(true)
                .enrolledDatetime(LocalDateTime.of(2026, 10, 12, 10, 0)).build());
        UUID inside2 = UUID.randomUUID();
        enrollmentRepository.save(Enrollment.builder().courseCohort(cohort).studentId(inside2).enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.VALIDATED).active(true)
                .enrolledDatetime(LocalDateTime.of(2026, 10, 13, 10, 0)).build());
        // Pending enrollments remain part of the cumulative counts too.
        enrollmentRepository.save(Enrollment.builder().courseCohort(cohort).studentId(UUID.randomUUID()).enrollmentType("ROSTER_MATCH")
                .status(EnrollmentStatus.PENDING).active(true)
                .enrolledDatetime(LocalDateTime.of(2026, 10, 14, 10, 0)).build());

        // Without from/to: all active enrollments, including pending (4)
        JsonNode cumulative = body(professor().perform(get(summaryUrl())).andExpect(status().isOk()).andReturn());
        assertThat(cumulative.get("enrollments").get("total").asInt()).isEqualTo(4);

        // Enrollment totals stay cumulative because validation dates are not available.
        JsonNode period = body(professor().perform(get(summaryUrl() + "?from=2026-10-10&to=2026-10-15"))
                .andExpect(status().isOk()).andReturn());
        assertThat(period.get("enrollments").get("total").asInt()).isEqualTo(4);
        assertThat(period.get("enrollments").get("by_status").get("VALIDATED").asInt()).isEqualTo(3);
    }

    @Test
    void aRangeThatEndsBeforeItStartsIsABadRequest() throws Exception {
        professor().perform(get(summaryUrl() + "?from=2026-10-20&to=2026-10-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_DATE_RANGE")));
    }

    @Test
    void aRangeWithOnlyFromIsABadRequest() throws Exception {
        professor().perform(get(summaryUrl() + "?from=2026-10-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_DATE_RANGE")));
    }

    @Test
    void periodExcludesOpenQrClassesLikeStudentAttendance() throws Exception {
        MockMvc mvc = professor();
        student("L1", EnrollmentStatus.VALIDATED);
        mvc.perform(post(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/classes")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"QR\"}"))
                .andExpect(status().isCreated());
        String today = LocalDate.now().toString();
        mvc.perform(get(summaryUrl()).param("from", today).param("to", today))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.classes_given", is(0)))
                .andExpect(jsonPath("$.attendance.status", is("NO_DATA")))
                .andExpect(jsonPath("$.attendance.average_percent", nullValue()));
    }

    @Test
    void malformedPeriodDateIsABadRequest() throws Exception {
        professor().perform(get(summaryUrl()).param("from", "28-10-2026").param("to", "2026-10-28"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRangeWithOnlyToIsABadRequest() throws Exception {
        professor().perform(get(summaryUrl()).param("to", "2026-10-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_DATE_RANGE")));
    }

    @Test
    void periodIncludesBothBoundariesAndPreservesPrivacyAndNoData() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", EnrollmentStatus.VALIDATED);
        giveClass(mvc, ana, statusId(mvc, "PRESENT"));
        LocalDate today = LocalDate.now();
        when(minimumSample.isReachedBy(any(), anyLong())).thenReturn(false);
        mvc.perform(get(summaryUrl()).param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.classes_given", is(1)))
                .andExpect(jsonPath("$.attendance.status", is("INSUFFICIENT_SAMPLE")))
                .andExpect(jsonPath("$.attendance.average_percent", nullValue()));
        mvc.perform(get(summaryUrl()).param("from", today.plusDays(1).toString())
                        .param("to", today.plusDays(2).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.classes_given", is(0)))
                .andExpect(jsonPath("$.attendance.status", is("NO_DATA")))
                .andExpect(jsonPath("$.attendance.average_percent", nullValue()))
                .andExpect(jsonPath("$.attendance.flagged_students", is(0)));
    }

    @Test
    void admin_and_gestor_read_any_cohort() throws Exception {
        as("ADMIN", UUID.randomUUID()).perform(get(summaryUrl())).andExpect(status().isOk());
        gestor().perform(get(summaryUrl())).andExpect(status().isForbidden());

        cohort.addProfessor(MANAGER_ID, CohortProfessorRole.GESTOR);
        courseCohortRepository.save(cohort);
        gestor().perform(get(summaryUrl())).andExpect(status().isOk());
    }

    @Test
    void read_only_professor_other_professor_and_student_are_rejected() throws Exception {
        UUID studentId = student("L1", EnrollmentStatus.VALIDATED);

        as("PROFESSOR", READ_ONLY_ID).perform(get(summaryUrl())).andExpect(status().isForbidden());
        as("PROFESSOR", UUID.randomUUID()).perform(get(summaryUrl())).andExpect(status().isForbidden());
        as("STUDENT", studentId).perform(get(summaryUrl())).andExpect(status().isForbidden());
    }

    @Test
    void access_is_checked_before_the_date_range() throws Exception {
        as("PROFESSOR", UUID.randomUUID())
                .perform(get(summaryUrl() + "?from=2026-10-20&to=2026-10-10"))
                .andExpect(status().isForbidden());
    }

    @Test
    void missing_cohort_is_forbidden_like_a_lack_of_access() throws Exception {
        gestor().perform(get(BASE + "/course-cohorts/" + UUID.randomUUID() + "/summary"))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- every cohort

    @Test
    void global_summary_adds_the_new_cohort_and_its_enrollments() throws Exception {
        JsonNode before = body(gestor().perform(get(BASE + "/course-cohorts/summary"))
                .andExpect(status().isOk()).andReturn());
        student("L1", EnrollmentStatus.VALIDATED);
        student("L2", EnrollmentStatus.PENDING);
        withdrawn("L3");
        CourseCohort draft = new CourseCohort(cohort.getCourseBase(), LocalDate.now(), LocalDate.now().plusMonths(4));
        draft.setStatus(CohortStatus.DRAFT);
        courseCohortRepository.save(draft);

        JsonNode after = body(as("ADMIN", UUID.randomUUID()).perform(get(BASE + "/course-cohorts/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.generated_at", endsWith("Z")))
                .andReturn());

        assertThat(delta(before, after, "cohorts", "total")).isEqualTo(1);
        assertThat(delta(before, after, "cohorts", "by_status", "DRAFT")).isEqualTo(1);
        assertThat(delta(before, after, "enrollments", "total")).isEqualTo(2);
        assertThat(delta(before, after, "enrollments", "by_status", "VALIDATED")).isEqualTo(1);
        assertThat(delta(before, after, "enrollments", "by_status", "PENDING")).isEqualTo(1);
        assertThat(delta(before, after, "enrollments", "withdrawn")).isEqualTo(1);
        assertThat(after.get("professors").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(after.has("cohort_id")).isFalse();
        assertThat(after.toString()).doesNotContain(cohort.getId().toString(), PROFESSOR_ID.toString());
    }

    @Test
    void global_summary_is_only_for_admin_and_gestor() throws Exception {
        professor().perform(get(BASE + "/course-cohorts/summary")).andExpect(status().isForbidden());
        as("STUDENT", UUID.randomUUID()).perform(get(BASE + "/course-cohorts/summary"))
                .andExpect(status().isForbidden());
    }

    private static long delta(JsonNode before, JsonNode after, String... path) {
        JsonNode from = before;
        JsonNode to = after;
        for (String step : path) {
            from = from.get(step);
            to = to.get(step);
        }
        return to.asLong() - from.asLong();
    }
}
