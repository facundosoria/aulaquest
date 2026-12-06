package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.DirectoryExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cross-testing of Joaquin's S3-23 (CSV export with readable headers, no UUIDs and sanitized cells,
 * completing the export of HU09) through the whole path: POST /reports/exports, the background worker,
 * PostgreSQL and GET /reports/exports/{id}/download. The unit tests of the generator, the file names and
 * the sanitization fix each piece with hand-made data; this class checks what they cannot see: the real
 * rows read from the database with UUID identifiers, the bytes that really reach the download, and the
 * wiring of the name resolver, which is the one the application runs with (not a mock).
 * The names lookup is on (#254), against a WireMock Gateway standing in for Users and Courses: by default
 * it knows no name, so every export keeps its neutral labels, and the tests of the names stub the ones
 * they need. The hostile names of students and courses are covered by ExportCsvSanitizationTest.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("S3-23 CSV export end to end on PostgreSQL (cross-testing Joaquin)")
class ReportExportCsvIntegrationTest {

    private static final String EXPORTS_PATH = "/api/backoffice/reports/exports";
    private static final String RUN_PATH = "/api/backoffice/reports/run";
    private static final String ADMIN = "da6f628f-8c33-5995-8464-1ab69615cbef";
    private static final String ADMIN_ROLES = "ADMIN";
    private static final Duration GENERATION_TIMEOUT = Duration.ofSeconds(15);

    /** Marker of the history rows this class creates, so each test removes only its own. */
    private static final String HISTORY_MARKER = "it-s323";

    /** Same shape as the UUIDs that the platform uses as identifiers of courses, students and users. */
    private static final Pattern UUID_SHAPE =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private static final String STUDENT_HEADER = "Alumno,Curso,Intentos,Intentos aprobados,Intentos desaprobados,"
            + "Desafíos aprobados,Desafíos desaprobados,Vidas agotadas,Nivel de riesgo,Última actividad";
    private static final String RISK_HEADER = "Alumno,Curso,Nivel de riesgo,Intentos,Intentos aprobados,"
            + "Intentos desaprobados,Desafíos aprobados,Desafíos desaprobados,Vidas agotadas,Última actividad";
    private static final String RISK_METRIC_HEADER = "Nivel de riesgo,Distribución de riesgo (alumnos),Período";
    private static final String RISK_COURSE_METRIC_HEADER =
            "Nivel de riesgo,Curso,Distribución de riesgo (alumnos),Período";
    private static final String PERIOD_CELL = "01/10/2026 – 28/10/2026";
    private static final Map<String, String> RISK_LABELS =
            Map.of("RED", "Riesgo alto", "YELLOW", "Riesgo medio", "GREEN", "Riesgo bajo");
    private static final String AUDIT_HEADER = "Fecha,Evento,Tipo,Recurso,Antes,Después,Motivo,Responsable";

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Gateway standing in for Users (names of students and authors) and Courses (name of a course). */
    private static final WireMockServer GATEWAY = startGateway();

    /** T02 membership: not used by an ADMIN, but the context needs the bean. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    /** The resolver the application is wired with: nothing replaces it in this class. */
    private final ExportNameResolver wiredNameResolver;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Identifiers as the platform issues them: UUIDs. */
    private final String courseId = UUID.randomUUID().toString();
    private final String redStudent = UUID.randomUUID().toString();
    private final String yellowStudent = UUID.randomUUID().toString();
    private final String greenStudent = UUID.randomUUID().toString();

    private MockMvc mockMvc;

    ReportExportCsvIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate,
                                   ExportNameResolver wiredNameResolver) {
        this.webApplicationContext = webApplicationContext;
        this.jdbcTemplate = jdbcTemplate;
        this.wiredNameResolver = wiredNameResolver;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.export.names-enabled", () -> "true");
        registry.add("app.integration.gateway.base-url", GATEWAY::baseUrl);
        registry.add("app.integration.service-client.client-id", () -> "backoffice-service");
        registry.add("app.integration.service-client.client-secret", () -> "it-secret");
    }

    private static WireMockServer startGateway() {
        WireMockServer gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        return gateway;
    }

    @AfterAll
    static void stopGateway() {
        GATEWAY.stop();
    }

    @BeforeEach
    void setUp() {
        // The token of the service client, and peers that know no name unless a test says otherwise.
        GATEWAY.resetAll();
        GATEWAY.stubFor(WireMock.post(urlPathEqualTo("/api/users/public/auth/token")).willReturn(json(
                "{\"access_token\":\"it-token\",\"token_type\":\"Bearer\",\"expires_in\":300}")));
        GATEWAY.stubFor(WireMock.post(urlPathEqualTo("/api/users/by-ids")).willReturn(json("[]")));
        GATEWAY.stubFor(WireMock.get(urlPathMatching("/api/course/course-cohorts/.*"))
                .willReturn(aResponse().withStatus(404)));
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        clean();
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING", courseId,
                TestOrganizations.ORGANIZATION_ID);
        insertStudent(redStudent, "RED");
        insertStudent(yellowStudent, "YELLOW");
        insertStudent(greenStudent, "GREEN");
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM reporting.export_job");
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("DELETE FROM reporting.survey_nps_summary");
        jdbcTemplate.update("DELETE FROM reporting.survey_summary");
        jdbcTemplate.update("DELETE FROM administration.organization_parameter "
                + "WHERE organization_id = ? AND param_key = 'PAR-18'", TestOrganizations.ORGANIZATION_ID);
        jdbcTemplate.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbcTemplate.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbcTemplate.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    // ------------------------------------------------------------------
    // Cohort export: the rows of the database, with UUID identifiers
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A cohort export with UUID identifiers has no UUID and labels students and course neutrally")
    void cohortExport_withUuidIdentifiers_hasNoUuidAndNeutralLabels() throws Exception {
        // GIVEN three students of a course, all identified by UUID, and the resolver the application runs with
        // WHEN an ADMIN exports the cohort and downloads the file
        MockHttpServletResponse download = exportAndDownload("COHORT_SUMMARY", courseId);
        List<String> lines = linesOf(download);

        // THEN no UUID reaches the file
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
        // THEN the headers are the readable ones, in Spanish
        assertThat(lines.get(0)).isEqualTo(STUDENT_HEADER);
        // THEN there is one row per student, with a neutral label instead of the identifier
        List<String> rows = lines.subList(1, lines.size());
        assertThat(rows).hasSize(3);
        assertThat(rows).allSatisfy(row -> assertThat(row).startsWith("Alumno ").contains("Curso sin nombre"));
    }

    @Test
    @DisplayName("The download is UTF-8 with a byte order mark, CRLF line ends and a text/csv content type")
    void cohortExport_download_hasBomCrlfAndContentType() throws Exception {
        // GIVEN a cohort export
        // WHEN it is downloaded
        MockHttpServletResponse download = exportAndDownload("COHORT_SUMMARY", courseId);
        byte[] bytes = download.getContentAsByteArray();

        // THEN the file starts with the UTF-8 byte order mark, so a spreadsheet reads the accents
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        // THEN every line ends with CRLF (RFC 4180) and none with a bare LF
        String text = textOf(download);
        assertThat(text).endsWith("\r\n");
        assertThat(text.replace("\r\n", "")).doesNotContain("\n");
        // THEN the content type says what it is
        assertThat(download.getContentType()).startsWith("text/csv");
    }

    @Test
    @DisplayName("The file name carries the type and the moment, never the course identifier")
    void cohortExport_fileName_hasNoIdentifier() throws Exception {
        // GIVEN a course whose name no resolver knows
        // WHEN the export is downloaded
        MockHttpServletResponse download = exportAndDownload("COHORT_SUMMARY", courseId);
        String disposition = download.getHeader("Content-Disposition");

        // THEN the header names the file by type and moment, with no course fragment and no UUID
        assertThat(disposition).matches("attachment; filename=\"export_cohort_summary_\\d{8}_\\d{6}\\.csv\"");
        assertThat(disposition).doesNotContainPattern(UUID_SHAPE.pattern()).doesNotContain(courseId);
    }

    @Test
    @DisplayName("The students at risk export keeps only the RED and YELLOW rows, with its own headers")
    void studentsAtRiskExport_keepsOnlyRedAndYellow() throws Exception {
        // GIVEN one RED, one YELLOW and one GREEN student
        // WHEN the students at risk are exported
        MockHttpServletResponse download = exportAndDownload("STUDENTS_AT_RISK", courseId);
        List<String> lines = linesOf(download);

        // THEN the green student is left out and no UUID appears
        assertThat(lines.get(0)).isEqualTo(RISK_HEADER);
        assertThat(lines.subList(1, lines.size())).hasSize(2);
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    @Test
    @DisplayName("A course without students is refused with BACKOFFICE_EXPORT_NO_DATA in every format, and no job is created")
    void cohortExport_courseWithoutStudents_isRefusedWithNoDataForEveryFormat() throws Exception {
        // GIVEN a course with no students
        String emptyCourse = UUID.randomUUID().toString();
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                emptyCourse, TestOrganizations.ORGANIZATION_ID);

        // WHEN it is exported as CSV, PDF and XLSX
        for (String format : List.of("CSV", "PDF", "XLSX")) {
            String body = "{\"export_type\":\"COHORT_SUMMARY\",\"format\":\"" + format + "\",\"course_id\":\""
                    + emptyCourse + "\"}";

            // THEN the request is refused before a job exists, with the code the front words
            mockMvc.perform(as(exportRequest(body)))
                    .andExpect(status().is(422))
                    .andExpect(jsonPath("$.code").value("BACKOFFICE_EXPORT_NO_DATA"));
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reporting.export_job", Integer.class)).isZero();
    }

    // ------------------------------------------------------------------
    // The other export types
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A dynamic export of a course has the rows of the engine: a row per risk level, urgent first")
    void dynamicExport_course_hasTheRowsOfTheEngine() throws Exception {
        // GIVEN a course with one student of each risk level
        // WHEN the risk distribution is exported as a dynamic report of that course
        MockHttpServletResponse download = exportBodyAndDownload(
                dynamicExportBody(courseId, "\"RISK_DISTRIBUTION\"", "\"RISK_LEVEL\""));

        // THEN the file has the readable header, a row per level and the period, and no UUID
        assertThat(linesOf(download)).containsExactly(RISK_METRIC_HEADER,
                "Riesgo alto,1," + PERIOD_CELL, "Riesgo medio,1," + PERIOD_CELL, "Riesgo bajo,1," + PERIOD_CELL);
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    @Test
    @DisplayName("A dynamic export has the same rows as POST /reports/run for the same definition")
    void dynamicExport_sameDefinitionAsRun_hasTheSameRows() throws Exception {
        // GIVEN one definition
        String config = configJson(courseId, "\"RISK_DISTRIBUTION\"", "\"RISK_LEVEL\"");

        // WHEN it is run as a report and exported
        MvcResult run = mockMvc.perform(as(post(RUN_PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"config\":" + config + "}")))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpServletResponse download = exportBodyAndDownload(
                "{\"export_type\":\"DYNAMIC_METRICS\",\"config\":" + config + "}");

        // THEN every row of the run is a row of the file, in the same order (the last cell is the period)
        JsonNode rows = objectMapper.readTree(run.getResponse().getContentAsString()).get("rows");
        List<String> expected = new ArrayList<>();
        for (JsonNode row : rows) {
            expected.add(RISK_LABELS.get(row.get("dimensions").get("RISK_LEVEL").asText()) + ","
                    + row.get("values").get("RISK_DISTRIBUTION").asText());
        }
        List<String> lines = linesOf(download);
        List<String> exported = lines.subList(1, lines.size()).stream()
                .map(line -> line.substring(0, line.lastIndexOf(',')))
                .toList();
        assertThat(expected).hasSize(3);
        assertThat(exported).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("A dynamic export without a course covers the whole platform")
    void dynamicExport_platform_coversEveryCourse() throws Exception {
        // GIVEN the students of one course in the platform
        // WHEN an ADMIN exports a dynamic report with no course
        MockHttpServletResponse download = exportBodyAndDownload(
                dynamicExportBody(null, "\"RISK_DISTRIBUTION\"", "\"RISK_LEVEL\""));

        // THEN the file counts the students of the platform
        assertThat(linesOf(download)).containsExactly(RISK_METRIC_HEADER,
                "Riesgo alto,1," + PERIOD_CELL, "Riesgo medio,1," + PERIOD_CELL, "Riesgo bajo,1," + PERIOD_CELL);
    }

    @Test
    @DisplayName("A dynamic export grouped by course names the course in words, never by its identifier")
    void dynamicExport_groupedByCourse_hasNoUuid() throws Exception {
        // GIVEN a course identified by UUID and the resolver the application runs with, which knows no names
        // WHEN the report is grouped by risk level and course
        MockHttpServletResponse download = exportBodyAndDownload(
                dynamicExportBody(courseId, "\"RISK_DISTRIBUTION\"", "\"RISK_LEVEL\",\"COURSE\""));

        // THEN the course has a neutral label and no UUID reaches the file
        assertThat(linesOf(download)).containsExactly(RISK_COURSE_METRIC_HEADER,
                "Riesgo alto,Curso sin nombre,1," + PERIOD_CELL,
                "Riesgo medio,Curso sin nombre,1," + PERIOD_CELL,
                "Riesgo bajo,Curso sin nombre,1," + PERIOD_CELL);
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    @Test
    @DisplayName("A dynamic export of survey metrics has the closed survey, with PAR-18 read before the worker scope")
    void dynamicExport_surveyMetrics_hasTheValuesOfTheClosedSurvey() throws Exception {
        // GIVEN a closed survey of the course: 8 answers, 6 of them 4 or 5 stars, 2 abstentions, 10 people
        insertSurvey(new int[] {0, 1, 1, 3, 3}, 2, 10, true);

        // WHEN it is exported by the worker, which reads under the RLS role and cannot read PAR-18 there
        MockHttpServletResponse download = exportBodyAndDownload(dynamicExportBody(courseId,
                "\"CSAT_SATISFIED_PCT\",\"SURVEY_RESPONSES\",\"SURVEY_ABSTENTIONS\"", "\"COURSE\""));

        // THEN the file has the same values as the survey, with the course named in words
        assertThat(linesOf(download)).containsExactly(
                "Curso,CSAT: satisfechos (%),Respuestas de encuesta,Abstenciones de encuesta,Período",
                "Curso sin nombre,75.0,8,2," + PERIOD_CELL);
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    @Test
    @DisplayName("A dynamic export of a survey below PAR-18 has empty cells, never the small count")
    void dynamicExport_surveyBelowTheMinimum_hasEmptyCells() throws Exception {
        // GIVEN a closed survey that only 3 people answered (PAR-18 is 5 in the seed)
        insertSurvey(new int[] {0, 0, 0, 1, 2}, 0, 3, true);

        // WHEN
        MockHttpServletResponse download = exportBodyAndDownload(dynamicExportBody(courseId,
                "\"CSAT_SATISFIED_PCT\",\"SURVEY_RESPONSES\"", "\"COURSE\""));

        // THEN
        assertThat(linesOf(download)).containsExactly(
                "Curso,CSAT: satisfechos (%),Respuestas de encuesta,Período",
                "Curso sin nombre,,," + PERIOD_CELL);
    }

    @Test
    @DisplayName("A dynamic export uses the PAR-18 of the organization, as the screen does, not the platform one")
    void dynamicExport_surveyBelowTheMinimumOfTheOrganization_hasEmptyCells() throws Exception {
        // GIVEN an organization that asks for 10 people (the platform default is 5) and a survey of 6
        insertMinimumOverride(10);
        insertSurvey(new int[] {0, 0, 1, 2, 3}, 0, 6, true);

        // WHEN the worker, which has no request to say the organization, reads PAR-18
        MockHttpServletResponse download = exportBodyAndDownload(dynamicExportBody(courseId,
                "\"CSAT_SATISFIED_PCT\",\"SURVEY_RESPONSES\"", "\"COURSE\""));

        // THEN the cells are empty: with the platform default the file would show what the screen hides
        assertThat(linesOf(download)).containsExactly(
                "Curso,CSAT: satisfechos (%),Respuestas de encuesta,Período",
                "Curso sin nombre,,," + PERIOD_CELL);
    }

    @Test
    @DisplayName("A dynamic export shows a small survey when the PAR-18 of the organization is lower")
    void dynamicExport_surveyAboveTheMinimumOfTheOrganization_hasTheValues() throws Exception {
        // GIVEN an organization that asks for 3 people (the platform default is 5) and a survey of 4
        insertMinimumOverride(3);
        insertSurvey(new int[] {0, 0, 0, 1, 2}, 0, 4, true);

        // WHEN
        MockHttpServletResponse download = exportBodyAndDownload(dynamicExportBody(courseId,
                "\"CSAT_SATISFIED_PCT\",\"SURVEY_RESPONSES\"", "\"COURSE\""));

        // THEN the file follows the organization in both directions
        assertThat(linesOf(download)).containsExactly(
                "Curso,CSAT: satisfechos (%),Respuestas de encuesta,Período",
                "Curso sin nombre,100.0,3," + PERIOD_CELL);
    }

    @Test
    @DisplayName("A dynamic export without a definition is refused with 400 and saves nothing")
    void dynamicExport_withoutDefinition_answers400AndSavesNothing() throws Exception {
        // GIVEN no config and no template
        // WHEN an ADMIN asks for it
        mockMvc.perform(as(exportRequest("{\"export_type\":\"DYNAMIC_METRICS\"}")))
                // THEN it is refused when asked for, not by a failed job
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_SOURCE_AMBIGUOUS"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class))
                .isZero();
    }

    @Test
    @DisplayName("A dynamic export with a period shorter than the minimum is refused with 422 and saves nothing")
    void dynamicExport_periodTooShort_answers422AndSavesNothing() throws Exception {
        // GIVEN a period of three days
        String body = "{\"export_type\":\"DYNAMIC_METRICS\",\"config\":{\"course_id\":\"" + courseId
                + "\",\"metrics\":[\"RISK_DISTRIBUTION\"],\"group_by\":[\"RISK_LEVEL\"],"
                + "\"from\":\"2026-10-20\",\"to\":\"2026-10-22\"}}";

        // WHEN an ADMIN asks for it
        mockMvc.perform(as(exportRequest(body)))
                // THEN the limits of the report apply when the export is asked for
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("BACKOFFICE_REPORT_PERIOD_INVALID"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class))
                .isZero();
    }

    @Test
    @DisplayName("The parameters audit export hides the UUIDs of the authors and of the reasons")
    void parametersAuditExport_hidesUuidsOfAuthorsAndReasons() throws Exception {
        // GIVEN a history row written by a user identified by UUID, with a UUID inside its reason and value,
        // and another written by the platform itself
        String author = UUID.randomUUID().toString();
        insertHistory("PAR-13", 901, "\"value-of-" + author + "\"", HISTORY_MARKER + " ticket " + author, author);
        insertHistory("PAR-13", 902, "7", HISTORY_MARKER + " platform alignment", "SYSTEM_ALIGN");

        // WHEN the audit is exported
        MockHttpServletResponse download = exportAndDownload("PARAMETERS_AUDIT", null);
        String text = textOf(download);

        // THEN no UUID reaches the file, wherever it came from, seeded rows included
        assertThat(text).doesNotContainPattern(UUID_SHAPE.pattern());
        assertThat(linesOf(download).get(0)).isEqualTo(AUDIT_HEADER);
        // THEN the identifiers became a marker, the user author is not identified and the platform is named
        assertThat(text).contains("[id]");
        assertThat(rowWith(download, "ticket")).contains("Responsable no identificado");
        assertThat(rowWith(download, "platform alignment")).contains("Sistema");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"COHORT_SUMMARY", "TEACHER_PANEL", "STUDENTS_AT_RISK"})
    @DisplayName("Every course export type answers a CSV that starts with the byte order mark and has no UUID")
    void everyCourseExportType_hasNoUuid(String exportType) throws Exception {
        // GIVEN the students of the course
        // WHEN each type is exported
        MockHttpServletResponse download = exportAndDownload(exportType, courseId);

        // THEN the file is a clean CSV
        assertThat(download.getContentAsByteArray()).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    @Test
    @DisplayName("The AI consumption export is not available yet: 501 and no job is saved")
    void aiConsumptionExport_answers501AndSavesNothing() throws Exception {
        // GIVEN no T07 data integrated
        // WHEN an ADMIN asks for it
        mockMvc.perform(as(exportRequest("{\"export_type\":\"AI_CONSUMPTION_METRICS\"}")))
                // THEN it is a 501 and nothing is queued
                .andExpect(status().isNotImplemented());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class))
                .isZero();
    }

    // ------------------------------------------------------------------
    // The wiring of the names
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The resolver the application is wired with knows the name of a student")
    void wiredNameResolver_knowsTheNameOfAStudent() {
        // GIVEN the acceptance criterion of HU22: the CSV shows names instead of ids, and Users knows the student
        knownStudents(Map.of(redStudent, new String[] {"Ana", "Pérez"}));

        // WHEN the resolver that the application runs with is asked for a student of the course
        Map<String, String> names = wiredNameResolver.studentNames(List.of(redStudent), TestOrganizations.ORGANIZATION_ID);

        // THEN it is the real lookup, and it gives a name, which lets the export show it instead of "Alumno N"
        assertThat(wiredNameResolver).isInstanceOf(DirectoryExportNameResolver.class);
        assertThat(names).containsEntry(redStudent, "Ana Pérez");
    }

    @Test
    @DisplayName("A cohort export shows the names of the students and of the course, and still no UUID")
    void cohortExport_namesKnownByThePeers_showsThemInsteadOfTheLabels() throws Exception {
        // GIVEN Users knows the three students and Courses knows the course of the organization
        knownStudents(Map.of(redStudent, new String[] {"Ana", "Pérez"},
                yellowStudent, new String[] {"Bruno", "Díaz"},
                greenStudent, new String[] {"Carla", "Ruiz"}));
        GATEWAY.stubFor(WireMock.get(urlPathEqualTo("/api/course/course-cohorts/" + courseId))
                .withQueryParam("organization_id", WireMock.equalTo(TestOrganizations.ORGANIZATION_ID_VALUE))
                .atPriority(1)
                .willReturn(json("{\"id\":\"" + courseId + "\",\"course_base_name\":\"Programación IV\"}")));

        // WHEN an ADMIN exports the cohort and downloads the file
        MockHttpServletResponse download = exportAndDownload("COHORT_SUMMARY", courseId);
        List<String> rows = linesOf(download).subList(1, linesOf(download).size());

        // THEN every row names its student and the course
        assertThat(rows).hasSize(3);
        assertThat(rows).allSatisfy(row -> assertThat(row).contains("Programación IV"));
        assertThat(rows).anySatisfy(row -> assertThat(row).startsWith("Ana Pérez,"));
        assertThat(rows).anySatisfy(row -> assertThat(row).startsWith("Bruno Díaz,"));
        assertThat(rows).anySatisfy(row -> assertThat(row).startsWith("Carla Ruiz,"));
        // THEN no UUID reaches the file
        assertThat(textOf(download)).doesNotContainPattern(UUID_SHAPE.pattern());
    }

    /** Users answers the batch lookup with these students, by id: first and last names. */
    private static void knownStudents(Map<String, String[]> students) {
        List<String> rows = new ArrayList<>();
        students.forEach((id, name) -> rows.add("{\"user_id\":\"" + id + "\",\"found\":true,\"first_names\":\""
                + name[0] + "\",\"last_names\":\"" + name[1] + "\",\"role\":\"STUDENT\",\"account_status\":\"ACTIVE\"}"));
        // Only an asked organization gets names: the route is tenant-scoped.
        GATEWAY.stubFor(WireMock.post(urlPathEqualTo("/api/users/by-ids"))
                .withQueryParam("organization_id", WireMock.equalTo(TestOrganizations.ORGANIZATION_ID_VALUE))
                .withRequestBody(containing(students.keySet().iterator().next()))
                .atPriority(1)
                .willReturn(json("[" + String.join(",", rows) + "]")));
    }

    private static ResponseDefinitionBuilder json(String body) {
        return aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Requests an export as an ADMIN, waits for the worker and downloads the file. */
    private MockHttpServletResponse exportAndDownload(String exportType, String course) throws Exception {
        String body = course == null
                ? "{\"export_type\":\"" + exportType + "\"}"
                : "{\"export_type\":\"" + exportType + "\",\"course_id\":\"" + course + "\"}";
        return exportBodyAndDownload(body);
    }

    /** The definition of a dynamic report for the period 01/10/2026 to 28/10/2026; no course means the platform. */
    private static String configJson(String course, String metrics, String groupBy) {
        String courseField = course == null ? "" : "\"course_id\":\"" + course + "\",";
        return "{" + courseField + "\"metrics\":[" + metrics + "],\"group_by\":[" + groupBy + "],"
                + "\"from\":\"2026-10-01\",\"to\":\"2026-10-28\"}";
    }

    private static String dynamicExportBody(String course, String metrics, String groupBy) {
        return "{\"export_type\":\"DYNAMIC_METRICS\",\"config\":" + configJson(course, metrics, groupBy) + "}";
    }

    /** Requests the export of a whole body as an ADMIN, waits for the worker and downloads the file. */
    private MockHttpServletResponse exportBodyAndDownload(String body) throws Exception {
        MvcResult requested = mockMvc.perform(as(exportRequest(body)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        UUID jobId = jobIdOf(requested);
        await().atMost(GENERATION_TIMEOUT).until(() -> {
            String current = statusOf(jobId);
            return "COMPLETED".equals(current) || "FAILED".equals(current);
        });
        assertThat(statusOf(jobId)).isEqualTo("COMPLETED");
        return mockMvc.perform(as(get(EXPORTS_PATH + "/{id}/download", jobId)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
    }

    /** A closed or open survey summary of the course of the test. */
    private void insertSurvey(int[] stars, int abstentions, int submissions, boolean closed) {
        jdbcTemplate.update("INSERT INTO reporting.survey_summary (course_id, dimension, organization_id, one_star, "
                        + "two_stars, three_stars, four_stars, five_stars, abstentions, survey_closed, "
                        + "eligible_students, submissions) "
                        + "VALUES (?, 'COURSE', '11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                courseId, stars[0], stars[1], stars[2], stars[3], stars[4], abstentions, closed,
                submissions + 2, submissions);
    }

    /** PAR-18 of the organization of the test, as its override of the platform default. */
    private void insertMinimumOverride(int people) {
        jdbcTemplate.update("INSERT INTO administration.organization_parameter "
                + "(organization_id, param_key, value, version) VALUES (?, 'PAR-18', CAST(? AS jsonb), 2) "
                + "ON CONFLICT (organization_id, param_key) DO UPDATE SET value = EXCLUDED.value",
                TestOrganizations.ORGANIZATION_ID, String.valueOf(people));
    }

    private void insertStudent(String studentId, String riskLevel) {
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?)",
                courseId, studentId);
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary "
                + "(organization_id, course_id, student_id, attempts, passed, failed, risk_level) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 4, 3, 1, ?)",
                courseId, studentId, riskLevel);
    }

    private void insertHistory(String key, int version, String jsonValue, String reason, String updatedBy) {
        jdbcTemplate.update("INSERT INTO administration.audit_entry (organization_id, occurred_at, event_type, "
                + "entity_type, entity_key, entity_label, actor_id, actor_kind, new_value, reason, source) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', now(), 'PARAMETER_CHANGED', "
                + "'GLOBAL_PARAMETER', ?, ?, ?, 'PERSON', CAST(? AS jsonb), ?, 'backoffice-service')",
                key, key, updatedBy, jsonValue, reason);
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", ADMIN_ROLES);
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

    /** The file as text, UTF-8, with the byte order mark removed. */
    private static String textOf(MockHttpServletResponse download) throws Exception {
        String text = new String(download.getContentAsByteArray(), StandardCharsets.UTF_8);
        return text.startsWith("﻿") ? text.substring(1) : text;
    }

    private static List<String> linesOf(MockHttpServletResponse download) throws Exception {
        return Arrays.asList(textOf(download).split("\r\n"));
    }

    private static String rowWith(MockHttpServletResponse download, String fragment) throws Exception {
        return linesOf(download).stream()
                .filter(line -> line.contains(fragment))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No row contains " + fragment));
    }
}
