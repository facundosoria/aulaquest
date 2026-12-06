package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertEvaluatorService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertBreachTracker;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Regina's tasks (S3-27, S3-28) for HU23.
 * Runs the alert notification flow end to end on PostgreSQL with the real Flyway schema:
 * V37 duration and notification columns, POST /reports/alerts/{id}/notify against the real
 * ManualNoticeService (notice_dispatch rows and outbox events), the cohort roster check,
 * the teacher scope and the rollback of notified_at when the dispatch fails.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("HU23 alert duration and notify endpoint on PostgreSQL (cross-testing Regina S3-27, S3-28)")
class AlertNotifyEndpointsIntegrationTest {

    private static final String COURSE = "CURS-NOTIFY-1";
    private static final String OTHER_COURSE = "CURS-NOTIFY-2";
    private static final String ADMIN_ID = "67457ebe-3edf-5e1e-8f49-2ad7d546374b";
    private static final String PROFESSOR_ID = "54f945ea-466b-5105-976f-6a2bdface92e";
    private static final String NOTIFY_URL = "/api/backoffice/reports/alerts/{id}/notify";
    private static final String THRESHOLDS_URL = "/api/backoffice/reports/alert-thresholds";
    private static final String NOTICE_EVENT = "MANUAL_STUDENT_NOTICE_REQUESTED";
    private static final String APP_ROLE = "alert_notify_app_it";
    private static final String FORBIDDEN_MESSAGE = "Access denied: insufficient permissions";
    private static final String UNAUTHORIZED_MESSAGE = "Missing or invalid credentials";

    private static final UUID STUDENT_FAILED = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STUDENT_PASSING = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID STUDENT_OUTSIDE = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final AlertEvaluatorService alertEvaluatorService;
    private final TransactionTemplate writeTransaction;
    private final AlertBreachTracker alertBreachTracker;
    private final AlertThresholdRepository alertThresholdRepository;

    private MockMvc mockMvc;

