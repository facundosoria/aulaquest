package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.UsersDeviceSignalsClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitPass;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScanner;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitPassRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitScannerRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exit QR classes: a logged-in student shows a personal pass, and the professor or a phone the
 * professor enabled scans it and sets the student present.
 */
@SpringBootTest
@Transactional
class AttendanceExitApiControllerTest {

    private static final String BASE = "/api/course";

    private static final UUID PROFESSOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000002");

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

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @Autowired
    private AttendanceExitPassRepository passRepository;

    @Autowired
    private AttendanceExitScannerRepository scannerRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private UsersProfileClient usersProfileClient;

    @MockitoBean
    private UsersDeviceSignalsClient deviceSignalsClient;

    private final JsonMapper json = JsonMapper.builder().build();

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Base Course", "Desc"));
        cohort = courseCohortRepository.save(new CourseCohort(base, LocalDate.now(), LocalDate.now().plusMonths(4)));
        professorRepository.save(new CourseCohortProfessor(cohort, PROFESSOR_ID, CohortProfessorRole.PROFESSOR));
    }

    // ------------------------------------------------------------------ helpers

    private MockMvc professor() {
        return user(PROFESSOR_ID, "PROFESSOR");
    }

    private MockMvc student(UUID studentId) {
        return user(studentId, "STUDENT");
    }

    private MockMvc user(UUID userId, String roles) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", roles))
                .build();
    }

    private MockMvc anonymous() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    private UUID enroll(String number) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .institutionalEmail(number + "@frc.utn.edu.ar").firstName("Alumno").lastName(number)
                .active(true).build());
        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(EnrollmentStatus.VALIDATED).active(true).build());
        return studentId;
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String openClass(String method) throws Exception {
        MvcResult result = professor().perform(json(post(BASE + "/course-cohorts/" + cohort.getId()
                        + "/attendance/classes"), "{\"method\":\"" + method + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.method", is(method)))
                .andReturn();
        return body(result).get("id").asText();
    }

    private String classUrl(String classId) {
        return BASE + "/attendance/classes/" + classId;
    }

    private String issuePass(UUID studentId, String classId) throws Exception {
        return body(student(studentId).perform(post(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isOk()).andReturn()).get("pass").asText();
    }

    private JsonNode enableScanner(String classId) throws Exception {
        return body(professor().perform(post(classUrl(classId) + "/exit-scanners"))
                .andExpect(status().isCreated()).andReturn());
    }

    private MockHttpServletRequestBuilder pairRequest(String classId, String code) {
        return json(post(BASE + "/public/attendance/exit-scanner-pairings"),
                "{\"class_id\":\"" + classId + "\",\"code\":\"" + code + "\"}");
    }

    private Cookie pair(String classId) throws Exception {
        String code = enableScanner(classId).get("pairing_code").asText();
        MvcResult result = anonymous().perform(pairRequest(classId, code))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie("fu_xsc");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private String passUrl(String pass) {
        return BASE + "/public/attendance/exit-scanner/passes/" + pass;
    }

    private String absentStatusId() throws Exception {
        return statusId("ABSENT");
    }

    private String statusId(String code) throws Exception {
        JsonNode settings = body(professor().perform(get(BASE + "/course-cohorts/" + cohort.getId()
                + "/attendance/settings")).andExpect(status().isOk()).andReturn());
        for (JsonNode node : settings.get("statuses")) {
            if (code.equals(node.get("code").asText())) {
                return node.get("id").asText();
            }
        }
        throw new AssertionError(code + " status not found");
    }

    // ------------------------------------------------------------------ the existing methods stay as they are

    @Test
    void an_exit_class_does_not_use_the_rotating_qr() throws Exception {
        String classId = openClass("QR_EXIT");

        professor().perform(get(classUrl(classId) + "/qr"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("NOT_A_QR_CLASS")));
    }

    @Test
    void an_exit_class_is_closed_and_reopened_with_the_existing_endpoints() throws Exception {
        String classId = openClass("QR_EXIT");

        professor().perform(post(classUrl(classId) + "/close"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CLOSED")));
        professor().perform(post(classUrl(classId) + "/reopen"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("OPEN")));
    }

    @Test
    void a_manual_class_still_cannot_be_closed_like_a_qr_class() throws Exception {
        String classId = openClass("MANUAL");

        professor().perform(post(classUrl(classId) + "/close"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("NOT_A_QR_CLASS")));
    }

    // ------------------------------------------------------------------ pass of the student

    @Test
    void a_logged_in_student_gets_a_pass_that_registers_nothing() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");

        student(studentId).perform(post(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.class_id", is(classId)))
                .andExpect(jsonPath("$.class_status", is("OPEN")))
                .andExpect(jsonPath("$.registered", is(false)));
        assertThat(passRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();
    }

    @Test
    void asking_again_returns_the_same_pass() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");

        String first = issuePass(studentId, classId);
        String second = issuePass(studentId, classId);

        assertThat(first).matches("^[0-9a-f]{32}$").isEqualTo(second);
        student(studentId).perform(get(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pass", is(first)));
    }

    @Test
    void reading_a_pass_that_was_never_asked_for_is_not_found() throws Exception {
        String classId = openClass("QR_EXIT");

        student(enroll("L1")).perform(get(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("PASS_NOT_FOUND")));
    }

    @Test
    void only_students_of_the_cohort_get_a_pass() throws Exception {
        String classId = openClass("QR_EXIT");

        student(UUID.randomUUID()).perform(post(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isForbidden());
    }

    @Test
    void a_closed_class_gives_no_new_pass_but_keeps_the_existing_ones() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID withPass = enroll("L1");
        String pass = issuePass(withPass, classId);
        professor().perform(post(classUrl(classId) + "/close")).andExpect(status().isOk());

        student(enroll("L2")).perform(post(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("CLASS_CLOSED")));
        student(withPass).perform(get(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pass", is(pass)))
                .andExpect(jsonPath("$.class_status", is("CLOSED")));
    }

    @Test
    void a_qr_class_gives_no_exit_pass() throws Exception {
        String classId = openClass("QR");

        student(enroll("L1")).perform(post(classUrl(classId) + "/exit-pass"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("NOT_AN_EXIT_CLASS")));
    }

    // ------------------------------------------------------------------ phones enabled by the professor

    @Test
    void the_professor_gets_a_single_use_code_that_the_list_never_shows() throws Exception {
        String classId = openClass("QR_EXIT");

        JsonNode created = enableScanner(classId);

        assertThat(created.get("pairing_code").asText()).matches("^[0-9a-f]{32}$");
        assertThat(created.get("expires_in_seconds").asInt()).isEqualTo(120);
        assertThat(created.get("scanner").get("number").asInt()).isEqualTo(1);
        String list = professor().perform(get(classUrl(classId) + "/exit-scanners"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status", is("PENDING")))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain(created.get("pairing_code").asText());
        AttendanceExitScanner stored = scannerRepository.findAll().get(0);
        assertThat(stored.getPairingCodeHash()).isNotEqualTo(created.get("pairing_code").asText());
    }

    @Test
    void the_phone_that_scans_the_code_is_enabled_with_a_secure_cookie() throws Exception {
        String classId = openClass("QR_EXIT");

        Cookie cookie = pair(classId);

        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/api/course/public/attendance");
        anonymous().perform(get(BASE + "/public/attendance/exit-scanner").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.class_id", is(classId)))
                .andExpect(jsonPath("$.number", is(1)));
        professor().perform(get(classUrl(classId) + "/exit-scanners"))
                .andExpect(jsonPath("$[0].status", is("ENABLED")));
        assertThat(scannerRepository.findAll().get(0).getCredentialHash()).isNotEqualTo(cookie.getValue());
    }

    @Test
    void a_code_enables_one_phone_only() throws Exception {
        String classId = openClass("QR_EXIT");
        String code = enableScanner(classId).get("pairing_code").asText();
        anonymous().perform(pairRequest(classId, code)).andExpect(status().isOk());

        anonymous().perform(pairRequest(classId, code))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("PAIRING_CODE_INVALID")));
    }

    @Test
    void a_wrong_or_expired_code_enables_nothing() throws Exception {
        String classId = openClass("QR_EXIT");
        String otherClassId = openClass("QR_EXIT");
        String code = enableScanner(classId).get("pairing_code").asText();

        anonymous().perform(pairRequest(otherClassId, code))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("PAIRING_CODE_INVALID")));
        anonymous().perform(pairRequest(classId, "0123456789abcdef0123456789abcdef"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("PAIRING_CODE_INVALID")));

        AttendanceExitScanner scanner = scannerRepository.findAll().get(0);
        scanner.setPairingExpiresAt(LocalDateTime.now().minusMinutes(1));
        scannerRepository.saveAndFlush(scanner);
        anonymous().perform(pairRequest(classId, code))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("PAIRING_CODE_INVALID")));
    }

    @Test
    void the_professor_enables_as_many_phones_as_needed() throws Exception {
        String classId = openClass("QR_EXIT");
        String pass = issuePass(enroll("L1"), classId);

        Cookie first = pair(classId);
        Cookie second = pair(classId);

        anonymous().perform(get(passUrl(pass)).cookie(first)).andExpect(status().isOk());
        anonymous().perform(get(passUrl(pass)).cookie(second)).andExpect(status().isOk());
        professor().perform(get(classUrl(classId) + "/exit-scanners"))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[1].number", is(2)));
    }

    @Test
    void a_removed_phone_can_no_longer_scan() throws Exception {
        String classId = openClass("QR_EXIT");
        String pass = issuePass(enroll("L1"), classId);
        Cookie cookie = pair(classId);
        String scannerId = scannerRepository.findAll().get(0).getId().toString();

        professor().perform(delete(classUrl(classId) + "/exit-scanners/" + scannerId))
                .andExpect(status().isNoContent());

        anonymous().perform(get(passUrl(pass)).cookie(cookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("SCANNER_NOT_ENABLED")));
        professor().perform(get(classUrl(classId) + "/exit-scanners"))
                .andExpect(jsonPath("$[0].status", is("REVOKED")));
    }

    @Test
    void a_phone_without_credential_cannot_scan() throws Exception {
        String classId = openClass("QR_EXIT");
        String pass = issuePass(enroll("L1"), classId);

        anonymous().perform(get(passUrl(pass)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("SCANNER_NOT_ENABLED")));
        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(new Cookie("fu_xsc", "forged")))
                .andExpect(status().isForbidden());
    }

    @Test
    void only_staff_of_the_cohort_enables_phones() throws Exception {
        String classId = openClass("QR_EXIT");

        student(enroll("L1")).perform(post(classUrl(classId) + "/exit-scanners")).andExpect(status().isForbidden());
        user(UUID.randomUUID(), "PROFESSOR").perform(post(classUrl(classId) + "/exit-scanners"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ scanning at the door

    @Test
    void the_phone_sees_name_number_and_photo_without_registering_anything() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");
        String pass = issuePass(studentId, classId);
        when(usersProfileClient.fetchProfile(eq(studentId.toString()), any(UUID.class)))
                .thenReturn(Map.of("avatar_url", "https://photos.example/l1.png"));

        anonymous().perform(get(passUrl(pass)).cookie(pair(classId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id", is(studentId.toString())))
                .andExpect(jsonPath("$.full_name", is("Alumno L1")))
                .andExpect(jsonPath("$.student_number", is("L1")))
                .andExpect(jsonPath("$.avatar_url", is("https://photos.example/l1.png")))
                .andExpect(jsonPath("$.registered", is(false)));
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();
    }

    @Test
    void redeeming_a_pass_sets_the_student_present_once() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");
        String pass = issuePass(studentId, classId);
        Cookie cookie = pair(classId);

        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registered", is(true)));
        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(cookie)).andExpect(status().isOk());

        List<AttendanceRecord> records = recordRepository.findByClassSessionId(UUID.fromString(classId));
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getMethod().name()).isEqualTo("QR_EXIT");
        assertThat(records.get(0).getMarkedBy().name()).isEqualTo("PROFESSOR");
        assertThat(records.get(0).getCreatedUser()).isEqualTo(PROFESSOR_ID);
        AttendanceExitPass stored = passRepository.findByToken(pass).orElseThrow();
        assertThat(stored.getRedeemedBy()).isEqualTo(PROFESSOR_ID);
        assertThat(stored.getRedeemedScannerId()).isEqualTo(scannerRepository.findAll().get(0).getId());
        student(studentId).perform(get(classUrl(classId) + "/exit-pass"))
                .andExpect(jsonPath("$.registered", is(true)));
    }

    @Test
    void a_pass_of_another_class_is_not_found() throws Exception {
        String classId = openClass("QR_EXIT");
        String otherClassId = openClass("QR_EXIT");
        String pass = issuePass(enroll("L1"), otherClassId);

        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(pair(classId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("PASS_NOT_FOUND")));
    }

    @Test
    void a_pass_does_not_override_a_status_the_professor_already_set() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");
        String pass = issuePass(studentId, classId);
        professor().perform(json(put(classUrl(classId) + "/records"),
                        "{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\"" + absentStatusId()
                                + "\"}]}"))
                .andExpect(status().isOk());

        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(pair(classId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("ATTENDANCE_ALREADY_SET")));
    }

    @Test
    void a_closed_class_redeems_no_pass() throws Exception {
        String classId = openClass("QR_EXIT");
        String pass = issuePass(enroll("L1"), classId);
        Cookie cookie = pair(classId);
        professor().perform(post(classUrl(classId) + "/close")).andExpect(status().isOk());

        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(cookie))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("CLASS_CLOSED")));
    }

    @Test
    void the_professor_follows_who_got_a_pass_and_who_already_left() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID leaving = enroll("L1");
        UUID staying = enroll("L2");
        String pass = issuePass(leaving, classId);
        issuePass(staying, classId);
        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(pair(classId))).andExpect(status().isOk());

        professor().perform(get(classUrl(classId) + "/exit-passes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issued", is(2)))
                .andExpect(jsonPath("$.redeemed", is(1)))
                .andExpect(jsonPath("$.pending", hasSize(1)))
                .andExpect(jsonPath("$.pending[0].student_id", is(staying.toString())));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void the_phone_scans_without_the_organization_header_like_behind_the_gateway() throws Exception {
        // Without the test transaction each request opens and closes its own session, as in
        // production, so a lazy read outside a transaction fails here as it would there.
        try {
            String classId = openClass("QR_EXIT");
            String pass = issuePass(enroll("L1"), classId);
            String code = enableScanner(classId).get("pairing_code").asText();
            // Production requires an organization on every request; the phone has no session, so
            // the gateway sends none and the class has to tell it.
            OrganizationScope.setRequireContext(true);
            Cookie cookie = anonymous().perform(pairRequest(classId, code))
                    .andExpect(status().isOk()).andReturn().getResponse().getCookie("fu_xsc");

            anonymous().perform(get(passUrl(pass)).cookie(cookie))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.student_number", is("L1")))
                    .andExpect(jsonPath("$.registered", is(false)));
            anonymous().perform(post(passUrl(pass) + "/redemption").cookie(cookie))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.registered", is(true)));
        } finally {
            OrganizationScope.setRequireContext(false);
            // The rows are committed and later classes share the database.
            removeCommittedCohort();
        }
    }

    private void removeCommittedCohort() {
        UUID cohortId = cohort.getId();
        UUID baseId = cohort.getCourseBase().getId();
        UUID institutionId = cohort.getCourseBase().getInstitution().getId();
        String sessions = " WHERE class_session_id IN (SELECT id FROM class_session WHERE course_cohort_id = ?)";
        for (String table : List.of("attendance_exit_pass", "attendance_exit_scanner", "attendance_record",
                "attendance_alert")) {
            jdbc.update("DELETE FROM " + table + sessions, cohortId);
        }
        jdbc.update("DELETE FROM attendance_alert_rule WHERE settings_id IN "
                + "(SELECT id FROM attendance_settings WHERE course_cohort_id = ?)", cohortId);
        for (String table : List.of("class_session", "attendance_absence_alert_state", "attendance_status",
                "attendance_settings", "enrollment", "student_roster", "course_cohort_professor")) {
            jdbc.update("DELETE FROM " + table + " WHERE course_cohort_id = ?", cohortId);
        }
        jdbc.update("DELETE FROM course_cohort WHERE id = ?", cohortId);
        jdbc.update("DELETE FROM course_base WHERE id = ?", baseId);
        jdbc.update("DELETE FROM institution WHERE id = ?", institutionId);
    }

    @Test
    void a_student_marked_by_hand_is_not_waiting_at_the_exit() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");
        String pass = issuePass(studentId, classId);
        professor().perform(json(put(classUrl(classId) + "/records"),
                        "{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\""
                                + statusId("PRESENT") + "\"}]}"))
                .andExpect(status().isOk());

        professor().perform(get(classUrl(classId) + "/exit-passes"))
                .andExpect(jsonPath("$.issued", is(1)))
                .andExpect(jsonPath("$.redeemed", is(0)))
                .andExpect(jsonPath("$.pending", hasSize(0)));
        // Scanning the pass later keeps the mark of the professor and adds nothing.
        anonymous().perform(post(passUrl(pass) + "/redemption").cookie(pair(classId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registered", is(true)));
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);
    }

    @Test
    void the_professor_marks_by_hand_in_an_exit_class_even_after_closing_it() throws Exception {
        String classId = openClass("QR_EXIT");
        UUID studentId = enroll("L1");
        professor().perform(post(classUrl(classId) + "/close")).andExpect(status().isOk());

        professor().perform(json(put(classUrl(classId) + "/records"),
                        "{\"records\":[{\"student_id\":\"" + studentId + "\",\"status_id\":\""
                                + statusId("PRESENT") + "\"}]}"))
                .andExpect(status().isOk());

        List<AttendanceRecord> records = recordRepository.findByClassSessionId(UUID.fromString(classId));
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getMethod().name()).isEqualTo("QR_EXIT");
        assertThat(records.get(0).getMarkedBy().name()).isEqualTo("PROFESSOR");
    }

    @Test
    void a_malformed_pass_is_rejected() throws Exception {
        String classId = openClass("QR_EXIT");

        anonymous().perform(get(passUrl("not-a-pass")).cookie(pair(classId))).andExpect(status().isBadRequest());
    }
}
