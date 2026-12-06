package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU09 export on PostgreSQL with the row level security of V20 active (#300): the
 * three BDD scenarios of the task. 1) the request is not blocking: 202 and the CSV
 * is generated in the background; 2) a PROFESSOR only exports and downloads their
 * own courses and jobs; 3) an expired link answers 410 and the content is purged.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("HU09 export on PostgreSQL with row level security (#300)")
class ReportExportRlsIntegrationTest {

    private static final String EXPORTS_PATH = "/api/backoffice/reports/exports";
    private static final String COURSE_A = "CURS-A";
    private static final String COURSE_B = "CURS-B";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final String PROFESSOR_A = "b64b8c0b-0ada-53ca-a8cf-066b388eb403";
    private static final String PROFESSOR_B = "986588b5-3f70-5a3c-9ac4-3bc33f2c9a14";
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final Duration GENERATION_TIMEOUT = Duration.ofSeconds(15);

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** T02 membership: a mock answers false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    /** Names live in other services: this mock knows both students, so each CSV row shows whom it is about. */
    @MockitoBean
    private ExportNameResolver nameResolver;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockMvc mockMvc;

    ReportExportRlsIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        jdbcTemplate.update("DELETE FROM reporting.export_job");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("DELETE FROM reporting.course_organization");
        registerCourse(COURSE_A, TestOrganizations.ORGANIZATION_ID);
        registerCourse(COURSE_B, ORGANIZATION_B);
        insertStudent(COURSE_A, "student-a1", TestOrganizations.ORGANIZATION_ID);
        insertStudent(COURSE_B, "student-b1", ORGANIZATION_B);
        when(nameResolver.studentNames(anyCollection(), any()))
                .thenReturn(Map.of("student-a1", "Ana Alfa", "student-b1", "Beto Beta"));
    }

    private void registerCourse(String courseId, UUID organizationId) {
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                courseId, organizationId);
    }

    private void insertStudent(String courseId, String studentId, UUID organizationId) {
        insertStudent(courseId, studentId, organizationId, "GREEN");
    }

    private void insertStudent(String courseId, String studentId, UUID organizationId, String riskLevel) {
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (course_id, student_id, organization_id) VALUES (?, ?, ?)",
                courseId, studentId, organizationId);
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary "
                + "(course_id, student_id, organization_id, attempts, passed, failed, risk_level) "
                + "VALUES (?, ?, ?, 4, 3, 1, ?)",
                courseId, studentId, organizationId, riskLevel);
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String userId,
            String roles) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static MockHttpServletRequestBuilder asOrganization(MockHttpServletRequestBuilder request,
            String userId, String roles, UUID organizationId) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
    }

    /** A dynamic report of the risk distribution by risk level and course; no course means the platform. */
    private static String dynamicBody(String courseId) {
        String courseField = courseId == null ? "" : "\"course_id\":\"" + courseId + "\",";
        return "{\"export_type\":\"DYNAMIC_METRICS\",\"config\":{" + courseField
                + "\"metrics\":[\"RISK_DISTRIBUTION\"],\"group_by\":[\"RISK_LEVEL\",\"COURSE\"]}}";
    }

    private static MockHttpServletRequestBuilder exportRequest(String body) {
        return post(EXPORTS_PATH).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private UUID jobIdOf(MvcResult result) throws Exception {
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(json.get("job_id").asText());
    }

    private String statusOf(UUID jobId) {
        return jdbcTemplate.queryForObject("SELECT status FROM reporting.export_job WHERE id = ?",
                String.class, jobId);
    }

    // The generation runs on another thread: a test that creates a job waits for
    // it to end, otherwise the worker could save the job again after the next
    // test cleaned the table. A FAILED job fails the test.
    private void awaitCompleted(UUID jobId) {
        await().atMost(GENERATION_TIMEOUT).until(() -> {
            String current = statusOf(jobId);
            return "COMPLETED".equals(current) || "FAILED".equals(current);
        });
        assertThat(statusOf(jobId)).isEqualTo("COMPLETED");
    }

    private String download(UUID jobId, String userId, String roles) throws Exception {
        return mockMvc.perform(as(get(EXPORTS_PATH + "/{id}/download", jobId), userId, roles))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private int exportJobs() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class);
        return count == null ? 0 : count;
    }

    private UUID insertCompletedJob(String requesterId, String courseId, OffsetDateTime expiresAt) {
        UUID id = UUID.randomUUID();
        OffsetDateTime createdAt = expiresAt.minusHours(24);
        jdbcTemplate.update("INSERT INTO reporting.export_job (organization_id, id, requester_id, requester_role, course_id, "
                + "export_type, format, status, file_content, file_name, download_url, expires_at, created_at, "
                + "completed_at) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 'PROFESSOR', ?, 'COHORT_SUMMARY', 'CSV', 'COMPLETED', ?, "
                + "'export.csv', ?, ?, ?, ?)",
                id, requesterId, courseId, "student_id\nstudent-a1\n".getBytes(StandardCharsets.UTF_8),
                EXPORTS_PATH + "/" + id + "/download", Timestamp.from(expiresAt.toInstant()),
                Timestamp.from(createdAt.toInstant()), Timestamp.from(createdAt.toInstant()));
        return id;
    }

    @Test
    @DisplayName("Scenario 1: ADMIN gets 202 at once and the CSV of the course is generated in the background")
    void requestExport_adminForCourse_returns202AndGeneratesTheCourseCsv() throws Exception {
        // GIVEN: one student in each course (setUp) and an ADMIN asking for course A
        String body = "{\"export_type\":\"COHORT_SUMMARY\",\"course_id\":\"" + COURSE_A + "\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), ADMIN, "ADMIN"));

        // THEN
        response.andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"));
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);
        assertThat(download(jobId, ADMIN, "ADMIN"))
                .contains("Ana Alfa")
                .doesNotContain("Beto Beta", "student-a1", "student-b1");
    }

    @Test
    @DisplayName("A platform ADMIN without organization context cannot export organizational metrics")
    void requestExport_platformAdminWithoutOrganization_returnsForbidden() throws Exception {
        // GIVEN
        String body = "{\"export_type\":\"DYNAMIC_METRICS\"}";

        // WHEN
        ResultActions response = mockMvc.perform(asWithoutOrganization(exportRequest(body), ADMIN, "ADMIN"));

        // THEN: the tenant route answers 403 organization-required, never a platform default
        response.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_REQUIRED"));
        assertThat(exportJobs()).isZero();
    }

    @Test
    @DisplayName("Scenario 1: ADMIN exports a dynamic report without a course and gets the courses of its organization")
    void requestExport_adminDynamicWithoutCourse_getsTheCoursesOfItsOrganization() throws Exception {
        // GIVEN: an ADMIN of the organization of course A asking for a report with no course
        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(dynamicBody(null)), ADMIN, "ADMIN"));

        // THEN: one data row, the course of this organization and not the one of organization B
        response.andExpect(status().isAccepted());
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);
        String csv = download(jobId, ADMIN, "ADMIN");
        assertThat(csv.lines().count()).isEqualTo(2);
        assertThat(csv).doesNotContain(COURSE_A, COURSE_B);
    }

    @Test
    @DisplayName("An ADMIN of organization B gets only its own course in a dynamic report")
    void requestExport_adminOfAnotherOrganizationDynamic_getsOnlyItsOwnCourses() throws Exception {
        // GIVEN: organization B has one course with one student, like organization A
        // WHEN
        ResultActions response = mockMvc.perform(
                asOrganization(exportRequest(dynamicBody(null)), ADMIN, "ADMIN", ORGANIZATION_B));

        // THEN: its file has one data row, which is not the one of the other organization
        response.andExpect(status().isAccepted());
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);
        String csv = mockMvc.perform(asOrganization(get(EXPORTS_PATH + "/{id}/download", jobId), ADMIN, "ADMIN",
                        ORGANIZATION_B))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv.lines().count()).isEqualTo(2);
        assertThat(csv).doesNotContain(COURSE_A, COURSE_B);
    }

    @Test
    @DisplayName("Scenario 2: a professor exports a dynamic report of the course and the file only has that course")
    void requestExport_professorDynamicOfTheCourse_generatesOnlyThatCourse() throws Exception {
        // GIVEN: PROFESSOR_A teaches course A, and both courses have a student
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR_A,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(dynamicBody(COURSE_A)), PROFESSOR_A, "PROFESSOR"));

        // THEN: one data row, and the row level security keeps course B out of it
        response.andExpect(status().isAccepted());
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);
        String csv = download(jobId, PROFESSOR_A, "PROFESSOR");
        assertThat(csv.lines().count()).isEqualTo(2);
        assertThat(csv).contains("Curso sin nombre").doesNotContain(COURSE_A, COURSE_B);
    }

    @Test
    @DisplayName("Scenario 2: a professor asking for a dynamic report of another organization's course gets 404")
    void requestExport_professorDynamicForeignCourse_returns404AndSavesNothing() throws Exception {
        // GIVEN: course B belongs to another organization
        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(dynamicBody(COURSE_B)), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isNotFound());
        assertThat(exportJobs()).isZero();
    }

    @Test
    @DisplayName("Scenario 2: a professor asking for a dynamic report with no course gets 403, nothing is saved")
    void requestExport_professorDynamicWithoutCourse_returns403AndSavesNothing() throws Exception {
        // GIVEN a dynamic definition with no course, which covers the whole organization
        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(dynamicBody(null)), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isForbidden());
        assertThat(exportJobs()).isZero();
    }

    @Test
    @DisplayName("Scenario 2: a professor of the course exports it and the CSV only has that course")
    void requestExport_professorOfTheCourse_returns202AndGeneratesOnlyThatCourse() throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR_A,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        String body = "{\"export_type\":\"COHORT_SUMMARY\",\"course_id\":\"" + COURSE_A + "\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isAccepted());
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);
        assertThat(download(jobId, PROFESSOR_A, "PROFESSOR"))
                .contains("Ana Alfa")
                .doesNotContain("Beto Beta", "student-a1", "student-b1");
    }

    @Test
    @DisplayName("Scenario 2: a professor asking for another organization's course gets 404")
    void requestExport_professorForeignCourse_returns404AndSavesNothing() throws Exception {
        // GIVEN
        String body = "{\"export_type\":\"COHORT_SUMMARY\",\"course_id\":\"" + COURSE_B + "\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isNotFound());
        assertThat(exportJobs()).isZero();
    }

    @Test
    @DisplayName("An ADMIN of organization B cannot read or download an export job from organization A")
    void getAndDownloadExportJob_otherOrganization_returnsNotFound() throws Exception {
        // GIVEN
        UUID jobOfA = insertCompletedJob(PROFESSOR_A, COURSE_A, OffsetDateTime.now(ZoneOffset.UTC).plusHours(1));

        // WHEN
        ResultActions summary = mockMvc.perform(asOrganization(get(EXPORTS_PATH + "/{id}", jobOfA),
                "722b468c-8ef7-58c5-9e49-6519f4b6d823", "ADMIN", ORGANIZATION_B));
        ResultActions download = mockMvc.perform(asOrganization(get(EXPORTS_PATH + "/{id}/download", jobOfA),
                "722b468c-8ef7-58c5-9e49-6519f4b6d823", "ADMIN", ORGANIZATION_B));

        // THEN
        summary.andExpect(status().isNotFound());
        download.andExpect(status().isNotFound());
    }

    private static MockHttpServletRequestBuilder asWithoutOrganization(MockHttpServletRequestBuilder request,
            String userId, String roles) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles);
    }

    @Test
    @DisplayName("Scenario 2: nobody exports a course named like the ALL marker")
    void requestExport_courseNamedAll_returns403AndSavesNothing() throws Exception {
        // GIVEN
        String body = "{\"export_type\":\"COHORT_SUMMARY\",\"course_id\":\"ALL\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isForbidden());
        assertThat(exportJobs()).isZero();
    }

    @Test
    @DisplayName("Scenario 2: a professor cannot see another professor's job")
    void getExportJob_otherProfessorsJob_returns403() throws Exception {
        // GIVEN
        UUID jobOfA = insertCompletedJob(PROFESSOR_A, COURSE_A, OffsetDateTime.now(ZoneOffset.UTC).plusHours(1));

        // WHEN
        ResultActions response = mockMvc.perform(as(get(EXPORTS_PATH + "/{id}", jobOfA), PROFESSOR_B, "PROFESSOR"));

        // THEN
        response.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Scenario 2: a professor cannot download another professor's job")
    void downloadExport_otherProfessorsJob_returns403() throws Exception {
        // GIVEN
        UUID jobOfA = insertCompletedJob(PROFESSOR_A, COURSE_A, OffsetDateTime.now(ZoneOffset.UTC).plusHours(1));

        // WHEN
        ResultActions response = mockMvc.perform(
                as(get(EXPORTS_PATH + "/{id}/download", jobOfA), PROFESSOR_B, "PROFESSOR"));

        // THEN
        response.andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Scenario 3: an expired link answers 410 and its content is purged")
    void downloadExport_expiredLink_returns410AndPurgesTheContent() throws Exception {
        // GIVEN
        UUID expired = insertCompletedJob(PROFESSOR_A, COURSE_A, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));

        // WHEN
        ResultActions response = mockMvc.perform(
                as(get(EXPORTS_PATH + "/{id}/download", expired), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isGone());
        assertThat(statusOf(expired)).isEqualTo("EXPIRED");
        assertThat(jdbcTemplate.queryForObject("SELECT file_content IS NULL FROM reporting.export_job WHERE id = ?",
                Boolean.class, expired)).isTrue();
    }

    @Test
    @DisplayName("Scenario 3: a link that has not expired yet still downloads")
    void downloadExport_linkStillValid_returns200() throws Exception {
        // GIVEN
        UUID valid = insertCompletedJob(PROFESSOR_A, COURSE_A, OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(5));

        // WHEN
        String csv = download(valid, PROFESSOR_A, "PROFESSOR");

        // THEN
        assertThat(csv).contains("student-a1");
    }

    @Test
    @DisplayName("Scenario 4: requesting a PDF export with STUDENTS_AT_RISK persists and completes with V45 migration")
    void requestExport_pdfStudentsAtRisk_persistsAndCompletes() throws Exception {
        // GIVEN: the report lists the RED and YELLOW students, so the course needs one (the fixture has only GREEN)
        insertStudent(COURSE_A, "student-a2", TestOrganizations.ORGANIZATION_ID, "RED");
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR_A,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);
        String body = "{\"export_type\":\"STUDENTS_AT_RISK\",\"format\":\"PDF\",\"course_id\":\"" + COURSE_A + "\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), PROFESSOR_A, "PROFESSOR"));

        // THEN
        response.andExpect(status().isAccepted());
        UUID jobId = jobIdOf(response.andReturn());
        awaitCompleted(jobId);

        String format = jdbcTemplate.queryForObject(
                "SELECT format FROM reporting.export_job WHERE id = ?", String.class, jobId);
        String exportType = jdbcTemplate.queryForObject(
                "SELECT export_type FROM reporting.export_job WHERE id = ?", String.class, jobId);
        assertThat(format).isEqualTo("PDF");
        assertThat(exportType).isEqualTo("STUDENTS_AT_RISK");
    }

    @Test
    @DisplayName("Scenario 4b: students at risk of a course with only GREEN students is refused with NO_DATA in every format and creates no job")
    void requestExport_studentsAtRiskWithoutRiskyStudents_isRefusedAndCreatesNoJob() throws Exception {
        // GIVEN: the fixture of COURSE_A has only GREEN students, so the report has no row
        when(teacherMembershipPort.isMember(COURSE_A, PROFESSOR_A,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN it is requested as CSV, PDF and XLSX, the precheck reading under the real RLS role
        for (String format : List.of("CSV", "PDF", "XLSX")) {
            String body = "{\"export_type\":\"STUDENTS_AT_RISK\",\"format\":\"" + format
                    + "\",\"course_id\":\"" + COURSE_A + "\"}";

            // THEN the request is refused with the code the front words
            mockMvc.perform(as(exportRequest(body), PROFESSOR_A, "PROFESSOR"))
                    .andExpect(status().is(422))
                    .andExpect(jsonPath("$.code").value("BACKOFFICE_EXPORT_NO_DATA"));
        }

        // AND the request transaction left no job behind
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reporting.export_job", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Scenario 5: ADMIN exports PARAMETERS_AUDIT and the RLS role reads the history (V45 GRANT)")
    void requestExport_adminParametersAudit_readsHistoryThroughRlsRoleAndCompletes() throws Exception {
        // GIVEN: a parameter history row, because a report with no rows is refused when it is requested
        String marker = "it-rls-export-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO administration.audit_entry (organization_id, occurred_at, event_type, "
                + "entity_type, entity_key, entity_label, actor_id, actor_kind, new_value, reason, source) "
                + "VALUES (?, ?, 'PARAMETER_CHANGED', 'GLOBAL_PARAMETER', 'PAR-13', 'PAR-13', ?, 'PERSON', "
                + "CAST('7' AS jsonb), ?, 'backoffice-service')",
                TestOrganizations.ORGANIZATION_ID, Timestamp.from(Instant.now()), ADMIN, marker);
        String body = "{\"export_type\":\"PARAMETERS_AUDIT\",\"format\":\"XLSX\"}";
        try {
            // WHEN
            ResultActions response = mockMvc.perform(as(exportRequest(body), ADMIN, "ADMIN"));

            // THEN: without the GRANT of V45 the read fails and the job ends FAILED
            response.andExpect(status().isAccepted());
            UUID jobId = jobIdOf(response.andReturn());
            awaitCompleted(jobId);
            Integer size = jdbcTemplate.queryForObject(
                    "SELECT octet_length(file_content) FROM reporting.export_job WHERE id = ?", Integer.class, jobId);
            assertThat(size).isPositive();
        } finally {
            jdbcTemplate.execute(
                    "ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
            try {
                jdbcTemplate.execute("TRUNCATE TABLE administration.audit_entry");
            } finally {
                jdbcTemplate.execute(
                        "ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
            }
        }
    }

    @Test
    @DisplayName("Scenario 6: AI_CONSUMPTION_METRICS answers 501 and saves no job until T07 data is wired")
    void requestExport_aiConsumptionMetrics_returns501AndSavesNothing() throws Exception {
        // GIVEN
        String body = "{\"export_type\":\"AI_CONSUMPTION_METRICS\",\"format\":\"PDF\"}";

        // WHEN
        ResultActions response = mockMvc.perform(as(exportRequest(body), ADMIN, "ADMIN"));

        // THEN
        response.andExpect(status().isNotImplemented()).andExpect(jsonPath("$.status").value(501));
        assertThat(exportJobs()).isZero();
    }
}
