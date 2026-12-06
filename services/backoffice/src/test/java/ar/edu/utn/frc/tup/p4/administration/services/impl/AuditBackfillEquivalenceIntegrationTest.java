package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.administration.testsupport.AuditGoldenDataset;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Replays immutable legacy goldens through the migrated audit read side. */
@Tag("integration")
@DisplayName("Legacy and backfilled administrative audit equivalence")
@Testcontainers
@SpringBootTest(classes = AuditBackfillEquivalenceIntegrationTest.ReplayConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class AuditBackfillEquivalenceIntegrationTest {

    /** Last schema version before legacy history is copied. */
    private static final String LEGACY_VERSION = "178";
    /** Backfill under test; later migrations must not affect this replay. */
    private static final String BACKFILL_VERSION = "179";
    /** Required committed baseline query count. */
    private static final int GOLDEN_COUNT = 11;
    /** Number of distinct rows recorded across all immutable golden pages. */
    private static final int UNIVERSE_COUNT = 120;
    /** Legacy default page size, independent of production implementation. */
    private static final int DEFAULT_LIMIT = 50;
    /** Wire field whose approved changes affect filters and ordering. */
    private static final String EVENT_TYPE = "event_type";
    /** Reason identifying an override removal. */
    private static final String OVERRIDE_REMOVED = "OVERRIDE_REMOVED";
    /** Reason identifying a deleted organization definition. */
    private static final String DEFINITION_DELETED = "ORGANIZATION_PARAMETER_DELETED";
    /** Isolated PostgreSQL matching the production database major version. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    /** Real query use case, including database filtering and pagination. */
    private final AdministrativeAuditQueryService service;
    /** Legacy history persistence used by the original golden fixture. */
    private final OrganizationParameterHistoryRepository historyRepository;
    /** Legacy definition persistence used by the original golden fixture. */
    private final OrganizationParameterDefinitionRepository definitionRepository;
    /** Detaches generated IDs before deterministic fixture normalization. */
    private final EntityManager entityManager;
    /** Fixture-only SQL access to the container database. */
    private final JdbcTemplate jdbc;
    /** Commits the legacy fixture before Flyway opens its own connection. */
    private final PlatformTransactionManager transactionManager;
    /** Spring startup migrates only through the legacy schema version. */
    private final Flyway flyway;
    /** Query names remain camelCase; response annotations define snake_case. */
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    /**
     * Starts the full migration chain only up to the pre-backfill schema.
     * @param registry dynamic datasource and migration properties
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("spring.flyway.target", () -> LEGACY_VERSION);
        registry.add("spring.jpa.show-sql", () -> "false");
    }

    /** Releases tenant context even when an undocumented difference fails. */
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Stops on the first difference outside the explicitly approved changes.
     * @throws IOException if a committed golden cannot be read
     */
    @Test
    @DisplayName("Every golden query matches after V179 except documented deviations")
    void findAuditEvents_sameLegacyDataset_matchesGoldenPages() throws IOException {
        // GIVEN
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo(LEGACY_VERSION);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                new AuditGoldenDataset(historyRepository, definitionRepository, entityManager, jdbc).seed());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM administration.audit_entry", Long.class)).isZero();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                AuditGoldenDataset.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        Resource[] goldens = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:audit/golden/*.json");
        assertThat(goldens).hasSize(GOLDEN_COUNT);
        Arrays.sort(goldens, Comparator.comparing(Resource::getFilename));
        Map<String, JsonNode> recordings = readGoldens(goldens);
        List<JsonNode> legacyRows = legacyUniverse(recordings);

        // WHEN
        Flyway backfill = Flyway.configure().configuration(flyway.getConfiguration())
                .target(BACKFILL_VERSION).load();
        assertThat(backfill.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(backfill.info().current().getVersion().getVersion()).isEqualTo(BACKFILL_VERSION);

        // THEN
        for (Map.Entry<String, JsonNode> recording : recordings.entrySet()) {
            assertGolden(recording.getKey(), recording.getValue(), legacyRows);
        }
    }

    /**
     * Reads immutable recordings once before querying the new service.
     * @param resources committed golden files
     * @return recordings indexed by filename
     * @throws IOException if a resource cannot be parsed
     */
    private Map<String, JsonNode> readGoldens(Resource... resources) throws IOException {
        Map<String, JsonNode> recordings = new LinkedHashMap<>();
        for (Resource resource : resources) {
            try (InputStream input = resource.getInputStream()) {
                recordings.put(resource.getFilename(), json.readTree(input));
            }
        }
        return recordings;
    }

    /** Unions 120 rows; four early delta histories are absent, outside the
     * required prefixes: CHANGED by time desc and DEFINITION before GLOBAL.
     * Only event/entity groups change; complete-page checks guard coverage.
     * @param recordings immutable golden queries and pages
     * @return distinct legacy rows, with consistent duplicate snapshots
     */
    private static List<JsonNode> legacyUniverse(Map<String, JsonNode> recordings) {
        Map<String, JsonNode> rows = new LinkedHashMap<>();
        for (JsonNode recording : recordings.values()) {
            for (JsonNode row : recording.required("page").required("items")) {
                String id = row.required("event_id").asText();
                JsonNode previous = rows.putIfAbsent(id, row);
                if (previous != null) {
                    assertFields(previous, row, "golden universe event_id=" + id);
                }
            }
        }
        assertThat(rows).as("Distinct legacy golden universe").hasSize(UNIVERSE_COUNT);
        return List.copyOf(rows.values());
    }

    /** Applies only approved changes, without reading actual service output.
     * @param legacy immutable original item
     * @return independent expected item with additive fields
     */
    private static JsonNode applyDeviations(JsonNode legacy) {
        ObjectNode expected = legacy.deepCopy();
        String reason = legacy.required("payload").required("reason").asText();
        if (OVERRIDE_REMOVED.equals(reason) || DEFINITION_DELETED.equals(reason)) {
            assertThat(legacy.required(EVENT_TYPE).asText()).as("Legacy delete type")
                    .isEqualTo("PARAMETER_CHANGED");
            expected.put(EVENT_TYPE, "PARAMETER_DELETED");
        }
        if (DEFINITION_DELETED.equals(reason)) {
            assertThat(legacy.required("entity_type").asText()).as("Legacy deletion entity")
                    .isEqualTo("GLOBAL_PARAMETER");
            assertThat(legacy.required("new_value").isNull()).isFalse();
            expected.put("entity_type", "PARAMETER_DEFINITION");
            expected.putNull("new_value");
        }
        ObjectNode payload = (ObjectNode) expected.required("payload");
        payload.set("value", expected.required("new_value"));
        assertThat(payload.has("version")).as("Legacy payload.version").isTrue();
        payload.remove("version");
        expected.set("reason", legacy.required("payload").required("reason"));
        String actorId = legacy.required("actor_id").asText("");
        expected.put("actor_kind", actorId.isBlank() || actorId.matches("SYSTEM(_[A-Z0-9_]+)?$")
                ? "SYSTEM" : "PERSON");
        expected.putNull("actor_name");
        expected.putNull("course_id");
        return expected;
    }

    /** Replays a camelCase query against a strictly independent expectation.
     * @param name golden filename
     * @param golden original query and page
     * @param legacyRows deduplicated legacy universe
     * @throws IOException if the query or response cannot be parsed
     */
    private void assertGolden(String name, JsonNode golden, List<JsonNode> legacyRows) throws IOException {
        AuditQueryDto query = json.treeToValue(golden.required("query"), AuditQueryDto.class);
        JsonNode expected = expectedPage(golden.required("page"), query, legacyRows);
        JsonNode actual = json.readTree(json.writeValueAsBytes(service.findAuditEvents(query)));
        assertFields(expected, actual, name + " page");
    }

    /** Re-filters and re-pages only queries affected by changed groups.
     * @param page original page, including total for uncaptured rows
     * @param query original camelCase service input
     * @param legacyRows original universe for filter count adjustments
     * @return complete expected page without any actual response data
     */
    private static ObjectNode expectedPage(JsonNode page, AuditQueryDto query, List<JsonNode> legacyRows) {
        ObjectNode expected = page.deepCopy();
        List<JsonNode> deviatedRows = legacyRows.stream()
                .map(AuditBackfillEquivalenceIntegrationTest::applyDeviations).toList();
        int limit = query.getLimit() == null ? DEFAULT_LIMIT : query.getLimit();
        int offset = query.getOffset() == null ? 0 : query.getOffset();
        long total = page.required("total").asLong();
        List<JsonNode> items = new ArrayList<>();
        boolean eventFilter = query.getEventType() != null && !query.getEventType().isEmpty();
        if (eventFilter || "event_type,asc".equals(query.getSort()) || "entity_type,desc".equals(query.getSort())) {
            assertUniverseQuery(query);
            long before = legacyRows.stream().filter(row -> matchesEventType(row, query.getEventType())).count();
            long after = deviatedRows.stream().filter(row -> matchesEventType(row, query.getEventType())).count();
            total += after - before;
            items.addAll(deviatedRows.stream().filter(row -> matchesEventType(row, query.getEventType()))
                    .sorted(queryOrder(query.getSort())).skip(offset).limit(limit).toList());
        } else {
            page.required("items").forEach(row -> items.add(applyDeviations(row)));
            assertThat(items).as("Unchanged golden ordering").isSortedAccordingTo(queryOrder(query.getSort()));
        }
        assertThat(items).as("Complete expected page: sort=%s, offset=%s, total=%s; insufficient golden universe",
                query.getSort(), offset, total).hasSize((int) Math.min(limit, Math.max(0L, total - offset)));
        ArrayNode expectedItems = expected.putArray("items");
        items.forEach(expectedItems::add);
        expected.put("total", total);
        long next = (long) offset + items.size();
        if (next < total) {
            expected.put("next_offset", next);
        } else {
            expected.putNull("next_offset");
        }
        return expected;
    }

    /** Rejects future combined filters not covered by this partial universe.
     * @param query recorded event filter or group-sort query
     */
    private static void assertUniverseQuery(AuditQueryDto query) {
        assertThat(query.getResource()).as("Universe query resource").isNull();
        assertThat(query.getActorId()).as("Universe query actorId").isNull();
        assertThat(query.getEntityType()).as("Universe query entityType").isNull();
        assertThat(query.getCourseId()).as("Universe query courseId").isNull();
        assertThat(query.getFrom()).as("Universe query from").isNull();
        assertThat(query.getTo()).as("Universe query to").isNull();
        assertThat(query.getQ()).as("Universe query q").isNull();
    }

    /** Evaluates repeated or comma-separated event types independently.
     * @param row legacy or transformed golden row
     * @param types optional accepted event types
     * @return whether the row matches the event type filter
     */
    private static boolean matchesEventType(JsonNode row, List<String> types) {
        return types == null || types.isEmpty() || types.stream()
                .flatMap(value -> Arrays.stream(value.split(","))).map(String::trim)
                .anyMatch(row.required(EVENT_TYPE).asText()::equals);
    }

    /** Orders captured query fields with timestamp and identifier tie-breaks.
     * @param sort recorded field and direction, or null for newest first
     * @return independent comparator matching the public ordering contract
     */
    private static Comparator<JsonNode> queryOrder(String sort) {
        Comparator<JsonNode> newest = Comparator.comparing(
                (JsonNode row) -> Instant.parse(row.required("occurred_at").asText()), Comparator.reverseOrder());
        Comparator<JsonNode> primary = switch (sort == null ? "" : sort) {
            case "", "occurred_at,desc" -> newest;
            case "entity_key,asc" -> Comparator.comparing(row -> row.required("entity_key").asText());
            case "entity_name,desc" -> Comparator.comparing(row -> row.required("summary_label").asText(),
                    String.CASE_INSENSITIVE_ORDER.reversed());
            case "event_type,asc" -> Comparator.comparing(row -> row.required(EVENT_TYPE).asText());
            case "entity_type,desc" -> Comparator.comparing(row -> row.required("entity_type").asText(),
                    Comparator.reverseOrder());
            default -> throw new IllegalArgumentException("Unsupported golden sort: " + sort);
        };
        return primary.thenComparing(newest)
                .thenComparing(row -> row.required("event_id").asText(), Comparator.reverseOrder());
    }

    /**
     * Reports exact field paths, including nested snapshots and payloads.
     * @param expected legacy fields plus only the approved deviations
     * @param actual migrated response fields
     * @param path current JSON field path
     */
    private static void assertFields(JsonNode expected, JsonNode actual, String path) {
        if (expected.isObject() && actual.isObject()) {
            assertThat(actual.size()).as("%s field count", path).isEqualTo(expected.size());
            Iterator<Map.Entry<String, JsonNode>> fields = expected.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                assertThat(actual.has(field.getKey())).as("%s.%s is present", path, field.getKey()).isTrue();
                assertFields(field.getValue(), actual.required(field.getKey()), path + "." + field.getKey());
            }
        } else if (expected.isArray() && actual.isArray()) {
            assertThat(actual.size()).as("%s array size", path).isEqualTo(expected.size());
            for (int index = 0; index < expected.size(); index++) {
                assertFields(expected.get(index), actual.get(index), path + "[" + index + "]");
            }
        } else {
            assertLeaf(expected, actual, path);
        }
    }

    /**
     * Compares scalars, tolerating equal numbers of different widths.
     * @param expected legacy value plus only approved deviations
     * @param actual migrated value
     * @param path current JSON field path
     */
    private static void assertLeaf(JsonNode expected, JsonNode actual, String path) {
        if (expected.isNumber() && actual.isNumber()) {
            assertThat(actual.decimalValue()).as("%s: undocumented audit difference", path)
                    .isEqualByComparingTo(expected.decimalValue());
        } else {
            assertThat(actual).as("%s: undocumented audit difference", path).isEqualTo(expected);
        }
    }

    /** Loads the real read service, mapper and repositories without jobs. */
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AuditEntry.class)
    @EnableJpaRepositories(basePackageClasses = AuditEntryRepository.class)
    @Import({AdministrativeAuditQueryServiceImpl.class, AuditEntryMapper.class})
    static class ReplayConfiguration {
    }
}
