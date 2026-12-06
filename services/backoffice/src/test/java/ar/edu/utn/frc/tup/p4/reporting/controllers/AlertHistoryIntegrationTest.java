package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertEvaluationEngine;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.jayway.jsonpath.JsonPath;

import java.util.List;
import java.util.UUID;
import java.math.BigDecimal;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SQL windows, wire names, validation and ADMIN authorization on real PostgreSQL. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
class AlertHistoryIntegrationTest {
    private static final String URL = "/api/backoffice/reports/alerts";
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));
    @Autowired
    private WebApplicationContext context;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AlertRepository alertRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private AlertEvaluationEngine alertEvaluationEngine;
    private MockMvc mvc;

    @DynamicPropertySource
    static void properties(final DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        jdbc.update("DELETE FROM reporting.alert");
        jdbc.update("DELETE FROM reporting.manual_alert");
        jdbc.update("DELETE FROM reporting.alert_threshold");
        jdbc.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                + "VALUES ('scoped-course', ?) ON CONFLICT (course_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
        for (int index = 0; index < 13; index++) {
            final UUID threshold = UUID.randomUUID();
            jdbc.update("INSERT INTO reporting.alert_threshold (organization_id, id, indicator, course_id, enabled, max_value, created_at) "
                    + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'FAILURE_RATE', ?, true, 30, now())", threshold,
                    index == 0 ? null : "threshold-course-" + index);
            jdbc.update("INSERT INTO reporting.alert "
                    + "(organization_id, id, threshold_id, indicator, course_id, current_value, status, triggered_at, details) "
                    + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 'FAILURE_RATE', ?, 45, ?, now() - (? * interval '1 minute'), ?)",
                    UUID.randomUUID(), threshold, index == 0 ? null : "course-1",
                    index < 8 ? "ACTIVE" : "RESOLVED", index, "Measured 45 percent");
            jdbc.update("INSERT INTO reporting.manual_alert "
                    + "(id, idempotency_key, organization_id, course_id, title, message, recipients, "
                    + "notices_count, created_by, created_at, request_hash) "
                    + "VALUES (?, ?, ?, 'course-1', 'Reminder', 'Exam tomorrow', 'ALL_COURSE', 2, "
                    + "'admin', now() - (? * interval '1 minute'), ?)",
                    UUID.randomUUID(), "history-" + index, TestOrganizations.ORGANIZATION_ID, index,
                    "a".repeat(64));
        }
    }

    @Test
    void alerts_secondPage_returnsOnlyWindowAndTotal() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?page=1&size=6"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(6)))
                .andExpect(jsonPath("$.total_elements").value(13))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(6))
                .andExpect(jsonPath("$.content[0].current_value").value(45))
                .andExpect(jsonPath("$.content[0].threshold_id").isNotEmpty());
    }

    @Test
    void alerts_combinedFiltersAndTranslatedSearch_countsAllMatches() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?size=2&status=ACTIVE&courseId=course-1&q=reprobacion&indicators=FAILURE_RATE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.total_elements").value(7));
        mvc.perform(admin("/page?platform=true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1));
        mvc.perform(admin("/page?q=missing"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
        mvc.perform(admin("/page?q=%25"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    void alerts_translatedCandidates_preserveExactCourseRestriction() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?q=missing&courses=course-1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(12));
        mvc.perform(admin("/page?q=missing&globalMatch=true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1));
        mvc.perform(admin("/page?q=missing&globalMatch=true&courseId=course-1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    void manual_secondPageAndOutOfRange_returnsBoundedHistory() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/manual/page?page=1&size=10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.total_elements").value(13))
                .andExpect(jsonPath("$.content[0].notices_count").value(2))
                .andExpect(jsonPath("$.content[0].replayed").value(false));
        mvc.perform(admin("/manual/page?page=99&size=10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.total_elements").value(13));
    }

    /** Gives every alert a distinct current value: 1 for the oldest, 13 for the newest. */
    private void numberAlertsFromOldestToNewest() {
        jdbc.update("UPDATE reporting.alert a SET current_value = r.n FROM ("
                + "SELECT id, row_number() OVER (ORDER BY triggered_at) AS n FROM reporting.alert) r "
                + "WHERE a.id = r.id");
    }

    private List<Integer> pageValues(final String path, final String field) throws Exception {
        final String body = mvc.perform(admin(path)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        final List<Object> raw = JsonPath.read(body, "$.content[*]." + field);
        return raw.stream().map(value -> value instanceof Number number ? number.intValue()
                : Integer.valueOf(value.toString())).toList();
    }

    private List<String> pageTexts(final String path, final String field) throws Exception {
        final String body = mvc.perform(admin(path)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        final List<Object> raw = JsonPath.read(body, "$.content[*]." + field);
        return raw.stream().map(Object::toString).toList();
    }

    @Test
    void alerts_noSort_keepsStatusThenNewestFirst() throws Exception {
        // GIVEN
        numberAlertsFromOldestToNewest();

        // WHEN
        final List<Integer> first = pageValues("/page?page=0&size=10", "current_value");

        // THEN the 8 ACTIVE rows (newest first) precede the RESOLVED ones, as before the sort existed
        assertEquals(List.of(13, 12, 11, 10, 9, 8, 7, 6, 5, 4), first);
    }

    @Test
    void alerts_sortByCurrentValueDesc_ordersTheWholeHistoryAcrossPages() throws Exception {
        // GIVEN
        numberAlertsFromOldestToNewest();

        // WHEN
        final List<Integer> first = pageValues("/page?page=0&size=6&sort=current_value,desc", "current_value");
        final List<Integer> second = pageValues("/page?page=1&size=6&sort=current_value,desc", "current_value");
        final List<Integer> third = pageValues("/page?page=2&size=6&sort=CURRENT_VALUE,DESC", "current_value");

        // THEN the order is global, not per page
        assertEquals(List.of(13, 12, 11, 10, 9, 8), first);
        assertEquals(List.of(7, 6, 5, 4, 3, 2), second);
        assertEquals(List.of(1), third);
    }

    @Test
    void alerts_sortByCurrentValueAsc_ordersTheWholeHistoryAcrossPages() throws Exception {
        // GIVEN
        numberAlertsFromOldestToNewest();

        // WHEN
        final List<Integer> first = pageValues("/page?page=0&size=7&sort=current_value", "current_value");
        final List<Integer> second = pageValues("/page?page=1&size=7&sort=current_value,asc", "current_value");

        // THEN
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), first);
        assertEquals(List.of(8, 9, 10, 11, 12, 13), second);
    }

    @Test
    void alerts_sortByStatusDesc_putsResolvedFirstThenNewestFirst() throws Exception {
        // GIVEN
        numberAlertsFromOldestToNewest();

        // WHEN
        final List<String> statuses = pageTexts("/page?page=0&size=7&sort=status,desc", "status");
        final List<Integer> values = pageValues("/page?page=0&size=7&sort=status,desc", "current_value");

        // THEN 5 RESOLVED rows (the oldest) first, newest first inside each status
        assertEquals(List.of("RESOLVED", "RESOLVED", "RESOLVED", "RESOLVED", "RESOLVED", "ACTIVE", "ACTIVE"),
                statuses);
        assertEquals(List.of(5, 4, 3, 2, 1, 13, 12), values);
    }

    @Test
    void alerts_sortByNotifiedAt_nullsLastAscendingAndFirstDescending() throws Exception {
        // GIVEN rows 1, 2 and 3 were notified, in that order; the other ten never were
        numberAlertsFromOldestToNewest();
        jdbc.update("UPDATE reporting.alert SET notified_at = triggered_at + interval '1 second', "
                + "notified_by = 'admin' WHERE current_value IN (1, 2, 3)");

        // WHEN
        final List<Integer> ascFirst = pageValues("/page?page=0&size=5&sort=notified_at,asc", "current_value");
        final List<Integer> ascSecond = pageValues("/page?page=1&size=5&sort=notified_at,asc", "current_value");
        final List<Integer> descFirst = pageValues("/page?page=0&size=5&sort=notified_at,desc", "current_value");
        final List<Integer> descSecond = pageValues("/page?page=1&size=5&sort=notified_at,desc", "current_value");

        // THEN ascending the null rows go last and descending first, as PostgreSQL does by default;
        // newest alert first among the null rows (the tie-break)
        assertEquals(List.of(1, 2, 3, 13, 12), ascFirst);
        assertEquals(List.of(11, 10, 9, 8, 7), ascSecond);
        assertEquals(List.of(13, 12, 11, 10, 9), descFirst);
        assertEquals(List.of(8, 7, 6, 5, 4), descSecond);
    }

    @Test
    void alerts_sortByIndicator_isAcceptedAndKeepsTheTotal() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?page=1&size=6&sort=indicator,desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(6)))
                .andExpect(jsonPath("$.total_elements").value(13));
    }

    @Test
    void alerts_sortByTriggeredAtAsc_ordersOldestFirst() throws Exception {
        // GIVEN
        numberAlertsFromOldestToNewest();

        // WHEN
        final List<Integer> first = pageValues("/page?page=0&size=4&sort=triggered_at,asc", "current_value");

        // THEN
        assertEquals(List.of(1, 2, 3, 4), first);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "unknown", "status,up"})
    void alerts_invalidSort_returnsBadRequest(final String sort) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?sort=" + sort)).andExpect(status().isBadRequest());
    }

    /** Titles T01 (oldest) to T13 (newest) and 1 to 13 notices, so each order is checkable. */
    private void labelManualAlertsFromOldestToNewest() {
        jdbc.update("UPDATE reporting.manual_alert m SET title = 'T' || lpad(r.n::text, 2, '0'), "
                + "notices_count = r.n FROM ("
                + "SELECT id, row_number() OVER (ORDER BY created_at) AS n FROM reporting.manual_alert) r "
                + "WHERE m.id = r.id");
    }

    @Test
    void manual_noSort_keepsNewestFirst() throws Exception {
        // GIVEN
        labelManualAlertsFromOldestToNewest();

        // WHEN
        final List<String> titles = pageTexts("/manual/page?page=0&size=4", "title");

        // THEN
        assertEquals(List.of("T13", "T12", "T11", "T10"), titles);
    }

    @Test
    void manual_sortByTitleAsc_ordersTheWholeHistoryAcrossPages() throws Exception {
        // GIVEN
        labelManualAlertsFromOldestToNewest();

        // WHEN
        final List<String> first = pageTexts("/manual/page?page=0&size=10&sort=title", "title");
        final List<String> second = pageTexts("/manual/page?page=1&size=10&sort=TITLE,ASC", "title");

        // THEN
        assertEquals(List.of("T01", "T02", "T03", "T04", "T05", "T06", "T07", "T08", "T09", "T10"), first);
        assertEquals(List.of("T11", "T12", "T13"), second);
    }

    @Test
    void manual_sortByNoticesCountDesc_ordersTheWholeHistoryAcrossPages() throws Exception {
        // GIVEN
        labelManualAlertsFromOldestToNewest();

        // WHEN
        final List<Integer> first = pageValues("/manual/page?page=0&size=10&sort=notices_count,desc",
                "notices_count");
        final List<Integer> second = pageValues("/manual/page?page=1&size=10&sort=notices_count,desc",
                "notices_count");

        // THEN
        assertEquals(List.of(13, 12, 11, 10, 9, 8, 7, 6, 5, 4), first);
        assertEquals(List.of(3, 2, 1), second);
    }

    @Test
    void manual_equalSortValues_fallBackToNewestFirst() throws Exception {
        // GIVEN all thirteen share the title Reminder
        // WHEN
        final List<String> ids = pageTexts("/manual/page?page=0&size=3&sort=title,asc", "id");
        final List<String> newest = pageTexts("/manual/page?page=0&size=3", "id");

        // THEN the tie-break is created_at desc, the same as the default order
        assertEquals(newest, ids);
    }

    @Test
    void manual_sortByCreatedAtAsc_ordersOldestFirst() throws Exception {
        // GIVEN
        labelManualAlertsFromOldestToNewest();

        // WHEN
        final List<String> titles = pageTexts("/manual/page?page=0&size=3&sort=created_at,asc", "title");

        // THEN
        assertEquals(List.of("T01", "T02", "T03"), titles);
    }

    @ParameterizedTest
    @ValueSource(strings = {"indicator", "notified_at", "title,sideways"})
    void manual_invalidSort_returnsBadRequest(final String sort) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/manual/page?sort=" + sort)).andExpect(status().isBadRequest());
    }

    @Test
    void summary_historyPresent_returnsCountsWithoutRows() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.active_alerts").value(8))
                .andExpect(jsonPath("$.manual_alerts").value(13));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101", "status=INVALID"})
    void alerts_invalidWindow_returnsBadRequest(final String query) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(admin("/page?" + query)).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/page", "/manual/page", "/summary"})
    void history_nonAdmin_returnsForbidden(final String path) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(get(URL + path).header("X-User-Id", "bf71fb39-c884-5276-ae96-b04038e2c1e4")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "PROFESSOR").header("X-Principal-Type", "user"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void historyPage_bothPrefixes_appliesHistoryFilters(final String prefix) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(get(prefix + "/page?platform=true").header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total_elements").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void scopedPage_bothPrefixes_returnsMatchingCourse(final String prefix) throws Exception {
        // GIVEN
        final UUID threshold = UUID.randomUUID();
        jdbc.update("INSERT INTO reporting.alert_threshold "
                + "(organization_id, id, indicator, course_id, enabled, max_value, created_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, 'FAILURE_RATE', 'scoped-course', true, 30, now())", threshold);
        jdbc.update("INSERT INTO reporting.alert "
                + "(organization_id, id, threshold_id, indicator, course_id, current_value, status, triggered_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, 'FAILURE_RATE', 'scoped-course', 45, 'ACTIVE', now())",
                UUID.randomUUID(), threshold);

        // WHEN / THEN
        mvc.perform(get(prefix + "/paged?courseId=scoped-course&size=6").header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].course_id").value("scoped-course"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void scopedPage_professorWithoutCourse_cannotReadPlatform(final String prefix) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(get(prefix + "/paged").header("X-User-Id", "bf71fb39-c884-5276-ae96-b04038e2c1e4")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "PROFESSOR").header("X-Principal-Type", "user"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts/page", "/api/reports/alerts/page",
            "/api/backoffice/reports/alerts/paged", "/api/reports/alerts/paged"})
    void pages_anonymous_returnsUnauthorized(final String path) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder admin(final String path) {
        return get(URL + path).header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void deleteAlert_existing_preservesRecordAndExcludesAllQueries(final String prefix) throws Exception {
        // GIVEN
        final UUID id = jdbc.queryForObject("SELECT id FROM reporting.alert WHERE course_id IS NULL", UUID.class);
        final UUID threshold = jdbc.queryForObject("SELECT threshold_id FROM reporting.alert WHERE id = ?", UUID.class, id);
        // WHEN
        mvc.perform(delete(prefix + "/" + id).header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isNoContent());
        // THEN
        assertNotNull(jdbc.queryForObject("SELECT deleted_at FROM reporting.alert WHERE id = ?", Object.class, id));
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM reporting.alert WHERE id = ?", String.class, id));
        assertTrue(alertRepository.findById(id).isEmpty());
        assertTrue(alertRepository.findByThresholdIdAndCourseIdAndStatus(threshold, null, AlertStatus.ACTIVE).isEmpty());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reporting.alert_threshold WHERE id = ?", Integer.class, threshold));
        mvc.perform(admin("/page?platform=true")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(0));
        mvc.perform(admin("/summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.active_alerts").value(7));
        mvc.perform(admin("?status=ACTIVE")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(7)));
        mvc.perform(admin("/paged?status=ACTIVE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(7));
        mvc.perform(post(URL + "/" + id + "/resolve").header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isNotFound());
        mvc.perform(post(URL + "/" + id + "/notify").header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(URL + "/" + id).header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isNotFound());
        // Removed active rows no longer occupy the unique slot, including global alerts.
        final UUID replacement = new TransactionTemplate(transactionManager).execute(transaction -> {
            final AlertThreshold definition = entityManager.find(AlertThreshold.class, threshold);
            final Alert regenerated = alertEvaluationEngine.evaluate(definition, null, new BigDecimal("46"))
                    .orElseThrow();
            entityManager.flush();
            return regenerated.getId();
        });
        assertNotNull(replacement);
        assertNotEquals(id, replacement);
        assertNotNull(jdbc.queryForObject("SELECT deleted_at FROM reporting.alert WHERE id = ?", Object.class, id));
        mvc.perform(admin("/page?platform=true")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(replacement.toString()))
                .andExpect(jsonPath("$.content[0].current_value").value(46));
    }

    @Test
    void deleteAlert_missing_returnsNotFound() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(delete(URL + "/" + UUID.randomUUID()).header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BACKOFFICE_ALERT_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/backoffice/reports/alerts", "/api/reports/alerts"})
    void deleteAlert_invalidUuid_returnsBadRequest(final String prefix) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(delete(prefix + "/not-a-uuid").header("X-User-Id", "10dc1588-56c6-5905-9cc9-66d0f50e3312")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", "ADMIN").header("X-Principal-Type", "user"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR"})
    void deleteAlert_nonAdmin_returnsForbidden(final String role) throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(delete(URL + "/" + UUID.randomUUID()).header("X-User-Id", "other")
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString())
                .header("X-User-Roles", role).header("X-Principal-Type", "user"))
                .andExpect(status().isForbidden());
    }

    @Test
    void deleteAlert_anonymous_returnsUnauthorized() throws Exception {
        // GIVEN / WHEN / THEN
        mvc.perform(delete(URL + "/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void metricUpdate_loadedBeforeDeletion_doesNotRestoreRemovedAlert() {
        // GIVEN
        final UUID id = jdbc.queryForObject("SELECT id FROM reporting.alert WHERE course_id IS NULL", UUID.class);
        final TransactionTemplate evaluation = new TransactionTemplate(transactionManager);
        final TransactionTemplate removal = new TransactionTemplate(transactionManager);
        removal.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // WHEN: a metric writer retains an entity loaded before a separate committed deletion.
        evaluation.executeWithoutResult(transaction -> {
            final Alert alert = alertRepository.findById(id).orElseThrow();
            removal.executeWithoutResult(other -> jdbc.update(
                    "UPDATE reporting.alert SET deleted_at = now() WHERE id = ?", id));
            alert.setCurrentValue(new BigDecimal("99.00"));
            entityManager.flush();
        });
        // THEN: the stale metric write cannot replace deleted_at with its old null value.
        assertNotNull(jdbc.queryForObject("SELECT deleted_at FROM reporting.alert WHERE id = ?", Object.class, id));
        assertTrue(alertRepository.findById(id).isEmpty());
    }
}