    AlertNotifyEndpointsIntegrationTest(final WebApplicationContext webApplicationContext,
                                        final JdbcTemplate jdbcTemplate,
                                        final AlertEvaluatorService alertEvaluatorService,
                                        final PlatformTransactionManager transactionManager,
                                        final AlertBreachTracker alertBreachTracker,
                                        final AlertThresholdRepository alertThresholdRepository) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.alertEvaluatorService = alertEvaluatorService;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.alertBreachTracker = alertBreachTracker;
        this.alertThresholdRepository = alertThresholdRepository;
    }

    @DynamicPropertySource
    static void registerPostgres(final DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        jdbcTemplate.update("DELETE FROM administration.outbox_message WHERE event_type = ?", NOTICE_EVENT);
        jdbcTemplate.update("DELETE FROM reporting.notice_dispatch");
        jdbcTemplate.update("DELETE FROM reporting.alert");
        jdbcTemplate.update("DELETE FROM reporting.alert_threshold");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("DELETE FROM reporting.course_organization");

        registerCourse(COURSE);
        registerCourse(OTHER_COURSE);
        enroll(COURSE, STUDENT_FAILED, 3);
        enroll(COURSE, STUDENT_PASSING, 0);
        enroll(OTHER_COURSE, STUDENT_OUTSIDE, 2);

        when(teacherMembershipPort.isMember(anyString(), anyString(), anyString())).thenReturn(false);
        when(teacherMembershipPort.isMember(eq(COURSE), eq(PROFESSOR_ID),
                eq(TestOrganizations.ORGANIZATION_ID.toString()))).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- S3-27

    @Test
    @DisplayName("S3-27: a threshold created over HTTP stores its duration in the column")
    void createThreshold_validDuration_persistsTheDurationColumn() throws Exception {
        // GIVEN
        final String body = thresholdBody(45);

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID).content(body));

        // THEN
        final MvcResult created = result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.duration_minutes").value(45))
                .andReturn();
        final String thresholdId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertEquals(45, jdbcTemplate.queryForObject(
                "SELECT duration_minutes FROM reporting.alert_threshold WHERE id = ?::uuid",
                Integer.class, thresholdId));
    }

    @Test
    @DisplayName("S3-27: the alert evaluated from a threshold inherits its duration on GET alerts")
    void getAlerts_alertEvaluatedFromThresholdWithDuration_returnsTheInheritedDuration() throws Exception {
        // GIVEN a threshold of 45 minutes created over HTTP and a failure rate that triggers it
        final MvcResult created = mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID)
                        .content(thresholdBody(45)))
                .andExpect(status().isCreated())
                .andReturn();
        final String thresholdId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());

        // The first breach starts the window; a later evaluation must wait for its duration.
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert", Integer.class));
        jdbcTemplate.update("UPDATE reporting.alert_breach SET breach_since = now() - interval '45 minutes' "
                + "WHERE threshold_id = ?::uuid", thresholdId);
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(get("/api/backoffice/reports/alerts"), "ADMIN", ADMIN_ID)
                .param("courseId", COURSE)
                .param("status", "ACTIVE"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].threshold_id").value(thresholdId))
                .andExpect(jsonPath("$[0].duration_minutes").value(45))
                .andExpect(jsonPath("$[0].notified_at").doesNotExist());
    }

    @Test
    @DisplayName("H-10: recovery clears the persisted window before another breach")
    void evaluate_recoveryThenNewBreach_restartsPersistedWindow() throws Exception {
        // GIVEN
        mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID).content(thresholdBody(15)))
                .andExpect(status().isCreated());
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_breach", Integer.class));
        jdbcTemplate.update("UPDATE reporting.alert_breach SET breach_since = now() - interval '30 minutes'");
        jdbcTemplate.update("UPDATE reporting.student_activity_summary SET challenges_failed = 0, "
                + "challenges_passed = 4 WHERE course_id = ?", COURSE);
        // WHEN
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());
        // THEN
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_breach", Integer.class));
        jdbcTemplate.update("UPDATE reporting.student_activity_summary SET challenges_failed = 3, "
                + "challenges_passed = 1 WHERE course_id = ?", COURSE);
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert", Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_breach", Integer.class));
    }

    @Test
    @DisplayName("H-10: changing a global duration clears every course window")
    void updateThreshold_changedDuration_clearsAllCourseWindows() throws Exception {
        // GIVEN
        final String globalBody = thresholdBody(15)
                .replace("\"course_id\": \"" + COURSE + "\"", "\"course_id\": null");
        final MvcResult created = mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID)
                        .content(globalBody))
                .andExpect(status().isCreated()).andReturn();
        final String thresholdId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mockMvc.perform(asUser(post("/api/backoffice/reports/alerts/evaluate"), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk());
        assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_breach", Integer.class));
        // WHEN
        mockMvc.perform(asUser(put(THRESHOLDS_URL + "/" + thresholdId), "ADMIN", ADMIN_ID)
                        .content(globalBody.replace("\"duration_minutes\": 15", "\"duration_minutes\": 30")))
                .andExpect(status().isOk());
        // THEN
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_breach", Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert", Integer.class));
    }

    @Test
    @DisplayName("H-10: a platform window (null course) is resumed, measured and cleared")
    void breachTracker_platformWindow_resumesMeasuresAndClears() {
        // GIVEN a 30-minute threshold without course
        final AlertThreshold threshold = alertThresholdRepository.findById(insertThreshold(null, "FAILURE_RATE"))
                .orElseThrow();

        // WHEN the first breach opens the window, a second one resumes it and a third one finds it elapsed
        final Boolean first = writeTransaction.execute(status -> alertBreachTracker.ready(threshold, null));
        final Boolean resumed = writeTransaction.execute(status -> alertBreachTracker.ready(threshold, null));
        jdbcTemplate.update("UPDATE reporting.alert_breach SET breach_since = now() - interval '30 minutes' "
                + "WHERE threshold_id = ? AND course_id IS NULL", threshold.getId());
        final Boolean elapsed = writeTransaction.execute(status -> alertBreachTracker.ready(threshold, null));
        final Integer windowsBeforeClear = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.alert_breach WHERE threshold_id = ? AND course_id IS NULL",
                Integer.class, threshold.getId());
        writeTransaction.executeWithoutResult(status -> alertBreachTracker.clear(threshold.getId(), null));

        // THEN
        assertEquals(Boolean.FALSE, first);
        assertEquals(Boolean.FALSE, resumed);
        assertEquals(Boolean.TRUE, elapsed);
        assertEquals(1, windowsBeforeClear);
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM reporting.alert_breach WHERE threshold_id = ?", Integer.class, threshold.getId()));
    }

    @ParameterizedTest(name = "{0}: the stored 45 minutes become {2}")
    @MethodSource("durationUpdates")
    @DisplayName("H-10: PUT keeps the duration when the field is absent, clears it on null and applies a value")
    void updateThreshold_durationFieldPresence_appliesOnlyWhatTheBodyCarries(final String scenario,
                                                                            final String durationField,
                                                                            final Integer expected)
            throws Exception {
        // GIVEN
        final MvcResult created = mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID)
                        .content(thresholdBody(45)))
                .andExpect(status().isCreated()).andReturn();
        final String thresholdId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        final String body = "{\"indicator\": \"FAILURE_RATE\", \"course_id\": \"" + COURSE + "\", "
                + "\"min_value\": 0.00, \"max_value\": 20.00, \"enabled\": true" + durationField + "}";

        // WHEN
        mockMvc.perform(asUser(put(THRESHOLDS_URL + "/" + thresholdId), "ADMIN", ADMIN_ID).content(body))
                .andExpect(status().isOk());

        // THEN: a later read returns what was stored, and the other fields were applied
        final MvcResult read = mockMvc.perform(asUser(get(THRESHOLDS_URL + "/" + thresholdId), "ADMIN", ADMIN_ID))
                .andExpect(status().isOk()).andReturn();
        final Map<String, Object> threshold = JsonPath.read(read.getResponse().getContentAsString(), "$");
        assertEquals(expected, threshold.get("duration_minutes"));
        assertEquals(expected, jdbcTemplate.queryForObject(
                "SELECT duration_minutes FROM reporting.alert_threshold WHERE id = ?::uuid",
                Integer.class, thresholdId));
        assertEquals(0, new BigDecimal("20").compareTo(jdbcTemplate.queryForObject(
                "SELECT max_value FROM reporting.alert_threshold WHERE id = ?::uuid",
                BigDecimal.class, thresholdId)));
    }

    static Stream<Arguments> durationUpdates() {
        return Stream.of(
                Arguments.of("absent field", "", 45),
                Arguments.of("presence flag without the field", ", \"durationMinutesPresent\": true", 45),
                Arguments.of("explicit null", ", \"duration_minutes\": null", null),
                Arguments.of("valid duration", ", \"duration_minutes\": 60", 60));
    }

    @ParameterizedTest(name = "duration_minutes = {0} is rejected with 400")
    @ValueSource(ints = {0, 10, 20, 50})
    @DisplayName("S3-27: the API rejects a duration under 15 or off the 15-minute step and writes nothing")
    void createThreshold_durationOffTheFifteenMinuteStep_returns400(final int minutes) throws Exception {
        // GIVEN
        final String body = thresholdBody(minutes);

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(THRESHOLDS_URL), "ADMIN", ADMIN_ID).content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Duration minutes must be at least 15 and a multiple of 15"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.alert_threshold", Integer.class));
    }

    @Test
    @DisplayName("S3-27: the V37 CHECK constraint of alert_threshold rejects a duration off the 15-minute step")
    void updateAlertThreshold_durationNotMultipleOfFifteen_violatesTheCheckConstraint() {
        // GIVEN
        final UUID thresholdId = insertThreshold(COURSE, "FAILURE_RATE");

        // WHEN
        final DataIntegrityViolationException exception = assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "UPDATE reporting.alert_threshold SET duration_minutes = 20 WHERE id = ?", thresholdId));

        // THEN
        assertThat(exception.getMostSpecificCause().getMessage())
                .contains("ck_alert_threshold_duration_minutes");
    }

    @Test
    @DisplayName("S3-27: the V37 CHECK constraint of alert rejects a duration under 15 minutes")
    void insertAlert_durationUnderFifteen_violatesTheCheckConstraint() {
        // GIVEN a valid threshold to hang the alert from
        final UUID thresholdId = insertThreshold(COURSE, "FAILURE_RATE");

        // WHEN
        final DataIntegrityViolationException exception = assertThrows(DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        "INSERT INTO reporting.alert (organization_id, id, threshold_id, indicator, course_id, current_value, "
                                + "duration_minutes) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 'FAILURE_RATE', ?, 50, 14)",
                        UUID.randomUUID(), thresholdId, COURSE));

        // THEN
        assertThat(exception.getMostSpecificCause().getMessage()).contains("ck_alert_duration_minutes");
    }

    // ---------------------------------------------------------------- S3-28

    @Test
    @DisplayName("S3-28: ADMIN with explicit student_ids writes notified_at/by, notice rows and outbox events")
    void notifyAlert_adminWithExplicitStudents_persistsNoticesAndOutbox() throws Exception {
        // GIVEN an active alert of the course
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        final String body = "{\"student_ids\": [\"" + STUDENT_FAILED + "\", \"" + STUDENT_PASSING + "\"], "
                + "\"reason\": \"  Please review the last two challenges  \"}";

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID).content(body));

        // THEN the response reports the dispatch
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alertId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.notified_by").value(ADMIN_ID))
                .andExpect(jsonPath("$.notified_at").isNotEmpty())
                .andExpect(jsonPath("$.dispatched_notices_count").value(2));

        // AND the alert row is marked
        final Map<String, Object> alertRow = jdbcTemplate.queryForMap(
                "SELECT notified_at, notified_by FROM reporting.alert WHERE id = ?", alertId);
        assertNotNull(alertRow.get("notified_at"));
        assertEquals(ADMIN_ID, alertRow.get("notified_by"));

        // AND one notice per student was stored with the deterministic idempotency key and trimmed reason
        final List<Map<String, Object>> notices = jdbcTemplate.queryForList(
                "SELECT idempotency_key, course_id, reason, requested_by FROM reporting.notice_dispatch "
                        + "ORDER BY idempotency_key");
        assertThat(notices).extracting(row -> row.get("idempotency_key")).containsExactly(
                "alert-" + alertId + "-student-" + STUDENT_FAILED,
                "alert-" + alertId + "-student-" + STUDENT_PASSING);
        assertThat(notices).allSatisfy(row -> {
            assertEquals(COURSE, row.get("course_id"));
            assertEquals("Please review the last two challenges", row.get("reason"));
            assertEquals(ADMIN_ID, row.get("requested_by"));
        });

        // AND the same transaction appended one outbox event per notice
        assertEquals(2, countNoticeEvents());
    }

    @Test
    @DisplayName("S3-28: without student_ids a FAILURE_RATE alert notifies only students with failed challenges")
    void notifyAlert_failureRateWithoutBody_notifiesOnlyStudentsWithFailedChallenges() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID));

        // THEN only the student with challenges_failed > 0 is notified, with the alert details as reason
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.dispatched_notices_count").value(1));
        assertEquals(List.of(STUDENT_FAILED), jdbcTemplate.queryForList(
                "SELECT student_id FROM reporting.notice_dispatch", UUID.class));
        assertEquals("Failure rate above the threshold", jdbcTemplate.queryForObject(
                "SELECT reason FROM reporting.notice_dispatch", String.class));
    }

    @Test
    @DisplayName("S3-28: a second notify returns 409 and dispatches nothing new (persistent lock)")
    void notifyAlert_alreadyNotified_returns409WithoutNewNotices() throws Exception {
        // GIVEN an alert already notified once
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID)).andExpect(status().isOk());
        final OffsetDateTime firstNotifiedAt = notifiedAt(alertId);

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", "b96519b1-804b-5a4b-a96d-4af42943f9ce"));

        // THEN
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(startsWith("Alert has already been notified on ")));
        assertEquals(firstNotifiedAt, notifiedAt(alertId));
        assertEquals(ADMIN_ID, jdbcTemplate.queryForObject(
                "SELECT notified_by FROM reporting.alert WHERE id = ?", String.class, alertId));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(1, countNoticeEvents());
    }

    @Test
    @DisplayName("S3-28: a student outside the cohort returns 400 and rolls back notified_at")
    void notifyAlert_studentNotEnrolled_returns400AndRollsBackTheLock() throws Exception {
        // GIVEN a student enrolled in another course
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        final String body = "{\"student_ids\": [\"" + STUDENT_FAILED + "\", \"" + STUDENT_OUTSIDE + "\"]}";

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID).content(body));

        // THEN nothing survives: the alert can still be notified later
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message")
                        .value("Student " + STUDENT_OUTSIDE + " is not enrolled in course " + COURSE));
        assertNull(notifiedAt(alertId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(0, countNoticeEvents());
    }

    @Test
    @DisplayName("S3-28: a CSAT alert without student_ids returns 400 and leaves the alert notifiable")
    void notifyAlert_csatAlertWithoutStudents_returns400AndKeepsTheAlertOpen() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "CSAT_SATISFACTION");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Indicator CSAT_SATISFACTION does not target individual "
                        + "students automatically; explicit student_ids must be provided"));
        assertNull(notifiedAt(alertId));
    }

    @Test
    @DisplayName("S3-28: a resolved alert returns 400 and stays unnotified")
    void notifyAlert_resolvedAlert_returns400() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        jdbcTemplate.update("UPDATE reporting.alert SET status = 'RESOLVED', resolved_at = now() WHERE id = ?", alertId);

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Only active alerts can be notified"));
        assertNull(notifiedAt(alertId));
    }

    @Test
    @DisplayName("S3-28: a missing alert returns 404")
    void notifyAlert_nonExistentAlert_returns404() throws Exception {
        // GIVEN
        final UUID missingId = UUID.randomUUID();

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, missingId), "ADMIN", ADMIN_ID));

        // THEN
        result.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Alert not found with ID: " + missingId));
    }

    @Test
    @DisplayName("S3-28: a reason over 450 characters returns 400 before touching the alert")
    void notifyAlert_reasonTooLong_returns400() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        final String body = "{\"reason\": \"" + "x".repeat(451) + "\"}";

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "ADMIN", ADMIN_ID).content(body));

        // THEN
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("reason must contain at most 450 characters"));
        assertNull(notifiedAt(alertId));
    }

    @Test
    @DisplayName("S3-28: a PROFESSOR teaching the course can notify; the actor is the professor")
    void notifyAlert_professorOfTheCourse_returns200() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "PROFESSOR", PROFESSOR_ID));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.notified_by").value(PROFESSOR_ID));
        assertEquals(PROFESSOR_ID, jdbcTemplate.queryForObject(
                "SELECT requested_by FROM reporting.notice_dispatch", String.class));
    }

    @Test
    @DisplayName("S3-28: a PROFESSOR of another course gets 403 and the alert is untouched")
    void notifyAlert_professorOfAnotherCourse_returns403() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(OTHER_COURSE, "FAILURE_RATE");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), "PROFESSOR", PROFESSOR_ID));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        assertNull(notifiedAt(alertId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
    }

    @ParameterizedTest(name = "{0} gets 403")
    @ValueSource(strings = {"STUDENT", "GESTOR"})
    @DisplayName("S3-28: roles other than ADMIN and PROFESSOR cannot notify")
    void notifyAlert_otherRoles_returns403(final String role) throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");

        // WHEN
        final ResultActions result = mockMvc.perform(asUser(post(NOTIFY_URL, alertId), role, "usr-" + role));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(FORBIDDEN_MESSAGE));
        assertNull(notifiedAt(alertId));
    }

    @Test
    @DisplayName("S3-28: without Gateway identity headers notify returns 401")
    void notifyAlert_withoutIdentity_returns401() throws Exception {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");

        // WHEN
        final ResultActions result = mockMvc.perform(post(NOTIFY_URL, alertId).contentType(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value(UNAUTHORIZED_MESSAGE));
        assertNull(notifiedAt(alertId));
    }

    @Test
    @DisplayName("S3-28 under RLS: notify works when the transaction runs as a non-superuser role")
    void notifyAlert_underRowLevelSecurityAsApplicationRole_marksTheAlert() {
        // GIVEN an unprivileged role, so FORCE ROW LEVEL SECURITY applies as in a non-superuser deployment
        createApplicationRole();
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                ADMIN_ID, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        // WHEN
        final AlertResponseDto response = notifyUnderRls(alertId, TestOrganizations.ORGANIZATION_ID);

        // THEN
        assertNotNull(response);
        assertEquals(1, response.getDispatchedNoticesCount());
        assertNotNull(notifiedAt(alertId));
    }

    @ParameterizedTest
    @CsvSource({"true,false,ADMIN", "true,true,ADMIN", "false,false,ADMIN", "false,true,ADMIN",
            "true,false,PROFESSOR", "true,true,PROFESSOR", "false,false,PROFESSOR", "false,true,PROFESSOR"})
    @DisplayName("Cross-organization notification is hidden with or without database RLS")
    void notifyAlert_otherOrganization_leavesAllNotificationStateUnchanged(
            boolean restrictedRole, boolean nullCourse, String role) {
        // GIVEN
        createApplicationRole();
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        if (nullCourse) {
            jdbcTemplate.update("UPDATE reporting.alert SET course_id = NULL WHERE id = ?", alertId);
        }
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                ADMIN_ID, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        final Integer before = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.outbox_message", Integer.class);

        // WHEN
        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> notifyUnderScope(alertId, TestOrganizations.OTHER_ORGANIZATION_ID, restrictedRole, role));

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, failure.getStatusCode());
        assertNull(notifiedAt(alertId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.notice_dispatch", Integer.class));
        assertEquals(before, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.outbox_message", Integer.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Cross-organization resolve is hidden with or without database RLS")
    void resolveAlert_otherOrganization_leavesTheAlertActive(final boolean restrictedRole) {
        // GIVEN
        createApplicationRole();
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                ADMIN_ID, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        // WHEN
        final Executable action = () -> resolveUnderScope(alertId, TestOrganizations.OTHER_ORGANIZATION_ID,
                restrictedRole);

        // THEN
        assertThrows(ResourceNotFoundException.class, action);
        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "SELECT status FROM reporting.alert WHERE id = ?", String.class, alertId));
    }

    @Test
    @DisplayName("resolveAlert: an ADMIN of the organization resolves its alert without RLS")
    void resolveAlert_sameOrganizationWithoutRls_resolvesTheAlert() {
        // GIVEN
        final UUID alertId = insertActiveAlert(COURSE, "FAILURE_RATE");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                ADMIN_ID, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        // WHEN
        final AlertResponseDto response = resolveUnderScope(alertId, TestOrganizations.ORGANIZATION_ID, false);

        // THEN
        assertNotNull(response);
        assertEquals("RESOLVED", jdbcTemplate.queryForObject(
                "SELECT status FROM reporting.alert WHERE id = ?", String.class, alertId));
    }

    private AlertResponseDto resolveUnderScope(final UUID alertId, final UUID organizationId,
                                               final boolean restrictedRole) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", ADMIN_ID);
        request.addHeader("X-User-Roles", "ADMIN");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            return writeTransaction.execute(status -> {
                if (restrictedRole) {
                    jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
                }
                return alertEvaluatorService.resolveAlert(alertId);
            });
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private AlertResponseDto notifyUnderRls(final UUID alertId, final UUID organizationId) {
        return notifyUnderScope(alertId, organizationId, true, "ADMIN");
    }

    private AlertResponseDto notifyUnderScope(final UUID alertId, final UUID organizationId,
                                             final boolean restrictedRole, final String role) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", ADMIN_ID);
        request.addHeader("X-User-Roles", role);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            return writeTransaction.execute(status -> {
                if (restrictedRole) {
                    jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
                } else {
                    assertEquals(true, jdbcTemplate.queryForObject(
                            "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user", Boolean.class));
                }
                return alertEvaluatorService.notifyAlert(alertId, null);
            });
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder,
                                                        final String role,
                                                        final String userId) {
        return builder
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static String thresholdBody(final int durationMinutes) {
        return "{\"indicator\": \"FAILURE_RATE\", \"course_id\": \"" + COURSE + "\", "
                + "\"min_value\": 0.00, \"max_value\": 10.00, \"enabled\": true, "
                + "\"duration_minutes\": " + durationMinutes + "}";
    }

    private void registerCourse(final String courseId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                courseId, TestOrganizations.ORGANIZATION_ID);
    }

    private void enroll(final String courseId, final UUID studentId, final int challengesFailed) {
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, now())",
                courseId, studentId.toString());
        jdbcTemplate.update(
                "INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, attempts, failed, "
                        + "challenges_passed, challenges_failed, risk_level) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 4, ?, 1, ?, 'YELLOW')",
                courseId, studentId.toString(), challengesFailed, challengesFailed);
    }

    private UUID insertThreshold(final String courseId, final String indicator) {
        final UUID id = UUID.randomUUID();
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update(
                "INSERT INTO reporting.alert_threshold (organization_id, id, indicator, course_id, min_value, max_value, enabled, "
                        + "created_at, updated_at, duration_minutes) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, true, ?, ?, 30)",
                id, indicator, courseId, BigDecimal.ZERO, BigDecimal.TEN, now, now);
        return id;
    }

    private UUID insertActiveAlert(final String courseId, final String indicator) {
        final UUID thresholdId = insertThreshold(courseId, indicator);
        final UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO reporting.alert (organization_id, id, threshold_id, indicator, course_id, current_value, status, "
                        + "details, duration_minutes) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, 50, 'ACTIVE', "
                        + "'Failure rate above the threshold', 30)",
                id, thresholdId, indicator, courseId);
        return id;
    }

    private OffsetDateTime notifiedAt(final UUID alertId) {
        return jdbcTemplate.queryForObject(
                "SELECT notified_at FROM reporting.alert WHERE id = ?", OffsetDateTime.class, alertId);
    }

    private int countNoticeEvents() {
        final Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM administration.outbox_message WHERE event_type = ?", Integer.class, NOTICE_EVENT);
        return count == null ? 0 : count;
    }

    private void createApplicationRole() {
        jdbcTemplate.execute("DO $$ BEGIN "
                + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + APP_ROLE + "') THEN "
                + "CREATE ROLE " + APP_ROLE + " NOLOGIN NOSUPERUSER NOBYPASSRLS; "
                + "END IF; END $$");
        jdbcTemplate.execute("GRANT USAGE ON SCHEMA reporting, administration TO " + APP_ROLE);
        jdbcTemplate.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES "
                + "IN SCHEMA reporting, administration TO " + APP_ROLE);
    }
}
