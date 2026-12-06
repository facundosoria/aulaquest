package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.UsersDeviceSignalsClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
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
import ar.edu.utn.frc.tup.p4.repositories.AttendanceAlertRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class AttendanceQrApiControllerTest {

    private static final String BASE = "/api/course";

    private static final UUID PROFESSOR_ID = UUID.fromString("7a1f4c10-0000-4000-8000-000000000001");

    private static final String TEACHER_IP = "200.10.10.1";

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
    private AttendanceAlertRepository alertRepository;

    @Autowired
    private ClassSessionRepository classRepository;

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

    private MockMvc professor() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Forwarded-For", TEACHER_IP))
                .build();
    }

    private MockMvc student(UUID studentId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", studentId.toString())
                        .header("X-User-Roles", "STUDENT"))
                .build();
    }

    private MockMvc anonymous() {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    private UUID enroll(String number, EnrollmentStatus status) {
        UUID studentId = UUID.randomUUID();
        rosterRepository.save(StudentRoster.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .institutionalEmail(number + "@frc.utn.edu.ar").firstName("Alumno").lastName(number)
                .active(true).build());
        enrollmentRepository.save(Enrollment.builder()
                .courseCohort(cohort).studentId(studentId).studentNumber(number)
                .enrollmentType("ROSTER_MATCH").status(status).active(true).build());
        return studentId;
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String openQrClass(MockMvc professor) throws Exception {
        MvcResult result = professor.perform(json(post(BASE + "/course-cohorts/" + cohort.getId()
                        + "/attendance/classes"), "{\"method\":\"QR\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.method", is("QR")))
                .andExpect(jsonPath("$.status", is("OPEN")))
                .andReturn();
        return body(result).get("id").asText();
    }

    private String token(MockMvc professor, String classId) throws Exception {
        MvcResult result = professor.perform(get(BASE + "/attendance/classes/" + classId + "/qr"))
                .andExpect(status().isOk()).andReturn();
        return body(result).get("token").asText();
    }

    private Cookie claim(String classId, String token, String ip) throws Exception {
        MvcResult result = anonymous().perform(json(post(BASE + "/public/attendance/claims")
                        .header("X-Forwarded-For", ip),
                        "{\"class_id\":\"" + classId + "\",\"token\":\"" + token + "\"}"))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("fu_att");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private MockHttpServletRequestBuilder confirm(Cookie ticket, String ip) {
        return post(BASE + "/attendance/confirm").cookie(ticket).header("X-Forwarded-For", ip);
    }

    private static final String DEVICE_ID = "0f8fad5b-d9cb-469f-a165-70867728950e";

    private static final String SESSION_ID = "9eefdffb-436f-4f37-9610-acdd125ce00d";

    private MockHttpServletRequestBuilder confirmFromDevice(Cookie ticket) {
        return confirm(ticket, TEACHER_IP).cookie(new Cookie("fu_did", DEVICE_ID)).header("X-Session-Id", SESSION_ID);
    }

    private void usersSays(int known, boolean knownForStudent, List<UUID> usedByOthers, List<UUID> sharedInClass) {
        when(deviceSignalsClient.fetch(any())).thenReturn(Optional.of(new DeviceSignalsResponseDto(
                known, knownForStudent, usedByOthers, sharedInClass, !usedByOthers.isEmpty(),
                Instant.now().minusSeconds(3600))));
    }

    // ------------------------------------------------------------------ QR code

    @Test
    void a_qr_class_stores_a_secret_and_the_network_of_the_professor_but_never_returns_them() throws Exception {
        MockMvc professor = professor();

        String classId = openQrClass(professor);

        var stored = classRepository.findById(UUID.fromString(classId)).orElseThrow();
        assertThat(stored.getQrSecret()).hasSize(32);
        assertThat(stored.getTeacherIp()).isEqualTo(TEACHER_IP);
        String response = professor.perform(get(BASE + "/attendance/classes/" + classId))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("secret").doesNotContain("teacher_ip").doesNotContain(TEACHER_IP);
    }

    @Test
    void the_professor_gets_the_current_token_and_its_lifetime() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);

        professor.perform(get(BASE + "/attendance/classes/" + classId + "/qr"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.expires_in_seconds").isNumber());
    }

    @Test
    void a_manual_class_has_no_code() throws Exception {
        MockMvc professor = professor();
        MvcResult manual = professor.perform(json(post(BASE + "/course-cohorts/" + cohort.getId()
                        + "/attendance/classes"), "{\"method\":\"MANUAL\"}")).andReturn();

        professor.perform(get(BASE + "/attendance/classes/" + body(manual).get("id").asText() + "/qr"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("NOT_A_QR_CLASS")));
    }

    // ------------------------------------------------------------------ scan and confirm

    @Test
    void scanning_registers_nothing_and_confirming_registers_once() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);

        assertThat(ticket.isHttpOnly()).isTrue();
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();

        student(studentId).perform(get(BASE + "/attendance/claim").cookie(ticket))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.class_id", is(classId)))
                .andExpect(jsonPath("$.registered", is(false)));
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();

        student(studentId).perform(confirm(ticket, TEACHER_IP))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registered", is(true)));
        // Confirming again returns the record without error and without a second row.
        student(studentId).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isOk());

        List<AttendanceRecord> records = recordRepository.findByClassSessionId(UUID.fromString(classId));
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getStudentId()).isEqualTo(studentId);
        assertThat(records.get(0).getMethod().name()).isEqualTo("QR");
        assertThat(records.get(0).getMarkedBy().name()).isEqualTo("STUDENT");
        assertThat(alertRepository.findAll()).isEmpty();
    }

    @Test
    void a_wrong_or_missing_token_is_rejected() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);

        anonymous().perform(json(post(BASE + "/public/attendance/claims"),
                        "{\"class_id\":\"" + classId + "\",\"token\":\"0000000000000000\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("TOKEN_EXPIRED")));
        anonymous().perform(json(post(BASE + "/public/attendance/claims"),
                        "{\"class_id\":\"" + UUID.randomUUID() + "\",\"token\":\"0000000000000000\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("TOKEN_EXPIRED")));
    }

    @Test
    void confirming_needs_the_ticket() throws Exception {
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);

        student(studentId).perform(post(BASE + "/attendance/confirm"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("TICKET_INVALID")));
        student(studentId).perform(post(BASE + "/attendance/confirm").cookie(new Cookie("fu_att", "forged.value")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code", is("TICKET_INVALID")));
    }

    @Test
    void only_enabled_students_of_the_course_can_confirm() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);
        UUID pending = enroll("L2", EnrollmentStatus.PENDING);

        student(pending).perform(confirm(ticket, TEACHER_IP))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code", is("NOT_IN_ROSTER")));
        student(UUID.randomUUID()).perform(confirm(ticket, TEACHER_IP))
                .andExpect(status().isForbidden());
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).isEmpty();
    }

    @Test
    void staff_cannot_use_the_student_endpoints() throws Exception {
        professor().perform(post(BASE + "/attendance/confirm")).andExpect(status().isForbidden());
    }

    @Test
    void a_closed_class_stops_claims_and_confirmations_until_it_is_reopened() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        String token = token(professor, classId);
        Cookie ticket = claim(classId, token, TEACHER_IP);

        professor.perform(post(BASE + "/attendance/classes/" + classId + "/close"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CLOSED")));

        anonymous().perform(json(post(BASE + "/public/attendance/claims"),
                        "{\"class_id\":\"" + classId + "\",\"token\":\"" + token + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("CLASS_CLOSED")));
        student(studentId).perform(confirm(ticket, TEACHER_IP))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code", is("CLASS_CLOSED")));
        professor.perform(get(BASE + "/attendance/classes/" + classId + "/qr")).andExpect(status().isConflict());

        professor.perform(post(BASE + "/attendance/classes/" + classId + "/reopen"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status", is("OPEN")));
        student(studentId).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isOk());
    }

    @Test
    void a_ticket_of_one_class_is_useless_for_another() throws Exception {
        MockMvc professor = professor();
        String first = openQrClass(professor);
        String second = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(first, token(professor, first), TEACHER_IP);

        student(studentId).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isOk());

        assertThat(recordRepository.findByClassSessionId(UUID.fromString(first))).hasSize(1);
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(second))).isEmpty();
    }

    @Test
    void an_archived_cohort_stops_confirmations() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);
        cohort.setStatus(CohortStatus.ARCHIVED);
        courseCohortRepository.save(cohort);

        student(studentId).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ alerts

    @Test
    void a_confirmation_from_another_network_raises_a_low_alert_but_is_accepted() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), "190.5.5.5");

        student(studentId).perform(confirm(ticket, "190.5.5.5")).andExpect(status().isOk());

        List<AttendanceAlert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).getType().name()).isEqualTo("EXTERNAL_NETWORK");
        assertThat(alerts.get(0).getLevel().name()).isEqualTo("LOW");
        assertThat(alerts.get(0).getNetworkZone().name()).isEqualTo("EXTERNAL");
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);
    }

    @Test
    void a_network_change_between_scan_and_confirmation_raises_a_medium_alert() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);

        student(studentId).perform(confirm(ticket, "190.5.5.5")).andExpect(status().isOk());

        assertThat(alertRepository.findAll()).extracting(alert -> alert.getType().name())
                .containsExactlyInAnyOrder("EXTERNAL_NETWORK", "NETWORK_CHANGED");
    }

    @Test
    void the_live_panel_lists_unresolved_alerts_and_counts_the_hidden_ones() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        enroll("L2", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);
        student(studentId).perform(confirm(ticket, "190.5.5.5")).andExpect(status().isOk());

        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.present", is(1)))
                .andExpect(jsonPath("$.total", is(2)))
                .andExpect(jsonPath("$.class_status", is("OPEN")))
                .andExpect(jsonPath("$.records", hasSize(1)))
                .andExpect(jsonPath("$.alerts", hasSize(2)))
                .andExpect(jsonPath("$.hidden_alerts_count", is(0)));
        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live").param("level", "MEDIUM"))
                .andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].type", is("NETWORK_CHANGED")));

        // Hiding the external network alerts keeps them recorded but out of the panel.
        String settings = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25,\"alert_rules\":"
                + "[{\"type\":\"EXTERNAL_NETWORK\",\"level\":\"LOW\",\"visible\":false}]}";
        professor.perform(json(put(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/settings"), settings))
                .andExpect(status().isOk());

        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live"))
                .andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.hidden_alerts_count", is(1)));
        assertThat(alertRepository.findAll()).hasSize(2);
    }

    @Test
    void confirming_an_alert_keeps_the_record_and_setting_absent_overwrites_it() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID first = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID second = enroll("L2", EnrollmentStatus.VALIDATED);
        Cookie ticket1 = claim(classId, token(professor, classId), TEACHER_IP);
        student(first).perform(confirm(ticket1, "190.5.5.5")).andExpect(status().isOk());
        Cookie ticket2 = claim(classId, token(professor, classId), TEACHER_IP);
        student(second).perform(confirm(ticket2, "190.5.5.6")).andExpect(status().isOk());
        List<AttendanceAlert> alerts = alertRepository.findAll();
        AttendanceAlert firstAlert = alerts.stream().filter(a -> a.getStudentId().equals(first)).findFirst().get();
        AttendanceAlert secondAlert = alerts.stream().filter(a -> a.getStudentId().equals(second)).findFirst().get();

        professor.perform(json(post(BASE + "/attendance/classes/" + classId + "/alerts/" + firstAlert.getId()
                        + "/resolve"), "{\"action\":\"CONFIRM_PRESENT\"}")).andExpect(status().isNoContent());
        professor.perform(json(post(BASE + "/attendance/classes/" + classId + "/alerts/" + secondAlert.getId()
                        + "/resolve"), "{\"action\":\"SET_ABSENT\"}")).andExpect(status().isNoContent());
        professor.perform(json(post(BASE + "/attendance/classes/" + classId + "/alerts/" + secondAlert.getId()
                        + "/resolve"), "{\"action\":\"SET_ABSENT\"}")).andExpect(status().isConflict());

        AttendanceRecord kept = recordRepository
                .findByClassSessionIdAndStudentId(UUID.fromString(classId), first).orElseThrow();
        AttendanceRecord absent = recordRepository
                .findByClassSessionIdAndStudentId(UUID.fromString(classId), second).orElseThrow();
        assertThat(kept.getStatusId()).isNotEqualTo(absent.getStatusId());
        assertThat(absent.getMarkedBy().name()).isEqualTo("PROFESSOR");
        assertThat(alertRepository.findById(firstAlert.getId()).orElseThrow().isResolved()).isTrue();
        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live"))
                .andExpect(jsonPath("$.alerts", hasSize(2)))
                .andExpect(jsonPath("$.present", is(1)));
    }

    @Test
    void a_student_set_absent_by_the_professor_is_not_registered_again_by_scanning() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        student(studentId).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), "190.5.5.5"))
                .andExpect(status().isOk());
        AttendanceAlert alert = alertRepository.findAll().get(0);
        professor.perform(json(post(BASE + "/attendance/classes/" + classId + "/alerts/" + alert.getId()
                + "/resolve"), "{\"action\":\"SET_ABSENT\"}")).andExpect(status().isNoContent());
        UUID absentStatusId = recordRepository
                .findByClassSessionIdAndStudentId(UUID.fromString(classId), studentId).orElseThrow().getStatusId();

        student(studentId).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), "190.5.5.5"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("ATTENDANCE_ALREADY_SET")));

        assertThat(recordRepository.findByClassSessionIdAndStudentId(UUID.fromString(classId), studentId)
                .orElseThrow().getStatusId()).isEqualTo(absentStatusId);
    }

    @Test
    void the_live_panel_shows_the_level_of_the_cohort_rule_without_changing_the_stored_alert() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID studentId = enroll("L1", EnrollmentStatus.VALIDATED);
        student(studentId).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), "190.5.5.5"))
                .andExpect(status().isOk());
        String settings = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25,\"alert_rules\":"
                + "[{\"type\":\"EXTERNAL_NETWORK\",\"level\":\"HIGH\",\"visible\":true}]}";
        professor.perform(json(put(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/settings"), settings))
                .andExpect(status().isOk());

        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live").param("level", "HIGH"))
                .andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].type", is("EXTERNAL_NETWORK")))
                .andExpect(jsonPath("$.alerts[0].level", is("HIGH")));

        assertThat(alertRepository.findAll()).filteredOn(alert -> alert.getType().name().equals("EXTERNAL_NETWORK"))
                .extracting(alert -> alert.getLevel().name()).containsOnly("LOW");
    }

    @Test
    void an_open_qr_class_counts_in_the_history_and_the_student_is_absent_until_they_register() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        enroll("L1", EnrollmentStatus.VALIDATED);
        String history = BASE + "/course-cohorts/" + cohort.getId() + "/attendance/history";

        professor.perform(get(history)).andExpect(jsonPath("$.summary.classes_given", is(1)))
                .andExpect(jsonPath("$.students[0].absences", is(1)));

        professor.perform(post(BASE + "/attendance/classes/" + classId + "/close")).andExpect(status().isOk());
        professor.perform(get(history)).andExpect(jsonPath("$.summary.classes_given", is(1)));
    }

    // ------------------------------------------------------------------ device alerts

    @Test
    void a_device_that_confirmed_another_student_raises_a_high_alert_naming_that_student() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID first = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID second = enroll("L2", EnrollmentStatus.VALIDATED);
        student(first).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), TEACHER_IP))
                .andExpect(status().isOk());
        usersSays(1, false, List.of(first), List.of(first));

        student(second).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registered", is(true)));

        List<AttendanceAlert> alerts = alertRepository.findAll();
        AttendanceAlert shared = alerts.stream().filter(alert -> alert.getType().name().equals("SHARED_DEVICE"))
                .findFirst().orElseThrow();
        assertThat(shared.getLevel().name()).isEqualTo("HIGH");
        assertThat(shared.getStudentId()).isEqualTo(second);
        assertThat(shared.getRelatedStudentId()).isEqualTo(first);
        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(2);
        String live = professor.perform(get(BASE + "/attendance/classes/" + classId + "/live"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alerts[*].type", hasItem("SHARED_DEVICE")))
                .andReturn().getResponse().getContentAsString();
        assertThat(live).doesNotContain(DEVICE_ID);
    }

    @Test
    void the_request_to_users_carries_the_device_the_session_and_only_the_students_already_confirmed()
            throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID first = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID second = enroll("L2", EnrollmentStatus.VALIDATED);
        student(first).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk());

        student(second).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk());

        ArgumentCaptor<DeviceSignalsRequestDto> sent = ArgumentCaptor.forClass(DeviceSignalsRequestDto.class);
        verify(deviceSignalsClient, times(2)).fetch(sent.capture());
        DeviceSignalsRequestDto request = sent.getValue();
        assertThat(request.studentId()).isEqualTo(second);
        assertThat(request.deviceId()).isEqualTo(DEVICE_ID);
        assertThat(request.sessionId()).isEqualTo(SESSION_ID);
        assertThat(request.otherStudentIdsInClass()).containsExactly(first);
    }

    @Test
    void device_alerts_are_stored_even_when_their_level_is_hidden_and_the_panel_counts_them() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID student = enroll("L1", EnrollmentStatus.VALIDATED);
        usersSays(2, false, List.of(), List.of());
        String settings = "{\"entry_mode\":\"KEYS\",\"next_student_key\":\"ArrowDown\","
                + "\"absence_threshold_type\":\"COUNT\",\"absence_threshold_count\":3,"
                + "\"absence_threshold_percent\":25,\"alert_rules\":"
                + "[{\"type\":\"NEW_DEVICE\",\"level\":\"MEDIUM\",\"visible\":false}]}";
        professor.perform(json(put(BASE + "/course-cohorts/" + cohort.getId() + "/attendance/settings"), settings))
                .andExpect(status().isOk());

        student(student).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk());

        assertThat(alertRepository.findAll()).extracting(alert -> alert.getType().name())
                .containsExactly("NEW_DEVICE");
        professor.perform(get(BASE + "/attendance/classes/" + classId + "/live"))
                .andExpect(jsonPath("$.alerts", hasSize(0)))
                .andExpect(jsonPath("$.hidden_alerts_count", is(1)));
    }

    @Test
    void a_user_service_that_cannot_answer_never_stops_the_confirmation() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID student = enroll("L1", EnrollmentStatus.VALIDATED);
        when(deviceSignalsClient.fetch(any())).thenReturn(Optional.empty());

        student(student).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk());

        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);
        assertThat(alertRepository.findAll()).isEmpty();
    }

    @Test
    void the_device_id_is_sent_in_lower_case_and_a_cookie_that_is_not_a_uuid_counts_as_no_device() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID upper = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID invalid = enroll("L2", EnrollmentStatus.VALIDATED);
        usersSays(0, false, List.of(), List.of());

        student(upper).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), TEACHER_IP)
                .cookie(new Cookie("fu_did", DEVICE_ID.toUpperCase())).header("X-Session-Id", SESSION_ID))
                .andExpect(status().isOk());
        student(invalid).perform(confirm(claim(classId, token(professor, classId), TEACHER_IP), TEACHER_IP)
                .cookie(new Cookie("fu_did", "abc")).header("X-Session-Id", SESSION_ID))
                .andExpect(status().isOk());

        ArgumentCaptor<DeviceSignalsRequestDto> sent = ArgumentCaptor.forClass(DeviceSignalsRequestDto.class);
        verify(deviceSignalsClient, times(2)).fetch(sent.capture());
        assertThat(sent.getAllValues().get(0).deviceId()).isEqualTo(DEVICE_ID);
        assertThat(sent.getAllValues().get(1).deviceId()).isNull();
    }

    @Test
    void a_failure_while_raising_device_alerts_never_turns_into_an_error_for_the_student() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID student = enroll("L1", EnrollmentStatus.VALIDATED);
        when(deviceSignalsClient.fetch(any())).thenThrow(new IllegalStateException("boom"));

        student(student).perform(confirmFromDevice(claim(classId, token(professor, classId), TEACHER_IP)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registered", is(true)));

        assertThat(recordRepository.findByClassSessionId(UUID.fromString(classId))).hasSize(1);
    }

    @Test
    void without_a_session_there_is_nothing_to_ask_and_a_repeated_confirmation_does_not_ask_again()
            throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID withoutSession = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID withSession = enroll("L2", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);

        student(withoutSession).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isOk());
        verify(deviceSignalsClient, never()).fetch(any());

        // Only the confirmation that registers the student asks; repeating it asks nothing.
        Cookie ownTicket = claim(classId, token(professor, classId), TEACHER_IP);
        student(withSession).perform(confirmFromDevice(ownTicket)).andExpect(status().isOk());
        student(withSession).perform(confirmFromDevice(ownTicket)).andExpect(status().isOk());
        verify(deviceSignalsClient, times(1)).fetch(any());
    }

    @Test
    void a_ticket_registers_only_one_student_and_each_student_needs_their_own_scan() throws Exception {
        MockMvc professor = professor();
        String classId = openQrClass(professor);
        UUID first = enroll("L1", EnrollmentStatus.VALIDATED);
        UUID second = enroll("L2", EnrollmentStatus.VALIDATED);
        Cookie ticket = claim(classId, token(professor, classId), TEACHER_IP);

        student(first).perform(confirm(ticket, TEACHER_IP)).andExpect(status().isOk());
        student(second).perform(confirm(ticket, TEACHER_IP))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("TICKET_ALREADY_USED")));

        Cookie ownTicket = claim(classId, token(professor, classId), TEACHER_IP);
        student(second).perform(confirm(ownTicket, TEACHER_IP)).andExpect(status().isOk());
    }
}
