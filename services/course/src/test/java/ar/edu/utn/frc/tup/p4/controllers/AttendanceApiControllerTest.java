package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.authz.PermissionAdvisor;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceSettingsRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceStatusRepository;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class AttendanceApiControllerTest {

    private static final String BASE = "/api/course";

    private static final UUID MANAGER_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    private static final UUID PROFESSOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000001");

    private static final UUID READ_ONLY_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000002");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private PermissionAdvisor permissionAdvisor;

    @Autowired
    private Clock attendanceClock;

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

    @Autowired
    private AttendanceStatusRepository statusRepository;

    @Autowired
    private AttendanceSettingsRepository settingsRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    private final JsonMapper json = JsonMapper.builder().build();

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Base Course", "Desc"));
        LocalDate today = LocalDate.now(attendanceClock);
        cohort = courseCohortRepository.save(new CourseCohort(base, today, today.plusMonths(4)));
        professorRepository.save(new CourseCohortProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR));
        professorRepository.save(new CourseCohortProfessor(cohort, READ_ONLY_ID,
                CohortProfessorRole.PROFESSOR_READ_ONLY));
        professorRepository.save(new CourseCohortProfessor(cohort, MANAGER_ID,
                CohortProfessorRole.GESTOR));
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

    @Test
    void rootApplicationContextWiresThePermissionAdvisor() {
        assertThat(permissionAdvisor).isNotNull();
    }

    private UUID student(String number, String first, String last, EnrollmentStatus enrollmentStatus) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .institutionalEmail(number + "@frc.utn.edu.ar").firstName(first).lastName(last)
                .active(true).build());
        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(enrollmentStatus).active(true).build());
        return studentId;
    }

    private String url(String path) {
        return BASE + "/course-cohorts/" + cohort.getId() + "/attendance" + path;
    }

    private MockHttpServletRequestBuilder jsonBody(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode settings(MockMvc mvc) throws Exception {
        return body(mvc.perform(get(url("/settings"))).andExpect(status().isOk()).andReturn());
    }

    private String statusId(MockMvc mvc, String code) throws Exception {
        for (JsonNode node : settings(mvc).get("statuses")) {
            if (code.equals(node.get("code").asText())) {
                return node.get("id").asText();
            }
        }
        throw new AssertionError("status not found: " + code);
    }

    private String createClass(MockMvc mvc, String date) throws Exception {
        String request = date == null ? "{\"method\":\"MANUAL\"}"
                : "{\"method\":\"MANUAL\",\"class_date\":\"" + date + "\"}";
        MvcResult result = mvc.perform(jsonBody(post(url("/classes")), request))
                .andExpect(status().isCreated()).andReturn();
        return body(result).get("id").asText();
    }

    private void saveRecords(MockMvc mvc, String classId, UUID studentId, String statusId) throws Exception {
        String request = "{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\"" + statusId + "\"}]}";
        mvc.perform(jsonBody(put(BASE + "/attendance/classes/" + classId + "/records"), request))
                .andExpect(status().isOk());
    }

    private void saveRecord(MockMvc mvc, String classId, UUID studentId, String statusId, List<String> tagIds,
                            String observation) throws Exception {
        String tags = tagIds.stream().map(id -> "\"" + id + "\"").collect(java.util.stream.Collectors.joining(","));
        String request = "{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\"" + statusId
                + "\",\"tag_ids\":[" + tags + "],\"observation\":" + (observation == null ? "null"
                : "\"" + observation + "\"") + "}]}";
        mvc.perform(jsonBody(put(BASE + "/attendance/classes/" + classId + "/records"), request))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- settings and statuses

    @Test
    void defaults_are_created_lazily_and_only_once() throws Exception {
        MockMvc mvc = professor();

        mvc.perform(get(url("/settings")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entry_mode", is("CHECKS")))
                .andExpect(jsonPath("$.next_student_key", is("ArrowDown")))
                .andExpect(jsonPath("$.absence_threshold_type", is("COUNT")))
                .andExpect(jsonPath("$.absence_threshold_count", is(10)))
                .andExpect(jsonPath("$.absence_threshold_percent", is(50)))
                .andExpect(jsonPath("$.alert_high_visible", is(true)))
                .andExpect(jsonPath("$.statuses", hasSize(2)))
                .andExpect(jsonPath("$.statuses[0].code", is("PRESENT")))
                .andExpect(jsonPath("$.statuses[0].letter", is("P")))
                .andExpect(jsonPath("$.statuses[0].color", is("GREEN")))
                .andExpect(jsonPath("$.statuses[0].value", is(1.0)))
                .andExpect(jsonPath("$.statuses[0].system_defined", is(true)))
                .andExpect(jsonPath("$.statuses[1].code", is("ABSENT")))
                .andExpect(jsonPath("$.statuses[1].value", is(0.0)));
        mvc.perform(get(url("/settings"))).andExpect(status().isOk()).andExpect(jsonPath("$.statuses", hasSize(2)));

        assertThat(statusRepository.countByCourseCohortId(cohort.getId())).isEqualTo(2);
        assertThat(settingsRepository.findByCourseCohortId(cohort.getId())).isPresent();
    }

    @Test
    void settings_can_be_updated_and_validated() throws Exception {
        MockMvc mvc = professor();
        String valid = "{\"entry_mode\":\"CHECKS\",\"next_student_key\":\"Enter\","
                + "\"absence_threshold_type\":\"PERCENT\","
                + "\"absence_threshold_count\":5,\"absence_threshold_percent\":40}";

        mvc.perform(jsonBody(put(url("/settings")), valid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entry_mode", is("CHECKS")))
                .andExpect(jsonPath("$.next_student_key", is("Enter")))
                .andExpect(jsonPath("$.absence_threshold_percent", is(40)));
        mvc.perform(get(url("/settings"))).andExpect(jsonPath("$.entry_mode", is("CHECKS")));

        mvc.perform(jsonBody(put(url("/settings")), valid.replace("\"Enter\"", "\"Backspace\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("RESERVED_NEXT_KEY")));
        mvc.perform(jsonBody(put(url("/settings")), valid.replace("\"Enter\"", "\"p\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("NEXT_KEY_USED_BY_STATUS")));
        mvc.perform(jsonBody(put(url("/settings")), valid.replace("\"absence_threshold_count\":5",
                        "\"absence_threshold_count\":0")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_THRESHOLD_COUNT")));
        mvc.perform(jsonBody(put(url("/settings")), valid.replace("\"absence_threshold_percent\":40",
                        "\"absence_threshold_percent\":0")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_THRESHOLD_PERCENT")));
    }

    @Test
    void qr_time_and_alert_rules_are_configurable() throws Exception {
        MockMvc mvc = professor();
        mvc.perform(get(url("/settings")))
                .andExpect(jsonPath("$.qr_step_seconds", is(4)))
                .andExpect(jsonPath("$.alert_rules", hasSize(6)));

        String base = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\","
                + "\"absence_threshold_count\":3,\"absence_threshold_percent\":25,";
        String rules = "\"alert_rules\":[{\"type\":\"EXTERNAL_NETWORK\",\"level\":\"HIGH\",\"visible\":false}]";

        mvc.perform(jsonBody(put(url("/settings")), base + "\"qr_step_seconds\":5," + rules + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qr_step_seconds", is(5)))
                .andExpect(jsonPath("$.alert_rules[?(@.type==\"EXTERNAL_NETWORK\")].level", contains("HIGH")))
                .andExpect(jsonPath("$.alert_rules[?(@.type==\"EXTERNAL_NETWORK\")].visible", contains(false)))
                .andExpect(jsonPath("$.alert_rules[?(@.type==\"SHARED_DEVICE\")].visible", contains(true)));

        // A request without the new members leaves them as they are.
        mvc.perform(jsonBody(put(url("/settings")), base.substring(0, base.length() - 1) + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.qr_step_seconds", is(5)));

        mvc.perform(jsonBody(put(url("/settings")), base + "\"qr_step_seconds\":2}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_QR_STEP")));
        mvc.perform(jsonBody(put(url("/settings")), base + "\"qr_step_seconds\":6}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_QR_STEP")));
    }

    @Test
    void custom_statuses_enforce_unique_active_letters() throws Exception {
        MockMvc mvc = professor();
        String late = "{\"name\":\"Llego tarde\",\"letter\":\"t\",\"color\":\"AMBER\",\"value\":0.5}";

        mvc.perform(jsonBody(post(url("/statuses")), late))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.letter", is("T")))
                .andExpect(jsonPath("$.code", is("LLEGO_TARDE")))
                .andExpect(jsonPath("$.system_defined", is(false)))
                .andExpect(jsonPath("$.active", is(true)));

        mvc.perform(jsonBody(post(url("/statuses")), late.replace("Llego tarde", "Otra")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("DUPLICATE_LETTER")));
        mvc.perform(jsonBody(post(url("/statuses")), late.replace("\"t\"", "\"1\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("INVALID_LETTER")));
        mvc.perform(jsonBody(post(url("/statuses")), late.replace("\"t\"", "\"S\"").replace("Llego tarde", "  ")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("EMPTY_NAME")));

        // Deactivating the status frees its letter for another one.
        String lateId = statusId(mvc, "LLEGO_TARDE");
        mvc.perform(jsonBody(patch(url("/statuses/" + lateId)), "{\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active", is(false)));
        mvc.perform(jsonBody(post(url("/statuses")), late.replace("Llego tarde", "Tardanza")))
                .andExpect(status().isCreated());
        // ... and reactivating it while the letter is taken is rejected.
        mvc.perform(jsonBody(patch(url("/statuses/" + lateId)), "{\"active\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("DUPLICATE_LETTER")));
    }

    @Test
    void letter_cannot_be_the_next_student_key() throws Exception {
        MockMvc mvc = professor();
        String settingsBody = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"n\","
                + "\"absence_threshold_type\":\"COUNT\","
                + "\"absence_threshold_count\":3,\"absence_threshold_percent\":25}";
        mvc.perform(jsonBody(put(url("/settings")), settingsBody)).andExpect(status().isOk());

        mvc.perform(jsonBody(post(url("/statuses")),
                        "{\"name\":\"Nada\",\"letter\":\"N\",\"color\":\"GRAY\",\"value\":0}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("LETTER_USED_AS_NEXT_KEY")));
    }

    @Test
    void system_statuses_keep_their_value_and_stay_active() throws Exception {
        MockMvc mvc = professor();
        String presentId = statusId(mvc, "PRESENT");

        // The value is not configurable: it is ignored.
        mvc.perform(jsonBody(patch(url("/statuses/" + presentId)), "{\"value\":0.5}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.value", is(1.0)));
        mvc.perform(jsonBody(patch(url("/statuses/" + presentId)), "{\"active\":false}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("SYSTEM_STATUS_PROTECTED")));
        mvc.perform(delete(url("/statuses/" + presentId)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("SYSTEM_STATUS_PROTECTED")));
        // Name and letter are editable; the color is not configurable and the incoming one is ignored.
        mvc.perform(jsonBody(patch(url("/statuses/" + presentId)),
                        "{\"name\":\"Asistio\",\"letter\":\"S\",\"color\":\"BLUE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.letter", is("S")))
                .andExpect(jsonPath("$.color", is("GREEN")))
                .andExpect(jsonPath("$.value", is(1.0)));
    }

    @Test
    void the_status_color_is_not_configurable() throws Exception {
        MockMvc mvc = professor();

        // Creating a status ignores the requested color: a tag is always gray.
        mvc.perform(jsonBody(post(url("/statuses")),
                        "{\"name\":\"Tarde\",\"letter\":\"T\",\"color\":\"AMBER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.color", is("GRAY")));
        String statusId = statusId(mvc, "TARDE");

        // Updating it ignores the requested color too.
        mvc.perform(jsonBody(patch(url("/statuses/" + statusId)), "{\"color\":\"BLUE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.color", is("GRAY")));
    }

    @Test
    void a_cohort_holds_at_most_six_statuses() throws Exception {
        MockMvc mvc = professor();
        for (String letter : List.of("T", "S", "J", "R")) {
            mvc.perform(jsonBody(post(url("/statuses")),
                            "{\"name\":\"Estado " + letter + "\",\"letter\":\"" + letter
                                    + "\",\"color\":\"BLUE\",\"value\":0.5}"))
                    .andExpect(status().isCreated());
        }

        mvc.perform(jsonBody(post(url("/statuses")),
                        "{\"name\":\"Uno mas\",\"letter\":\"M\",\"color\":\"BLUE\",\"value\":0.5}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("MAX_STATUSES_REACHED")));
    }

    @Test
    void a_status_with_records_is_deactivated_not_deleted() throws Exception {
        MockMvc mvc = professor();
        UUID studentId = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Tarde\",\"letter\":\"T\",\"color\":\"AMBER\",\"value\":0.5}")).andExpect(status().isCreated());
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Temprano\",\"letter\":\"E\",\"color\":\"ORANGE\",\"value\":0.5}")).andExpect(status().isCreated());
        String usedId = statusId(mvc, "TARDE");
        String freeId = statusId(mvc, "TEMPRANO");
        saveRecord(mvc, createClass(mvc, null), studentId, statusId(mvc, "PRESENT"), List.of(usedId), null);

        mvc.perform(delete(url("/statuses/" + usedId)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("STATUS_HAS_RECORDS")));
        mvc.perform(delete(url("/statuses/" + freeId))).andExpect(status().isNoContent());
        mvc.perform(delete(url("/statuses/" + freeId))).andExpect(status().isNotFound());
    }

    @Test
    void a_status_with_records_is_deleted_when_forced_and_leaves_the_records_without_it() throws Exception {
        MockMvc mvc = professor();
        UUID studentId = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Tarde\",\"letter\":\"T\",\"color\":\"AMBER\",\"value\":0.5}")).andExpect(status().isCreated());
        String usedId = statusId(mvc, "TARDE");
        saveRecord(mvc, createClass(mvc, null), studentId, statusId(mvc, "PRESENT"), List.of(usedId), null);

        mvc.perform(delete(url("/statuses/" + usedId + "?force=false"))).andExpect(status().isConflict());
        mvc.perform(delete(url("/statuses/" + usedId + "?force=true"))).andExpect(status().isNoContent());

        mvc.perform(delete(url("/statuses/" + usedId))).andExpect(status().isNotFound());
        mvc.perform(get(url("/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].tags_by_class.*", hasSize(0)));
    }

    // ---------------------------------------------------------------- classes and records

    @Test
    void several_classes_per_day_are_allowed_and_can_be_filtered_by_date() throws Exception {
        MockMvc mvc = professor();
        String today = LocalDate.now(attendanceClock).toString();
        createClass(mvc, null);
        mvc.perform(jsonBody(post(url("/classes")), "{\"method\":\"MANUAL\",\"label\":\"  Tarde \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.label", is("Tarde")))
                .andExpect(jsonPath("$.status", is("OPEN"))).andExpect(jsonPath("$.method", is("MANUAL")));
        createClass(mvc, LocalDate.now(attendanceClock).minusDays(7).toString());

        mvc.perform(get(url("/classes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(20)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(1)));

        mvc.perform(get(url("/classes")).param("date", today))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.total_elements", is(2)))
                .andExpect(jsonPath("$.total_pages", is(1)));

        mvc.perform(get(url("/classes")).param("date", LocalDate.now(attendanceClock).minusDays(3).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.total_elements", is(0)))
                .andExpect(jsonPath("$.total_pages", is(0)));
    }

    @Test
    void classes_are_paginated_with_custom_page_and_size() throws Exception {
        MockMvc mvc = professor();
        createClass(mvc, LocalDate.now(attendanceClock).minusDays(10).toString());
        createClass(mvc, LocalDate.now(attendanceClock).minusDays(5).toString());
        createClass(mvc, LocalDate.now(attendanceClock).minusDays(1).toString());

        mvc.perform(get(url("/classes")).param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)));

        mvc.perform(get(url("/classes")).param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page", is(1)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)));

        mvc.perform(get(url("/classes")).param("page", "5").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page", is(5)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.total_elements", is(3)))
                .andExpect(jsonPath("$.total_pages", is(2)));
    }

    @Test
    void future_dates_and_long_labels_are_rejected() throws Exception {
        MockMvc mvc = professor();

        mvc.perform(jsonBody(post(url("/classes")),
                        "{\"method\":\"MANUAL\",\"class_date\":\"" + LocalDate.now(attendanceClock).plusDays(2) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("FUTURE_CLASS_DATE")));
        mvc.perform(jsonBody(post(url("/classes")),
                        "{\"method\":\"MANUAL\",\"label\":\"" + "x".repeat(41) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("LABEL_TOO_LONG")));
    }

    @Test
    void roster_lists_only_validated_students() throws Exception {
        MockMvc mvc = professor();
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        student("L2", "Bruno", "Diaz", EnrollmentStatus.PENDING);
        student("L3", "Carla", "Perez", EnrollmentStatus.REJECTED);
        String classId = createClass(mvc, null);

        mvc.perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students", hasSize(1)))
                .andExpect(jsonPath("$.students[0].full_name", is("Ana Lopez")))
                .andExpect(jsonPath("$.students[0].status_id", nullValue()));
    }

    @Test
    void bulk_save_overwrites_records_and_audits_who_changed_them() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);
        String classId = createClass(mvc, null);
        String presentId = statusId(mvc, "PRESENT");
        String absentId = statusId(mvc, "ABSENT");

        saveRecords(mvc, classId, ana, presentId);
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);

        // A manager overwrites the status of the same student: still one row, new status and author.
        saveRecords(as("GESTOR", MANAGER_ID), classId, ana, absentId);
        List<AttendanceRecord> records = recordRepository.findByClassSessionId(UUID.fromString(classId));
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getStatusId()).hasToString(absentId);
        assertThat(records.get(0).getCreatedUser()).isEqualTo(PROFESSOR_ID);
        assertThat(records.get(0).getLastUpdatedUser()).isEqualTo(MANAGER_ID);
        assertThat(records.get(0).getMarkedBy().name()).isEqualTo("PROFESSOR");

        mvc.perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(jsonPath("$.students[1].status_id", is(absentId)))
                .andExpect(jsonPath("$.students[0].status_id", nullValue()));
    }

    @Test
    void bulk_save_rejects_unknown_students_and_inactive_statuses() throws Exception {
        MockMvc mvc = professor();
        UUID pending = student("L2", "Bruno", "Diaz", EnrollmentStatus.PENDING);
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String classId = createClass(mvc, null);
        String presentId = statusId(mvc, "PRESENT");
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Tarde\",\"letter\":\"T\",\"color\":\"AMBER\",\"value\":0.5}")).andExpect(status().isCreated());
        String lateId = statusId(mvc, "TARDE");
        mvc.perform(jsonBody(patch(url("/statuses/" + lateId)), "{\"active\":false}")).andExpect(status().isOk());
        String path = BASE + "/attendance/classes/" + classId + "/records";

        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + pending + "\",\"status_id\":\""
                        + presentId + "\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("STUDENT_NOT_IN_ROSTER")));
        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + UUID.randomUUID()
                        + "\",\"status_id\":\"" + presentId + "\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("STUDENT_NOT_IN_ROSTER")));
        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\""
                        + lateId + "\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("STATUS_NOT_AVAILABLE")));
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();
    }

    // ---------------------------------------------------------------- history

    @Test
    void history_flags_students_with_the_cohort_threshold() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        UUID bruno = student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);
        String presentId = statusId(mvc, "PRESENT");
        String absentId = statusId(mvc, "ABSENT");

        // 4 classes. Ana: present x3, absent x1 -> 1 absence. Bruno: present x1, rest never saved -> 3 absences.
        for (int i = 0; i < 4; i++) {
            String classId = createClass(mvc, LocalDate.now(attendanceClock).minusDays(i).toString());
            saveRecords(mvc, classId, ana, i == 0 ? absentId : presentId);
            if (i == 0) {
                saveRecords(mvc, classId, bruno, presentId);
            }
        }

        // Threshold COUNT = 3 (the default is 10, so it is set here): only Bruno.
        String countSettings = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25}";
        mvc.perform(jsonBody(put(url("/settings")), countSettings)).andExpect(status().isOk());
        mvc.perform(get(url("/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classes", hasSize(4)))
                .andExpect(jsonPath("$.summary.classes_given", is(4)))
                .andExpect(jsonPath("$.summary.flagged_count", is(1)))
                .andExpect(jsonPath("$.students[1].full_name", is("Ana Lopez")))
                .andExpect(jsonPath("$.students[1].absences", is(1.0)))
                .andExpect(jsonPath("$.students[1].attendance_percent", is(75.0)))
                .andExpect(jsonPath("$.students[1].flagged", is(false)))
                .andExpect(jsonPath("$.students[0].absences", is(3.0)))
                .andExpect(jsonPath("$.students[0].attendance_percent", is(25.0)))
                .andExpect(jsonPath("$.students[0].flagged", is(true)))
                .andExpect(jsonPath("$.summary.average_attendance_percent", is(50.0)));

        // Threshold PERCENT = 20: Ana misses 25%, Bruno 75%: both flagged.
        String percentSettings = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + ""
                + "\"absence_threshold_type\":\"PERCENT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":20}";
        mvc.perform(jsonBody(put(url("/settings")), percentSettings)).andExpect(status().isOk());
        mvc.perform(get(url("/history")))
                .andExpect(jsonPath("$.summary.flagged_count", is(2)))
                .andExpect(jsonPath("$.students[1].flagged", is(true)));
    }

    @Test
    void tags_and_observations_complement_the_mark_without_changing_the_count() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Se fue tarde\",\"letter\":\"F\",\"color\":\"AMBER\"}")).andExpect(status().isCreated());
        String presentId = statusId(mvc, "PRESENT");
        String lateId = statusId(mvc, "SE_FUE_TARDE");
        String classId = createClass(mvc, null);

        saveRecord(mvc, classId, ana, presentId, List.of(lateId), "  Salio a las 21  ");

        mvc.perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].status_id", is(presentId)))
                .andExpect(jsonPath("$.students[0].tag_ids", contains(lateId)))
                .andExpect(jsonPath("$.students[0].observation", is("Salio a las 21")));
        mvc.perform(get(url("/history")))
                .andExpect(jsonPath("$.students[0].tags_by_class." + classId, contains(lateId)))
                .andExpect(jsonPath("$.students[0].observation_by_class." + classId, is("Salio a las 21")))
                .andExpect(jsonPath("$.students[0].absences", is(0.0)))
                .andExpect(jsonPath("$.students[0].attendance_percent", is(100.0)));
        as("STUDENT", ana).perform(get(url("/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags_by_class." + classId, contains(lateId)))
                .andExpect(jsonPath("$.observation_by_class." + classId, is("Salio a las 21")));

        // Saving again without tags and without a note clears both.
        saveRecord(mvc, classId, ana, presentId, List.of(), "   ");
        mvc.perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(jsonPath("$.students[0].tag_ids", hasSize(0)))
                .andExpect(jsonPath("$.students[0].observation", nullValue()));
    }

    @Test
    void the_general_note_about_a_student_is_seen_by_the_professor_and_by_the_student() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String path = url("/students/" + ana + "/observation");

        mvc.perform(jsonBody(put(path), "{\"observation\":\"  Falta por salud, avisó la familia  \"}"))
                .andExpect(status().isNoContent());

        mvc.perform(get(url("/history")))
                .andExpect(jsonPath("$.students[0].observation", is("Falta por salud, avisó la familia")));
        as("STUDENT", ana).perform(get(url("/me")))
                .andExpect(jsonPath("$.observation", is("Falta por salud, avisó la familia")));

        // Saving again replaces it, and a blank note removes it.
        mvc.perform(jsonBody(put(path), "{\"observation\":\"Justificó\"}")).andExpect(status().isNoContent());
        mvc.perform(get(url("/history"))).andExpect(jsonPath("$.students[0].observation", is("Justificó")));
        mvc.perform(jsonBody(put(path), "{\"observation\":\"   \"}")).andExpect(status().isNoContent());
        mvc.perform(get(url("/history"))).andExpect(jsonPath("$.students[0].observation", nullValue()));
    }

    @Test
    void the_general_note_has_a_limit_needs_a_student_of_the_cohort_and_a_professor() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);

        mvc.perform(jsonBody(put(url("/students/" + ana + "/observation")),
                        "{\"observation\":\"" + "x".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("OBSERVATION_TOO_LONG")));
        mvc.perform(jsonBody(put(url("/students/" + UUID.randomUUID() + "/observation")),
                        "{\"observation\":\"Nota\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("STUDENT_NOT_IN_ROSTER")));
        as("STUDENT", ana).perform(jsonBody(put(url("/students/" + ana + "/observation")),
                        "{\"observation\":\"Nota\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void marks_accept_only_present_or_absent_and_complementary_tags() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        mvc.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Se fue tarde\",\"letter\":\"F\",\"color\":\"AMBER\"}")).andExpect(status().isCreated());
        String presentId = statusId(mvc, "PRESENT");
        String absentId = statusId(mvc, "ABSENT");
        String lateId = statusId(mvc, "SE_FUE_TARDE");
        String path = BASE + "/attendance/classes/" + createClass(mvc, null) + "/records";

        // A complementary status cannot be the mark.
        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\""
                        + lateId + "\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("STATUS_NOT_AVAILABLE")));
        // Present or absent cannot be a tag.
        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\""
                        + presentId + "\",\"tag_ids\":[\"" + absentId + "\"]}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("TAG_NOT_AVAILABLE")));
        // The note has a limit.
        mvc.perform(jsonBody(put(path), "{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\""
                        + presentId + "\",\"observation\":\"" + "x".repeat(201) + "\"}]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("OBSERVATION_TOO_LONG")));
    }

    @Test
    void history_without_classes_has_no_percent_and_nobody_flagged() throws Exception {
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);

        professor().perform(get(url("/history")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.classes_given", is(0)))
                .andExpect(jsonPath("$.summary.flagged_count", is(0)))
                .andExpect(jsonPath("$.summary.average_attendance_percent", nullValue()))
                .andExpect(jsonPath("$.students[0].attendance_percent", nullValue()))
                .andExpect(jsonPath("$.students[0].flagged", is(false)));
    }

    @Test
    void a_student_reads_only_the_own_history() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        UUID bruno = student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);
        String presentId = statusId(mvc, "PRESENT");
        for (int i = 0; i < 2; i++) {
            String classId = createClass(mvc, LocalDate.now(attendanceClock).minusDays(i).toString());
            saveRecords(mvc, classId, ana, presentId);
            if (i == 0) {
                saveRecords(mvc, classId, bruno, presentId);
            }
        }

        as("STUDENT", bruno).perform(get(url("/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classes", hasSize(2)))
                .andExpect(jsonPath("$.statuses", hasSize(2)))
                .andExpect(jsonPath("$.status_by_class.*", hasSize(1)))
                .andExpect(jsonPath("$.classes_given", is(2)))
                .andExpect(jsonPath("$.absences", is(1.0)))
                .andExpect(jsonPath("$.attendance_percent", is(50.0)))
                .andExpect(jsonPath("$.flagged", is(false)))
                .andExpect(jsonPath("$.students").doesNotExist());
    }

    @Test
    void the_own_history_rejects_staff_and_students_outside_the_cohort() throws Exception {
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);

        professor().perform(get(url("/me"))).andExpect(status().isForbidden());
        as("STUDENT", UUID.randomUUID()).perform(get(url("/me"))).andExpect(status().isForbidden());
    }

    @Test
    void a_null_tag_is_a_bad_request_and_not_a_server_error() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String classId = createClass(mvc, null);
        String request = "{\"records\":[{\"student_id\":\"" + ana + "\",\"status_id\":\""
                + statusId(mvc, "PRESENT") + "\",\"tag_ids\":[null]}]}";

        mvc.perform(jsonBody(put(BASE + "/attendance/classes/" + classId + "/records"), request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("TAG_NOT_AVAILABLE")));
    }

    // ---------------------------------------------------------------- ranking

    @Test
    void the_ranking_orders_by_percent_and_equal_percents_share_the_position() throws Exception {
        MockMvc mvc = professor();
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        UUID bruno = student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);
        UUID carla = student("L3", "Carla", "Paz", EnrollmentStatus.VALIDATED);
        String presentId = statusId(mvc, "PRESENT");

        // 2 classes. Ana was present in both; Bruno and Carla in one.
        for (int i = 0; i < 2; i++) {
            String classId = createClass(mvc, LocalDate.now(attendanceClock).minusDays(i).toString());
            saveRecords(mvc, classId, ana, presentId);
            if (i == 0) {
                saveRecords(mvc, classId, bruno, presentId);
                saveRecords(mvc, classId, carla, presentId);
            }
        }

        mvc.perform(get(url("/ranking")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classes_given", is(2)))
                .andExpect(jsonPath("$.entries", hasSize(3)))
                .andExpect(jsonPath("$.entries[0].full_name", is("Ana Lopez")))
                .andExpect(jsonPath("$.entries[0].position", is(1)))
                .andExpect(jsonPath("$.entries[0].attendance_percent", is(100.0)))
                .andExpect(jsonPath("$.entries[1].full_name", is("Bruno Diaz")))
                .andExpect(jsonPath("$.entries[1].position", is(2)))
                .andExpect(jsonPath("$.entries[2].full_name", is("Carla Paz")))
                .andExpect(jsonPath("$.entries[2].position", is(2)))
                .andExpect(jsonPath("$.entries[2].attendance_percent", is(50.0)));
    }

    @Test
    void the_ranking_is_the_same_for_a_student_of_the_cohort() throws Exception {
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        UUID bruno = student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);
        MockMvc mvc = professor();
        saveRecords(mvc, createClass(mvc, null), ana, statusId(mvc, "PRESENT"));

        as("STUDENT", bruno).perform(get(url("/ranking")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries", hasSize(2)))
                .andExpect(jsonPath("$.entries[0].student_id", is(ana.toString())))
                .andExpect(jsonPath("$.entries[1].student_id", is(bruno.toString())));
    }

    @Test
    void the_ranking_without_classes_has_no_percent_and_everybody_shares_the_first_place() throws Exception {
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        student("L2", "Bruno", "Diaz", EnrollmentStatus.VALIDATED);

        professor().perform(get(url("/ranking")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classes_given", is(0)))
                .andExpect(jsonPath("$.entries[0].full_name", is("Ana Lopez")))
                .andExpect(jsonPath("$.entries[0].position", is(1)))
                .andExpect(jsonPath("$.entries[0].attendance_percent", nullValue()))
                .andExpect(jsonPath("$.entries[1].position", is(1)));
    }

    @Test
    void the_ranking_rejects_outsiders_and_students_that_are_not_in_the_roster() throws Exception {
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);

        as("STUDENT", UUID.randomUUID()).perform(get(url("/ranking"))).andExpect(status().isForbidden());
        as("PROFESSOR", UUID.randomUUID()).perform(get(url("/ranking"))).andExpect(status().isForbidden());
    }

    @Test
    void a_student_still_reads_the_own_history_and_the_ranking_of_an_archived_cohort() throws Exception {
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        MockMvc mvc = professor();
        saveRecords(mvc, createClass(mvc, null), ana, statusId(mvc, "PRESENT"));
        cohort.setStatus(CohortStatus.ARCHIVED);

        as("STUDENT", ana).perform(get(url("/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance_percent", is(100.0)));
        as("STUDENT", ana).perform(get(url("/ranking")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries", hasSize(1)));
    }

    // ---------------------------------------------------------------- authorization

    @Test
    void archived_cohorts_reject_writes_but_can_be_read() throws Exception {
        MockMvc mvc = professor();
        student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String classId = createClass(mvc, null);
        String presentId = statusId(mvc, "PRESENT");
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        mvc.perform(jsonBody(post(url("/classes")), "{\"method\":\"MANUAL\"}")).andExpect(status().isConflict());
        mvc.perform(jsonBody(post(url("/statuses")),
                        "{\"name\":\"Tarde\",\"letter\":\"T\",\"color\":\"AMBER\",\"value\":0.5}"))
                .andExpect(status().isConflict());
        mvc.perform(jsonBody(patch(url("/statuses/" + presentId)), "{\"name\":\"Otro\"}"))
                .andExpect(status().isConflict());
        mvc.perform(jsonBody(put(BASE + "/attendance/classes/" + classId + "/records"), "{\"records\":[]}"))
                .andExpect(status().isConflict());
        mvc.perform(get(url("/settings"))).andExpect(status().isOk());
        mvc.perform(get(url("/history"))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/attendance/classes/" + classId)).andExpect(status().isOk());
    }

    @Test
    void read_only_professors_read_but_cannot_write() throws Exception {
        String classId = createClass(professor(), null);
        MockMvc readOnly = as("PROFESSOR", READ_ONLY_ID);
        String settingsBody = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + ""
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25}";

        readOnly.perform(get(url("/settings"))).andExpect(status().isOk());
        readOnly.perform(get(url("/classes"))).andExpect(status().isOk());
        readOnly.perform(get(url("/history"))).andExpect(status().isOk());
        readOnly.perform(get(BASE + "/attendance/classes/" + classId)).andExpect(status().isOk());
        readOnly.perform(jsonBody(put(url("/settings")), settingsBody)).andExpect(status().isForbidden());
        readOnly.perform(jsonBody(post(url("/classes")), "{\"method\":\"MANUAL\"}")).andExpect(status().isForbidden());
        readOnly.perform(jsonBody(put(BASE + "/attendance/classes/" + classId + "/records"), "{\"records\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void students_and_outsiders_cannot_use_the_staff_endpoints() throws Exception {
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String classId = createClass(professor(), null);

        as("STUDENT", ana).perform(get(url("/settings"))).andExpect(status().isForbidden());
        as("STUDENT", ana).perform(get(BASE + "/attendance/classes/" + classId)).andExpect(status().isForbidden());
        as("ADMIN", UUID.randomUUID()).perform(get(url("/settings"))).andExpect(status().isForbidden());
        // A professor that is not assigned to this cohort.
        as("PROFESSOR", UUID.randomUUID()).perform(get(url("/settings"))).andExpect(status().isForbidden());
        as("PROFESSOR", UUID.randomUUID()).perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(status().isForbidden());
    }

    @Test
    void an_enrolled_student_without_a_professor_assignment_cannot_write_attendance() throws Exception {
        UUID ana = student("L1", "Ana", "Lopez", EnrollmentStatus.VALIDATED);
        String classId = createClass(professor(), null);
        String presentId = statusId(professor(), "PRESENT");
        String classPath = BASE + "/attendance/classes/" + classId;
        // legacyRoles lets STUDENT through for student TAs; the cohort write check is what stops this student.
        MockMvc student = as("STUDENT", ana);

        student.perform(jsonBody(put(url("/settings")), "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25}")).andExpect(status().isForbidden());
        student.perform(jsonBody(post(url("/statuses")),
                "{\"name\":\"Tarde\",\"letter\":\"t\",\"color\":\"AMBER\",\"value\":0.5}"))
                .andExpect(status().isForbidden());
        student.perform(jsonBody(patch(url("/statuses/" + presentId)), "{\"active\":false}"))
                .andExpect(status().isForbidden());
        student.perform(delete(url("/statuses/" + presentId))).andExpect(status().isForbidden());
        student.perform(jsonBody(post(url("/classes")), "{\"method\":\"MANUAL\"}")).andExpect(status().isForbidden());
        student.perform(jsonBody(put(classPath + "/records"), "{\"records\":[]}")).andExpect(status().isForbidden());
        student.perform(jsonBody(put(url("/students/" + ana + "/observation")), "{\"observation\":\"Yo\"}"))
                .andExpect(status().isForbidden());
        student.perform(post(classPath + "/close")).andExpect(status().isForbidden());
        student.perform(post(classPath + "/reopen")).andExpect(status().isForbidden());
        student.perform(jsonBody(post(classPath + "/alerts/" + UUID.randomUUID() + "/resolve"),
                "{\"action\":\"CONFIRM_PRESENT\"}")).andExpect(status().isForbidden());
    }

    @Test
    void a_manager_without_assignment_cannot_manage_any_cohort() throws Exception {
        MockMvc unassignedManager = as("GESTOR", UUID.randomUUID());

        unassignedManager.perform(get(url("/settings"))).andExpect(status().isForbidden());
        unassignedManager.perform(jsonBody(post(url("/classes")), "{\"method\":\"MANUAL\"}"))
                .andExpect(status().isForbidden());
    }
}
