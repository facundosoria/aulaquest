package ar.edu.utn.frc.tup.p4.administration.controllers.audit;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AdministrativeAuditQueryServiceImpl;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies HTTP audit reads against the production PostgreSQL schema. */
@Tag("integration")
@DisplayName("Database-paged organization audit reads")
@Testcontainers
@SpringBootTest(classes = AuditReadIntegrationTest.AuditReadConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class AuditReadIntegrationTest {

    /** Isolated production-compatible database. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("db/audit-entry-foundation-init.sql");
    /** Tenant whose trusted request context owns the query. */
    private static final UUID ORGANIZATION_ID = new UUID(0L, 1L);
    /** Different tenant used to detect omitted organization predicates. */
    private static final UUID OTHER_ORGANIZATION = new UUID(0L, 2L);
    /** Course used by the matching subset. */
    private static final UUID COURSE_ID = new UUID(0L, 3L);
    /** Different course used by excluded rows. */
    private static final UUID OTHER_COURSE = new UUID(0L, 4L);
    /** Deterministic UTC fixture origin. */
    private static final Instant BASE = Instant.parse("2026-10-01T12:00:00Z");
    /** More than two visible pages of persisted data. */
    private static final int FIXTURE_SIZE = 150;
    /** Public default page size. */
    private static final int PAGE_SIZE = 50;
    /** Regression size beyond the former actor-name cap. */
    private static final int LARGE_SIZE = 2500;
    /** Offset beyond the former in-memory sort limit. */
    private static final int LARGE_OFFSET = 2000;
    /** Number of repeated entity keys in the fixture. */
    private static final int KEY_GROUPS = 9;
    /** Number of repeated historical labels in the fixture. */
    private static final int LABEL_GROUPS = 7;
    /** Repeated timestamps exercise the final UUID tie-break. */
    private static final int TIME_GROUPS = 11;
    /** Every third row belongs to the target course. */
    private static final int COURSE_GROUPS = 3;
    /** Every fifth row has no historical actor name. */
    private static final int NULL_ACTOR_GROUPS = 5;
    /** Reserved fixture identifier outside generated ranges. */
    private static final long EXTRA_ID = 10000L;
    /** Full persisted fixture inserted independently of recorder logic. */
    private static final String INSERT = "INSERT INTO administration.audit_entry "
            + "(id, organization_id, occurred_at, event_type, entity_type, entity_key, entity_label, "
            + "actor_id, actor_name, actor_role, actor_kind, old_value, new_value, reason, course_id, "
            + "correlation_id, source) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ADMIN', 'PERSON', "
            + "'{\"before\":1}'::jsonb, '{\"after\":2}'::jsonb, ?, ?, 'read-test-trace', 'read-test-service')";
    /** Real controller whose service and repository remain Spring-managed. */
    private final AdministrativeAuditController controller;
    /** Direct inserts avoid relying on another work unit's recorder. */
    private final JdbcTemplate jdbc;
    /** Independent JSON reader for assertions on the public wire contract. */
    private final ObjectMapper json = new ObjectMapper();
    /** MVC boundary without unrelated security filters or test modules. */
    private MockMvc mockMvc;

    /** Builds the HTTP boundary around the real Spring-managed controller. */
    @BeforeEach
    void configureMvc() {
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/backoffice").build();
    }

    /** Registers the focused V178 migration and PostgreSQL persistence.
     * @param registry dynamic test properties
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.show-sql", () -> "false");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.schemas", () -> "administration");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("spring.flyway.baseline-on-migrate", () -> "true");
        registry.add("spring.flyway.baseline-version", () -> "177");
        registry.add("spring.flyway.target", () -> "178");
    }

    /** Clears append-only entries by disabling the truncate trigger only during test cleanup. */
    @AfterEach
    void cleanAuditEntries() {
        GatewayIdentityTestSupport.clear();
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Checks all primary directions over the full result, not just a page.
     * @param field public sort field
     * @param direction requested direction
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest(name = "{0},{1} orders every page")
    @CsvSource({"occurred_at,asc", "occurred_at,desc", "entity_key,asc", "entity_key,desc",
            "entity_name,asc", "entity_name,desc", "actor_name,asc", "actor_name,desc",
            "event_type,asc", "event_type,desc", "entity_type,asc", "entity_type,desc"})
    @DisplayName("Every sort is database-wide and stable across three pages")
    void findAuditEvents_allSortDirections_returnsStableFullResult(String field, String direction) throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(FIXTURE_SIZE);
        List<String> expected = rows.stream().sorted(order(field, direction)).map(row -> row.getId().toString()).toList();
        List<String> actual = new ArrayList<>();
        // WHEN
        for (int offset = 0; offset < FIXTURE_SIZE; offset += PAGE_SIZE) {
            JsonNode page = request(audit().param("sort", field + "," + direction)
                    .param("limit", String.valueOf(PAGE_SIZE)).param("offset", String.valueOf(offset)));
            actual.addAll(ids(page));
            assertThat(page.path("total").asInt()).isEqualTo(FIXTURE_SIZE);
            assertThat(page.path("sort_applied").asBoolean()).isTrue();
            assertThat(ids(page)).containsExactlyElementsOf(expected.subList(offset, offset + PAGE_SIZE));
            assertNextOffset(page, offset + PAGE_SIZE, FIXTURE_SIZE);
        }
        // THEN
        assertThat(actual).containsExactlyElementsOf(expected).doesNotHaveDuplicates();
    }

    /** Checks case folding and explicit null precedence independently.
     * @param direction requested actor direction
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"asc", "desc"})
    @DisplayName("Actor names ignore case and nulls remain last in both directions")
    void findAuditEvents_actorNames_placesNullsLast(String direction) throws Exception {
        // GIVEN
        insert(List.of(row(EXTRA_ID, "K", "Label", "Zoe", "Reason"),
                row(EXTRA_ID + 1, "K", "Label", "ana", "Reason"),
                row(EXTRA_ID + 2, "K", "Label", null, "Reason")));
        // WHEN
        JsonNode page = request(audit().param("sort", "actor_name," + direction));
        // THEN
        List<String> names = new ArrayList<>();
        page.path("items").forEach(item -> names.add(item.path("actor_name").isNull()
                ? null : item.path("actor_name").asText()));
        assertThat(names).containsExactlyElementsOf("asc".equals(direction)
                ? Arrays.asList("ana", "Zoe", null) : Arrays.asList("Zoe", "ana", null));
        assertThat(page.path("sort_applied").asBoolean()).isTrue();
    }

    /** Checks the removed actor-name cap beyond its former limit.
     * @param direction requested actor direction
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"asc", "desc"})
    @DisplayName("Actor-name sorting still applies to 2500 persisted rows")
    void findAuditEvents_largeActorResult_sortsBeyondFormerCap(String direction) throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(LARGE_SIZE);
        List<String> expected = rows.stream().sorted(order("actor_name", direction))
                .skip(LARGE_OFFSET).limit(PAGE_SIZE).map(row -> row.getId().toString()).toList();
        // WHEN
        JsonNode page = request(audit().param("sort", "actor_name," + direction)
                .param("offset", String.valueOf(LARGE_OFFSET)).param("limit", String.valueOf(PAGE_SIZE)));
        JsonNode firstPage = request(audit().param("sort", "actor_name," + direction));
        // THEN
        assertThat(ids(page)).containsExactlyElementsOf(expected);
        assertThat(ids(firstPage)).containsExactlyElementsOf(rows.stream().sorted(order("actor_name", direction))
                .limit(PAGE_SIZE).map(row -> row.getId().toString()).toList());
        assertThat(page.path("total").asInt()).isEqualTo(LARGE_SIZE);
        assertThat(page.path("next_offset").asInt()).isEqualTo(LARGE_OFFSET + PAGE_SIZE);
        assertThat(page.path("sort_applied").asBoolean()).isTrue();
    }

    /** Checks every searchable stored field independently of the others.
     * @param field field carrying the matching text
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"key", "label", "actor", "reason"})
    @DisplayName("Trimmed, case-insensitive search matches every documented field")
    void findAuditEvents_textInEachField_matchesLiteralPartialText(String field) throws Exception {
        // GIVEN
        seed(FIXTURE_SIZE);
        String text = "prefix umbral suffix";
        FixtureRow match = row(EXTRA_ID, "key".equals(field) ? text : "KEY",
                "label".equals(field) ? text : "Label", "actor".equals(field) ? text : null,
                "reason".equals(field) ? text : null);
        insert(List.of(match));
        // WHEN
        JsonNode page = request(audit().param("q", "  UMBRAL  "));
        // THEN
        assertThat(ids(page)).containsExactly(match.getId().toString());
        assertThat(page.path("total").asInt()).isEqualTo(1);
        assertThat(page.path("next_offset").isNull()).isTrue();
    }

    /** Verifies {@code q} matches {@code actor_id} exactly without substring false positives.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("Search matches exact actor_id without partial false positives")
    void findAuditEvents_queryText_matchesExactActorId() throws Exception {
        // GIVEN
        seed(FIXTURE_SIZE);
        FixtureRow match = row(EXTRA_ID, "KEY", "Label", null, null).toBuilder()
                .actorId("actor-99").build();
        FixtureRow substringDecoy = row(EXTRA_ID + 1, "KEY", "Label", null, null).toBuilder()
                .actorId("actor-990").build();
        insert(List.of(match, substringDecoy));
        // WHEN
        JsonNode page = request(audit().param("q", "  actor-99  "));
        // THEN
        assertThat(ids(page)).containsExactly(match.getId().toString());
        assertThat(page.path("total").asInt()).isEqualTo(1);
    }

    /** Checks escaped LIKE metacharacters against a would-be wildcard match.
     * @param text literal query text
     * @param decoy text that would match unescaped SQL LIKE
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @CsvSource({"50%,50percent", "under_score,underXscore", "path\\segment,pathsegment"})
    @DisplayName("Search escapes percent, underscore and backslash")
    void findAuditEvents_likeMetacharacters_matchesOnlyLiteralText(String text, String decoy) throws Exception {
        // GIVEN
        seed(FIXTURE_SIZE);
        FixtureRow match = row(EXTRA_ID, "KEY", "prefix " + text + " suffix", null, null);
        insert(List.of(match, row(EXTRA_ID + 1, "KEY", "prefix " + decoy + " suffix", null, null)));
        // WHEN
        JsonNode page = request(audit().param("q", text));
        // THEN
        assertThat(ids(page)).containsExactly(match.getId().toString());
        assertThat(page.path("total").asInt()).isEqualTo(1);
    }

    /** Checks that lowercasing does not accidentally remove accents.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("Search distinguishes accented and unaccented text")
    void findAuditEvents_accents_distinguishesAccentedText() throws Exception {
        // GIVEN
        FixtureRow match = row(EXTRA_ID, "KEY", "umbral", null, null);
        insert(List.of(match, row(EXTRA_ID + 1, "KEY", "\u00fambral", null, null)));
        // WHEN
        JsonNode page = request(audit().param("q", "UMBRAL"));
        // THEN
        assertThat(ids(page)).containsExactly(match.getId().toString());
    }

    /** Checks exact scalar filters, type membership and inclusive date bounds.
     * @param field query parameter
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"resource", "actorId", "eventType", "entityType", "courseId", "from", "to"})
    @DisplayName("Every filter restricts the complete database result")
    void findAuditEvents_eachFilter_returnsOnlyMatchingRows(String field) throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(FIXTURE_SIZE);
        MockHttpServletRequestBuilder query = audit().param("limit", "100");
        Predicate<FixtureRow> matches = filter(field, query);
        List<String> expected = rows.stream().filter(matches).sorted(order("occurred_at", "desc"))
                .map(row -> row.getId().toString()).toList();
        // WHEN
        JsonNode page = request(query);
        // THEN
        assertThat(ids(page)).containsExactlyElementsOf(expected);
        assertThat(page.path("total").asInt()).isEqualTo(expected.size());
        assertThat(page.path("next_offset").isNull()).isTrue();
    }

    /** Checks repeatable and comma-separated type parameters.
     * @param parameter type parameter
     * @throws Exception when the HTTP exchange fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"eventType", "entityType"})
    @DisplayName("Repeated and comma-separated type values use OR membership")
    void findAuditEvents_multipleTypes_returnsAnyRequestedType(String parameter) throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(FIXTURE_SIZE);
        boolean events = "eventType".equals(parameter);
        String first = events ? "PARAMETER_CHANGED" : "GLOBAL_PARAMETER";
        String second = events ? "COURSE_UPDATED" : "COURSE";
        List<String> expected = rows.stream().filter(row -> {
            String value = events ? row.getEventType() : row.getEntityType();
            return first.equals(value) || second.equals(value);
        }).sorted(order("occurred_at", "desc")).map(row -> row.getId().toString()).toList();
        // WHEN
        JsonNode comma = request(audit().param(parameter, first + "," + second).param("limit", "100"));
        JsonNode repeated = request(audit().param(parameter, first, second).param("limit", "100"));
        // THEN
        assertThat(ids(comma)).containsExactlyElementsOf(expected);
        assertThat(ids(repeated)).containsExactlyElementsOf(expected);
        assertThat(comma.path("total").asInt()).isEqualTo(expected.size());
        assertThat(repeated.path("total").asInt()).isEqualTo(expected.size());
    }

    /** Checks AND semantics and exact inclusive lower and upper instants.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("All filters combine with AND and identical date bounds are inclusive")
    void findAuditEvents_combinedFilters_matchesOnlyCompleteIntersection() throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(FIXTURE_SIZE);
        FixtureRow target = rows.getFirst();
        List<String> expected = rows.stream().filter(row -> row.getEntityKey().equals(target.getEntityKey())
                && row.getActorId().equals(target.getActorId()) && row.getEventType().equals(target.getEventType())
                && row.getEntityType().equals(target.getEntityType()) && row.getCourseId().equals(COURSE_ID)
                && row.getOccurredAt().equals(BASE) && row.getReason().contains("reason"))
                .sorted(order("occurred_at", "desc")).map(row -> row.getId().toString()).toList();
        // WHEN
        JsonNode page = request(audit().param("resource", target.getEntityKey())
                .param("actorId", target.getActorId()).param("eventType", target.getEventType())
                .param("entityType", target.getEntityType()).param("courseId", COURSE_ID.toString())
                .param("from", BASE.toString()).param("to", BASE.toString()).param("q", "REASON"));
        // THEN
        assertThat(expected).isNotEmpty();
        assertThat(ids(page)).containsExactlyElementsOf(expected);
        assertThat(page.path("total").asInt()).isEqualTo(expected.size());
    }

    /** Checks that unknown future event types are not rejected or shortcut.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("An unknown event type returns a successful empty page")
    void findAuditEvents_unknownEventType_returnsEmptyPage() throws Exception {
        // GIVEN
        seed(FIXTURE_SIZE);
        // WHEN
        JsonNode page = request(audit().param("eventType", "FUTURE_UNKNOWN_EVENT"));
        // THEN
        assertThat(ids(page)).isEmpty();
        assertThat(page.path("total").asInt()).isZero();
        assertThat(page.path("next_offset").isNull()).isTrue();
        assertThat(page.path("sort_applied").asBoolean()).isTrue();
    }

    /** Checks the organization predicate with and without optional filters.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("Cross-organization entries never appear in items or totals")
    void findAuditEvents_otherOrganization_neverLeaksRows() throws Exception {
        // GIVEN
        seed(FIXTURE_SIZE);
        FixtureRow foreign = row(EXTRA_ID, "FOREIGN", "Foreign marker", "Foreign actor", "Foreign reason")
                .toBuilder().organizationId(OTHER_ORGANIZATION).build();
        insert(List.of(foreign));
        // WHEN
        JsonNode own = request(audit());
        JsonNode foreignQuery = request(audit().param("q", "Foreign"));
        JsonNode foreignTenant = request(GatewayIdentityTestSupport.asUser(get("/api/backoffice/audit")
                .header(OrganizationContext.ORGANIZATION_HEADER, OTHER_ORGANIZATION.toString()), "ADMIN"));
        // THEN
        assertThat(own.path("total").asInt()).isEqualTo(FIXTURE_SIZE);
        assertThat(ids(own)).doesNotContain(foreign.getId().toString());
        assertThat(foreignQuery.path("total").asInt()).isZero();
        assertThat(ids(foreignTenant)).containsExactly(foreign.getId().toString());
    }

    /** Checks defaults, last-page accounting and additive response fields.
     * @throws Exception when the HTTP exchange fails
     */
    @Test
    @DisplayName("Default paging, totals, next offsets and stored response fields are preserved")
    void findAuditEvents_defaultAndFinalPages_returnsCompleteContract() throws Exception {
        // GIVEN
        List<FixtureRow> rows = seed(FIXTURE_SIZE);
        FixtureRow first = rows.stream().sorted(order("occurred_at", "desc")).findFirst().orElseThrow();
        // WHEN
        JsonNode page = request(audit());
        JsonNode last = request(audit().param("offset", String.valueOf(FIXTURE_SIZE - 1)));
        JsonNode beyond = request(audit().param("offset", String.valueOf(FIXTURE_SIZE)));
        // THEN
        assertThat(ids(page)).hasSize(PAGE_SIZE).first().isEqualTo(first.getId().toString());
        assertThat(page.path("total").asInt()).isEqualTo(FIXTURE_SIZE);
        assertThat(page.path("next_offset").asInt()).isEqualTo(PAGE_SIZE);
        assertThat(ids(last)).hasSize(1);
        assertThat(last.path("next_offset").isNull()).isTrue();
        assertThat(ids(beyond)).isEmpty();
        assertThat(beyond.path("total").asInt()).isEqualTo(FIXTURE_SIZE);
        assertThat(beyond.path("next_offset").isNull()).isTrue();
        JsonNode item = page.path("items").get(0);
        assertThat(item.path("summary_label").asText()).isEqualTo(first.getEntityLabel());
        assertThat(item.path("reason").asText()).isEqualTo(first.getReason());
        assertThat(item.path("course_id").asText()).isEqualTo(first.getCourseId().toString());
        assertThat(item.path("role").asText()).isEqualTo("ADMIN");
        assertThat(item.path("actor_kind").asText()).isEqualTo("PERSON");
        assertThat(item.has("actorKind")).isFalse();
        assertThat(item.path("source").asText()).isEqualTo("read-test-service");
        assertThat(item.path("correlation_id").asText()).isEqualTo("read-test-trace");
        assertThat(item.path("old_value").path("before").asInt()).isEqualTo(1);
        assertThat(item.path("new_value").path("after").asInt()).isEqualTo(2);
        assertThat(item.path("payload").path("resource").asText()).isEqualTo(first.getEntityKey());
        assertThat(item.path("payload").path("reason").asText()).isEqualTo(first.getReason());
        assertThat(item.path("payload").path("value")).isEqualTo(item.path("new_value"));
        assertThat(item.path("payload").has("version")).isFalse();
    }

    /** Builds a trusted organization GET request.
     * @return HTTP request builder
     */
    private MockHttpServletRequestBuilder audit() {
        return GatewayIdentityTestSupport.asUser(get("/api/backoffice/audit")
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()), "ADMIN");
    }

    /** Executes the real MVC to service to repository path.
     * @param builder request with optional query parameters
     * @return parsed response body
     * @throws Exception when the exchange or JSON parsing fails
     */
    private JsonNode request(MockHttpServletRequestBuilder builder) throws Exception {
        String body = mockMvc.perform(builder).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    /** Extracts stable event identifiers from the response.
     * @param page parsed public page
     * @return event IDs in response order
     */
    private static List<String> ids(JsonNode page) {
        List<String> values = new ArrayList<>();
        page.path("items").forEach(item -> values.add(item.path("event_id").asText()));
        return values;
    }

    /** Asserts the public next-offset nullable convention.
     * @param page parsed public page
     * @param next next position
     * @param total complete matching count
     */
    private static void assertNextOffset(JsonNode page, int next, int total) {
        if (next < total) {
            assertThat(page.path("next_offset").asInt()).isEqualTo(next);
        } else {
            assertThat(page.path("next_offset").isNull()).isTrue();
        }
    }

    /** Inserts deterministic duplicate-rich fixtures using direct SQL.
     * @param size number of audit entries
     * @return independently sortable fixture rows
     */
    private List<FixtureRow> seed(int size) {
        List<FixtureRow> rows = new ArrayList<>();
        List<String> actors = List.of("Zoe", "ana", "Bob", "ANA");
        List<String> events = List.of("PARAMETER_CHANGED", "COURSE_UPDATED", "LATER_PHASE_EVENT");
        List<String> entities = List.of("GLOBAL_PARAMETER", "COURSE", "LATER_PHASE_ENTITY");
        for (int index = 0; index < size; index++) {
            rows.add(row(index + 1L, "KEY-" + index % KEY_GROUPS,
                    (index % 2 == 0 ? "label-" : "LABEL-") + index % LABEL_GROUPS,
                    index % NULL_ACTOR_GROUPS == 0 ? null : actors.get(index % actors.size()), "reason " + index)
                    .toBuilder().occurredAt(BASE.plusSeconds(index % TIME_GROUPS))
                    .eventType(events.get(index % events.size())).entityType(entities.get(index % entities.size()))
                    .actorId("actor-" + index % 2).courseId(index % COURSE_GROUPS == 0 ? COURSE_ID : OTHER_COURSE)
                    .build());
        }
        insert(rows);
        return rows;
    }

    /** Creates a complete fixture independently of domain event writers. */
    private static FixtureRow row(long id, String key, String label, String actor, String reason) {
        return FixtureRow.builder().id(new UUID(0L, id)).organizationId(ORGANIZATION_ID).occurredAt(BASE)
                .eventType("PARAMETER_CHANGED").entityType("GLOBAL_PARAMETER").entityKey(key).entityLabel(label)
                .actorId("actor-0").actorName(actor).reason(reason).courseId(COURSE_ID).build();
    }

    /** Persists all provided rows with SQL rather than the service under test.
     * @param rows fixture rows
     */
    private void insert(List<FixtureRow> rows) {
        List<Object[]> parameters = rows.stream().map(row -> new Object[]{row.getId(), row.getOrganizationId(),
                OffsetDateTime.ofInstant(row.getOccurredAt(), ZoneOffset.UTC), row.getEventType(), row.getEntityType(),
                row.getEntityKey(), row.getEntityLabel(), row.getActorId(), row.getActorName(), row.getReason(),
                row.getCourseId()}).toList();
        jdbc.batchUpdate(INSERT, parameters);
    }

    /** Defines an independent expected ordering, including null precedence.
     * @param field public primary field
     * @param direction primary direction
     * @return expected row comparator
     */
    private static Comparator<FixtureRow> order(String field, String direction) {
        boolean descending = "desc".equals(direction);
        Comparator<FixtureRow> primary = switch (field) {
            case "occurred_at" -> Comparator.comparing(FixtureRow::getOccurredAt);
            case "entity_key" -> Comparator.comparing(FixtureRow::getEntityKey);
            case "entity_name" -> Comparator.comparing(row -> row.getEntityLabel().toLowerCase(Locale.ROOT));
            case "actor_name" -> Comparator.comparing(FixtureRow::getActorName,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
            case "event_type" -> Comparator.comparing(FixtureRow::getEventType);
            case "entity_type" -> Comparator.comparing(FixtureRow::getEntityType);
            default -> throw new IllegalArgumentException("Unknown fixture sort field: " + field);
        };
        if (descending) {
            primary = "actor_name".equals(field)
                    ? Comparator.comparing(FixtureRow::getActorName,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER.reversed())) : primary.reversed();
        }
        if (!"occurred_at".equals(field)) {
            primary = primary.thenComparing(FixtureRow::getOccurredAt, Comparator.reverseOrder());
        }
        return primary.thenComparing(FixtureRow::getId, Comparator.reverseOrder());
    }

    /** Supplies an independently evaluated predicate and matching HTTP filter.
     * @param field filter field
     * @param query request to populate
     * @return expected fixture predicate
     */
    private static Predicate<FixtureRow> filter(String field, MockHttpServletRequestBuilder query) {
        return switch (field) {
            case "resource" -> {
                query.param(field, "KEY-1");
                yield row -> "KEY-1".equals(row.getEntityKey());
            }
            case "actorId" -> {
                query.param(field, "actor-1");
                yield row -> "actor-1".equals(row.getActorId());
            }
            case "eventType" -> {
                query.param(field, "LATER_PHASE_EVENT");
                yield row -> "LATER_PHASE_EVENT".equals(row.getEventType());
            }
            case "entityType" -> {
                query.param(field, "LATER_PHASE_ENTITY");
                yield row -> "LATER_PHASE_ENTITY".equals(row.getEntityType());
            }
            case "courseId" -> {
                query.param(field, COURSE_ID.toString());
                yield row -> COURSE_ID.equals(row.getCourseId());
            }
            case "from" -> {
                query.param(field, BASE.plusSeconds(LABEL_GROUPS).toString());
                yield row -> !row.getOccurredAt().isBefore(BASE.plusSeconds(LABEL_GROUPS));
            }
            case "to" -> {
                query.param(field, BASE.plusSeconds(COURSE_GROUPS).toString());
                yield row -> !row.getOccurredAt().isAfter(BASE.plusSeconds(COURSE_GROUPS));
            }
            default -> throw new IllegalArgumentException("Unknown fixture filter: " + field);
        };
    }

    /** Starts only the real read boundary, MVC and persistence components. */
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AuditEntry.class)
    @EnableJpaRepositories(basePackageClasses = AuditEntryRepository.class)
    @Import({AdministrativeAuditController.class, AdministrativeAuditQueryServiceImpl.class, AuditEntryMapper.class})
    static class AuditReadConfiguration {
    }

    /** Immutable independently constructed representation of a stored row. */
    @Value
    @Builder(toBuilder = true)
    private static class FixtureRow {
        /** Stable event identifier. */
        private UUID id;
        /** Owning organization. */
        private UUID organizationId;
        /** UTC event instant. */
        private Instant occurredAt;
        /** Extensible event name. */
        private String eventType;
        /** Extensible entity name. */
        private String entityType;
        /** Exact resource key. */
        private String entityKey;
        /** Historical label. */
        private String entityLabel;
        /** Acting principal. */
        private String actorId;
        /** Historical actor name. */
        private String actorName;
        /** Action rationale. */
        private String reason;
        /** Optional course scope. */
        private UUID courseId;
    }
}
