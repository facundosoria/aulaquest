package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The audit export with the filters of GET /audit (#11866), through the whole path: POST
 * /reports/exports with `filters`, the job column, the background worker, PostgreSQL and the
 * download. Each test writes its rows under its own author, so the seeded history never mixes in.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("#11866 parameters audit export with the filters of GET /audit on PostgreSQL")
class ReportExportAuditFiltersIntegrationTest {

    private static final String EXPORTS_PATH = "/api/backoffice/reports/exports";
    private static final String ADMIN = "e5daed7a-1154-54e0-a26e-43b5a5bd94c6";
    private static final Duration GENERATION_TIMEOUT = Duration.ofSeconds(15);
    private static final String AUDIT_HEADER = "Fecha,Evento,Tipo,Recurso,Antes,Después,Motivo,Responsable";

    /** Marker of the history rows this class creates, so each test removes only its own. */
    private static final String HISTORY_MARKER = "it-11866";

    /** Rows an audit export holds at most (`ParameterAuditRows.MAX_AUDIT_ROWS`). */
    private static final int AUDIT_ROW_LIMIT = 20_000;

    /** Real PostgreSQL, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** T02 membership: not used by an ADMIN, but the context needs the bean. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    private final WebApplicationContext webApplicationContext;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Authors of the rows of this class: nobody else writes under them. */
    private final String author = UUID.randomUUID().toString();
    private final String otherAuthor = UUID.randomUUID().toString();
    /** Someone whose history is mostly exports of reports. */
    private final String exporter = UUID.randomUUID().toString();

    private MockMvc mockMvc;

    ReportExportAuditFiltersIntegrationTest(WebApplicationContext webApplicationContext, JdbcTemplate jdbcTemplate) {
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
        clean();
        Instant now = Instant.now();
        insertAudit("PAR-13", HISTORY_MARKER + " recent of the author", author, now.minus(2, ChronoUnit.DAYS));
        insertAudit("PAR-13", HISTORY_MARKER + " old of the author", author, now.minus(20, ChronoUnit.DAYS));
        insertAudit("PAR-01", HISTORY_MARKER + " recent of another", otherAuthor,
                now.minus(2, ChronoUnit.DAYS));
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM reporting.export_job");
        jdbcTemplate.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbcTemplate.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbcTemplate.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    @Test
    @DisplayName("An author and a period keep only the rows of that author in that period")
    void auditExport_authorAndPeriod_keepsOnlyThoseRows() throws Exception {
        // GIVEN two rows of the author, one recent and one old, and a recent one of someone else
        String filters = "{\"actor_id\":\"" + author + "\",\"from\":\"" + daysAgo(7) + "\",\"to\":\"" + daysAgo(0)
                + "\"}";

        // WHEN the audit of the last week of that author is exported
        List<String> lines = linesOf(exportAndDownload(filters, "CSV"));

        // THEN only the recent row of the author is in the file, under the usual headers
        assertThat(lines.get(0)).isEqualTo(AUDIT_HEADER);
        assertThat(lines.subList(1, lines.size())).singleElement().asString()
                .contains(",Actualización de parámetro,Parámetro global,PAR-13,").contains("recent of the author");
    }

    @Test
    @DisplayName("A resource keeps only the rows of that parameter")
    void auditExport_resource_keepsOnlyThatParameter() throws Exception {
        // GIVEN rows of PAR-13 and of PAR-01; the author keeps the seeded history out
        String filters = "{\"resource\":\"PAR-01\",\"actor_id\":\"" + otherAuthor + "\"}";

        // WHEN the audit of PAR-01 is exported
        List<String> lines = linesOf(exportAndDownload(filters, "CSV"));

        // THEN only its row is there
        assertThat(lines.subList(1, lines.size())).singleElement().asString()
                .contains(",Actualización de parámetro,Parámetro global,PAR-01,");
    }

    @Test
    @DisplayName("Only definition creations, with none written by the author, is refused for lack of data")
    void auditExport_onlyCreationsOfTheAuthor_isRefusedWithNoData() throws Exception {
        // GIVEN the author changed parameters but created no definition
        String filters = "{\"actor_id\":\"" + author + "\",\"event_type\":[\"PARAMETER_DEFINITION_CREATED\"]}";

        // WHEN only the creations are exported, in every format / THEN none is accepted and no job exists
        assertRefusedForEveryFormat(filters);
    }

    @Test
    @DisplayName("Someone who only exported reports has no history to export: refused for lack of data")
    void auditExport_onlyReportExports_isRefusedWithNoData() throws Exception {
        // GIVEN the exporter only exported reports, which an audit export leaves out
        insertExports(exporter, 3);
        String filters = "{\"actor_id\":\"" + exporter + "\"}";

        // WHEN the history of the exporter is exported / THEN no format is accepted and no job exists
        assertRefusedForEveryFormat(filters);
    }

    @Test
    @DisplayName("Exports of reports do not count toward the row limit of an audit export")
    void auditExport_manyReportExportsAndOneChange_isNotTooLarge() throws Exception {
        // GIVEN more exports than the limit of a file, and one real change, all of the exporter
        insertExports(exporter, AUDIT_ROW_LIMIT);
        insertAudit("PAR-13", HISTORY_MARKER + " change of the exporter", exporter,
                Instant.now().minus(1, ChronoUnit.DAYS));
        String filters = "{\"actor_id\":\"" + exporter + "\"}";

        // WHEN the history of the exporter is exported
        List<String> lines = linesOf(exportAndDownload(filters, "CSV"));

        // THEN it is accepted and holds only the change
        assertThat(lines.subList(1, lines.size())).singleElement().asString()
                .contains("Actualización de parámetro");
    }

    @Test
    @DisplayName("Event types the history does not hold, alone, are refused for lack of data")
    void auditExport_onlyForeignEventTypes_isRefusedWithNoData() throws Exception {
        // GIVEN a theme of the screen whose events are not parameter history
        String filters = "{\"actor_id\":\"" + author + "\",\"event_type\":[\"ADMIN_ASSIGNED\",\"ADMIN_REVOKED\"]}";

        // WHEN it is exported, as GET /audit answers an empty page / THEN no format is accepted and no job exists
        assertRefusedForEveryFormat(filters);
    }

    @Test
    @DisplayName("The PDF of a filtered audit is generated and the job keeps the filters by their wire names")
    void auditExport_pdfWithFilters_isGeneratedAndKeepsTheFilters() throws Exception {
        // GIVEN the filters of the screen
        String filters = "{\"actor_id\":\"" + author + "\",\"event_type\":[\"PARAMETER_CHANGED\"],\"from\":\""
                + daysAgo(7) + "\"}";

        // WHEN the audit is exported to PDF
        MockHttpServletResponse download = exportAndDownload(filters, "PDF");

        // THEN it is a PDF
        assertThat(download.getContentType()).startsWith("application/pdf");
        assertThat(new String(Arrays.copyOf(download.getContentAsByteArray(), 4), StandardCharsets.US_ASCII))
                .isEqualTo("%PDF");
        // THEN the job stored the filters as they travel, with the instant in ISO-8601
        String stored = jdbcTemplate.queryForObject("SELECT filters::text FROM reporting.export_job", String.class);
        JsonNode column = objectMapper.readTree(stored);
        assertThat(column.get("actor_id").asText()).isEqualTo(author);
        assertThat(column.get("event_type").get(0).asText()).isEqualTo("PARAMETER_CHANGED");
        assertThat(column.get("from").asText()).isEqualTo(daysAgo(7));
        assertThat(column.has("resource")).isFalse();
    }

    @Test
    @DisplayName("An audit export without filters stores none and keeps reading the whole history")
    void auditExport_withoutFilters_storesNone() throws Exception {
        // GIVEN no filters
        // WHEN the audit is exported
        List<String> lines = linesOf(exportAndDownload(null, "CSV"));

        // THEN every row of this class is there, seeds aside, and the column stays empty
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("recent of the author"))
                .anySatisfy(line -> assertThat(line).contains("old of the author"))
                .anySatisfy(line -> assertThat(line).contains("recent of another"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job WHERE filters IS NULL",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Filters on another report type are refused with 400 and nothing is queued")
    void exportRequest_filtersOnAnotherType_isRefused() throws Exception {
        // GIVEN filters sent with a report they do not belong to
        String body = "{\"export_type\":\"COHORT_SUMMARY\",\"course_id\":\"C-1\",\"filters\":{\"resource\":\"PAR-13\"}}";

        // WHEN / THEN
        mockMvc.perform(as(exportRequest(body))).andExpect(status().isBadRequest());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class)).isZero();
    }

    @Test
    @DisplayName("A period that ends before it starts is refused with 400 and nothing is queued")
    void exportRequest_invertedPeriod_isRefused() throws Exception {
        // GIVEN from after to
        String body = "{\"export_type\":\"PARAMETERS_AUDIT\",\"filters\":{\"from\":\"" + daysAgo(1) + "\",\"to\":\""
                + daysAgo(3) + "\"}}";

        // WHEN / THEN
        mockMvc.perform(as(exportRequest(body))).andExpect(status().isBadRequest());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.export_job", Integer.class)).isZero();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Requests the audit export as an ADMIN, waits for the worker and downloads the file. */
    // A report with no rows is refused when it is requested, before any job exists, whatever the format.
    private void assertRefusedForEveryFormat(String filters) throws Exception {
        for (String format : List.of("CSV", "PDF", "XLSX")) {
            String body = "{\"export_type\":\"PARAMETERS_AUDIT\",\"format\":\"" + format + "\",\"filters\":"
                    + filters + "}";
            mockMvc.perform(as(exportRequest(body)))
                    .andExpect(status().is(422))
                    .andExpect(jsonPath("$.code").value("BACKOFFICE_EXPORT_NO_DATA"));
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reporting.export_job", Integer.class)).isZero();
    }

    private MockHttpServletResponse exportAndDownload(String filters, String format) throws Exception {
        String body = "{\"export_type\":\"PARAMETERS_AUDIT\",\"format\":\"" + format + "\""
                + (filters == null ? "" : ",\"filters\":" + filters) + "}";
        MvcResult requested = mockMvc.perform(as(exportRequest(body)))
                .andExpect(status().isAccepted())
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

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", ADMIN)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN");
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

    /** Writes an audit entry directly, independent of history backfills. */
    private void insertAudit(String key, String reason, String actorId, Instant occurredAt) {
        jdbcTemplate.update("INSERT INTO administration.audit_entry "
                        + "(organization_id,occurred_at,event_type,entity_type,entity_key,entity_label,"
                        + "actor_id,actor_kind,new_value,reason,source) "
                        + "VALUES (?,?,'PARAMETER_CHANGED','GLOBAL_PARAMETER',?,?,?,'PERSON','7'::jsonb,?,?)",
                TestOrganizations.ORGANIZATION_ID, occurredAt.atOffset(ZoneOffset.UTC), key, key,
                actorId, reason, "export-filter-test");
    }
    /** Inserts exports of reports of an actor in one statement, an hour apart. */
    private void insertExports(String actorId, int count) {
        jdbcTemplate.update("INSERT INTO administration.audit_entry "
                        + "(organization_id,occurred_at,event_type,entity_type,entity_key,entity_label,"
                        + "actor_id,actor_kind,new_value,reason,source) "
                        + "SELECT ?, now() - make_interval(hours => n), 'REPORT_EXPORTED','REPORT_EXPORT',"
                        + "'PARAMETERS_AUDIT','PARAMETERS_AUDIT',?,'PERSON','{}'::jsonb,?,? "
                        + "FROM generate_series(1, ?) AS n",
                TestOrganizations.ORGANIZATION_ID, actorId, HISTORY_MARKER + " export", "export-filter-test",
                count);
    }

    /** An instant some days ago, at whole seconds, as ISO-8601 in UTC. */
    private static String daysAgo(int days) {
        return Instant.now().truncatedTo(ChronoUnit.HOURS).minus(days, ChronoUnit.DAYS).toString();
    }

    /** The file as text, UTF-8, with the byte order mark removed, one line per row. */
    private static List<String> linesOf(MockHttpServletResponse download) throws Exception {
        String text = new String(download.getContentAsByteArray(), StandardCharsets.UTF_8);
        String clean = text.startsWith("﻿") ? text.substring(1) : text;
        return Arrays.asList(clean.split("\r\n"));
    }
}
