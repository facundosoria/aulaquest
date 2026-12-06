package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.controllers.audit.AdministrativeAuditController;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNameResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProcessedEvent;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.DynamicReportRows;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.JpaProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ParameterAuditRows;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ReportDatasetFormatter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ReportTexts;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjectionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjector;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.InputStream;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Proves the course checklist through HTTP reads and PostgreSQL exports. */
@Tag("integration")
@DisplayName("Course audit sorting, searching, filtering and export parity")
@Testcontainers
@SpringBootTest(classes = AdministrativeAuditCourseEventsIntegrationTest.AuditConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
class AdministrativeAuditCourseEventsIntegrationTest {

    /** Production migrations include the projector's processed-event store. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    /** Fixture tenant, also installed in the trusted HTTP context. */
    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");
    /** Distinct cohort keys exercise course and entity-key ordering. */
    private static final List<UUID> COURSES = List.of(
            UUID.fromString("abcdef12-3456-4789-abcd-0123456789ab"),
            UUID.fromString("12345678-3456-4789-abcd-0123456789ab"),
            UUID.fromString("fedcba98-3456-4789-abcd-0123456789ab"));
    /** Historical names deliberately differ in capitalization. */
    private static final List<String> LABELS = List.of("Java Foundations", "algorithms", "JAVA Advanced");
    /** Parses real payloads instead of constructing projection facts. */
    private static final List<String> FIXTURES = List.of("cohort-activated", "cohort-archived",
            "professor-assigned", "professor-unassigned", "ai-toggled");
    /** Supported event names in the same order as the real fixtures. */
    private static final List<String> TYPES = List.of("COURSE_COHORT_ACTIVATED", "COURSE_COHORT_ARCHIVED",
            "PROFESSOR_ASSIGNED", "PROFESSOR_UNASSIGNED", "COURSE_COHORT_AI_TOGGLED");
    /** Public sort columns, including the label alias. */
    private static final List<String> SORTS = List.of("occurred_at", "entity_key", "entity_name",
            "actor_name", "event_type", "entity_type");
    /** Shared boundary instant creates deliberate timestamp ties. */
    private static final Instant BASE = Instant.parse("2026-10-08T12:00:00Z");
    /** Authored fixture principal. */
    private static final String ACTOR = "44444444-4444-4444-8444-444444444444";
    /** Alternate principal distinguishes actor-name and actor-ID predicates. */
    private static final String OTHER_ACTOR = "77777777-7777-4777-8777-777777777777";
    /** Variants preserve facts, remove authors, then add another author. */
    private static final int VARIANTS = 3;
    /** Last variant changes the author but shares the original timestamp. */
    private static final int AUTHORED_VARIANT = 2;
    /** Small pages force equal primary values across page boundaries. */
    private static final int PAGE_SIZE = 4;
    /** Exported snapshots must mask identifiers, unlike the HTTP JSON. */
    private static final Pattern UUID_TEXT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Public report date representation in the configured Argentina zone. */
    private static final DateTimeFormatter EXPORT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT)
            .withZone(ZoneId.of("America/Argentina/Cordoba"));
    /** Course rows always have this persisted entity type. */
    private static final String COURSE_TYPE = "COURSE_COHORT";
    /** Historical course author used by partial text searches. */
    private static final String AUTHOR_NAME = "Ada Lovelace";
    /** Real HTTP controller and Spring-managed read service. */
    private final AdministrativeAuditController controller;
    /** Real projector writes every course row. */
    private final CourseAuditProjector projector;
    /** Parameter rows use the same transactional recorder as production. */
    private final AuditRecorder recorder;
    /** Identifiers and append-only-safe cleanup. */
    private final JdbcTemplate jdbc;
    /** Each simulated listener owns its transaction. */
    private final PlatformTransactionManager transactionManager;
    /** Real PARAMETERS_AUDIT dispatch and row formatter. */
    private final ReportDatasetFormatter exports;
    /** Shared Jackson codec for real fixture parsing and HTTP assertions. */
    private final ObjectMapper json;
    /** Only the remote historical-name boundary is replaced. */
    @MockitoBean
    private CourseAuditNameResolver names;
    /** Unused non-audit export collaborator. */
    @MockitoBean
    private CohortSummaryQuery cohortSummaryQuery;
    /** No remote directory is required for stored historical names. */
    @MockitoBean
    private ExportNameResolver exportNameResolver;
    /** Unused dynamic export collaborator. */
    @MockitoBean
    private DynamicReportRows dynamicReportRows;
    /** Independent expectations; only generated IDs come from SQL. */
    private final List<ExpectedRow> rows = new ArrayList<>();
    /** Same focused MVC boundary as AuditReadIntegrationTest. */
    private MockMvc mvc;

    /** Registers the production migration chain through the V178 foundation.
     * @param registry dynamic settings
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.target", () -> "178");
        registry.add("audit.course-events.enabled", () -> "true");
    }

    /** Seeds committed listener rows and mixed administrative history.
     * @throws Exception if a real fixture cannot be parsed
     */
    @BeforeEach
    void seed() throws Exception {
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/backoffice").build();
        for (int type = 0; type < FIXTURES.size(); type++) {
            for (int course = 0; course < COURSES.size(); course++) {
                for (int variant = 0; variant < VARIANTS; variant++) {
                    projectFixture(type, course, variant);
                }
            }
        }
        for (int index = 0; index < VARIANTS; index++) {
            parameter(index);
        }
    }

    /** Bypasses append-only triggers without deleting individual rows. */
    @AfterEach
    void clean() {
        GatewayIdentityTestSupport.clear();
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry, reporting.processed_event");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
        rows.clear();
    }

    /** Supplies all sorts both for mixed history and for each course type.
     * @return public sort direction and optional event filter
     */
    static Stream<Arguments> sorts() {
        List<String> scopes = new ArrayList<>(TYPES);
        scopes.add("mixed");
        return SORTS.stream().flatMap(field -> Stream.of("asc", "desc")
                .flatMap(direction -> scopes.stream().map(type -> Arguments.of(field, direction, type))));
    }

    /** Checks complete pages and the timestamp/UUID tie-break independently.
     * @param field public sort field
     * @param direction primary direction
     * @param type one course type or mixed history
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest(name = "{2}: {0},{1}")
    @MethodSource("sorts")
    @DisplayName("All six sorts in both directions remain stable across pages")
    void findAuditEvents_everySortAndType_returnsStablePages(String field, String direction, String type)
            throws Exception {
        // GIVEN
        List<ExpectedRow> expected = rows.stream().filter(row -> "mixed".equals(type)
                || type.equals(row.getType())).sorted(order(field, direction)).toList();
        List<String> actual = new ArrayList<>();
        // WHEN
        for (int offset = 0; offset < expected.size(); offset += PAGE_SIZE) {
            MockHttpServletRequestBuilder query = audit().param("sort", field + "," + direction)
                    .param("limit", String.valueOf(PAGE_SIZE)).param("offset", String.valueOf(offset));
            if (!"mixed".equals(type)) {
                query.param("eventType", type);
            }
            JsonNode page = request(query);
            int end = Math.min(offset + PAGE_SIZE, expected.size());
            // THEN
            assertThat(ids(page)).containsExactlyElementsOf(identifiers(expected.subList(offset, end)));
            assertThat(page.path("total").asInt()).isEqualTo(expected.size());
            assertThat(page.path("sort_applied").asBoolean()).isTrue();
            if (end < expected.size()) {
                assertThat(page.path("next_offset").asInt()).isEqualTo(end);
            } else {
                assertThat(page.path("next_offset").isNull()).isTrue();
            }
            assertThat(ids(request(query))).containsExactlyElementsOf(ids(page));
            actual.addAll(ids(page));
        }
        assertThat(actual).containsExactlyElementsOf(identifiers(expected)).doesNotHaveDuplicates();
    }

    /** Exercises each searchable field against every course event type.
     * @return fixture type and independently specified search mode
     */
    static Stream<Arguments> searches() {
        return TYPES.stream().flatMap(type -> Stream.of("key", "label", "actor", "reason")
                .map(field -> Arguments.of(type, field)));
    }

    /** Course reasons are null; only parameter reasons may match reason text.
     * @param type course event type
     * @param field searched field
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest(name = "{0}: q over {1}")
    @MethodSource("searches")
    @DisplayName("Search is case-insensitive and partial for every course type")
    void findAuditEvents_searchEachField_matchesOnlyExpectedCourses(String type, String field) throws Exception {
        // GIVEN
        String text = switch (field) {
            case "key" -> "coh-abcdef";
            case "label" -> "fOuNdAtIoNs";
            case "actor" -> "lOvElAcE";
            case "reason" -> "mAiNtEnAnCe";
            default -> throw new IllegalArgumentException("Unknown search field");
        };
        Predicate<ExpectedRow> matches = switch (field) {
            case "key", "label" -> row -> COURSES.getFirst().equals(row.getCourse());
            case "actor" -> row -> AUTHOR_NAME.equals(row.getActorName());
            case "reason" -> row -> false;
            default -> throw new IllegalArgumentException("Unknown search field");
        };
        // WHEN
        JsonNode page = request(audit().param("eventType", type).param("q", "  " + text + "  "));
        // THEN
        assertMatches(page, row -> type.equals(row.getType()) && matches.test(row));
    }

    /** Verifies reason searches in a mixed course/parameter result.
     * @throws Exception on HTTP failure
     */
    @Test
    @DisplayName("Reason search finds parameter rows but no invented course reason")
    void findAuditEvents_reasonSearch_returnsOnlyParameterReasons() throws Exception {
        // GIVEN
        String search = "mAiNtEnAnCe";
        // WHEN
        JsonNode page = request(audit().param("q", search));
        // THEN
        assertMatches(page, row -> row.getReason() != null);
        assertThat(ids(page)).hasSize(VARIANTS);
    }

    /** Supplies each scalar filter for every course event type.
     * @return event type and filter name
     */
    static Stream<Arguments> filters() {
        return TYPES.stream().flatMap(type -> Stream.of("entityType", "actorId", "from", "to", "courseId")
                .map(field -> Arguments.of(type, field)));
    }

    /** Asserts membership and inclusive time boundaries against all rows.
     * @param type selected course event
     * @param field HTTP filter
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("filters")
    @DisplayName("Each filter applies to each course type, including SYSTEM rows")
    void findAuditEvents_eachFilterAndType_returnsExpectedSubset(String type, String field) throws Exception {
        // GIVEN
        MockHttpServletRequestBuilder query = audit().param("eventType", type);
        Predicate<ExpectedRow> matches = switch (field) {
            case "entityType" -> {
                query.param(field, COURSE_TYPE);
                yield row -> COURSE_TYPE.equals(row.getEntityType());
            }
            case "actorId" -> {
                query.param(field, OTHER_ACTOR);
                yield row -> OTHER_ACTOR.equals(row.getActor());
            }
            case "courseId" -> {
                query.param(field, COURSES.getFirst().toString());
                yield row -> COURSES.getFirst().equals(row.getCourse());
            }
            case "from" -> {
                query.param(field, BASE.plusSeconds(1).toString());
                yield row -> !row.getTime().isBefore(BASE.plusSeconds(1));
            }
            case "to" -> {
                query.param(field, BASE.toString());
                yield row -> !row.getTime().isAfter(BASE);
            }
            default -> throw new IllegalArgumentException("Unknown filter");
        };
        // WHEN
        JsonNode page = request(query);
        // THEN
        assertMatches(page, row -> type.equals(row.getType()) && matches.test(row));
    }

    /** Asserts OR event membership and exclusion of mixed parameter history.
     * @param repeated repeated rather than comma-separated syntax
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Multiple course event types accept repeated and comma-separated values")
    void findAuditEvents_multipleEventTypes_returnsTheirUnion(boolean repeated) throws Exception {
        // GIVEN
        List<String> selected = TYPES.subList(0, VARIANTS);
        MockHttpServletRequestBuilder query = audit().param("entityType", COURSE_TYPE);
        query.param("eventType", repeated ? selected.toArray(String[]::new)
                : new String[]{String.join(",", selected)});
        // WHEN
        JsonNode page = request(query);
        JsonNode courses = request(audit().param("entityType", COURSE_TYPE));
        // THEN
        assertMatches(page, row -> selected.contains(row.getType()));
        assertMatches(courses, row -> COURSE_TYPE.equals(row.getEntityType()));
    }

    /** Checks AND semantics with exact inclusive lower and upper instants.
     * @throws Exception on HTTP failure
     */
    @Test
    @DisplayName("Combined course, type, author, text and period filters intersect")
    void findAuditEvents_combinedFilters_returnsExactIntersection() throws Exception {
        // GIVEN
        String type = "PROFESSOR_ASSIGNED";
        // WHEN
        JsonNode page = request(audit().param("eventType", type, "COURSE_COHORT_AI_TOGGLED")
                .param("entityType", COURSE_TYPE).param("courseId", COURSES.getFirst().toString())
                .param("actorId", OTHER_ACTOR).param("q", "fOuNdAtIoNs")
                .param("from", BASE.toString()).param("to", BASE.toString()));
        // THEN
        assertMatches(page, row -> type.equals(row.getType()) && COURSES.getFirst().equals(row.getCourse())
                && OTHER_ACTOR.equals(row.getActor()) && BASE.equals(row.getTime()));
        assertThat(ids(page)).hasSize(1);
    }

    /** Checks null identity survives projection and remains last both ways.
     * @param direction actor sort direction
     * @throws Exception on HTTP failure
     */
    @ParameterizedTest
    @ValueSource(strings = {"asc", "desc"})
    @DisplayName("No-author rows keep SYSTEM identity and sort after named actors")
    void findAuditEvents_noAuthor_sortsAndFiltersWithoutInventingIdentity(String direction) throws Exception {
        // GIVEN
        List<ExpectedRow> expected = rows.stream().filter(row -> COURSE_TYPE.equals(row.getEntityType()))
                .sorted(order("actor_name", direction)).toList();
        // WHEN
        JsonNode page = request(audit().param("entityType", COURSE_TYPE).param("sort", "actor_name," + direction));
        // THEN
        assertThat(ids(page)).containsExactlyElementsOf(identifiers(expected));
        boolean reachedSystem = false;
        for (JsonNode item : page.path("items")) {
            if (item.path("actor_id").isNull()) {
                reachedSystem = true;
                assertThat(item.path("actor_name").isNull()).isTrue();
                assertThat(item.path("reason").isNull()).isTrue();
                assertThat(jdbc.queryForObject("SELECT actor_kind FROM administration.audit_entry WHERE id = ?",
                        String.class, UUID.fromString(item.path("event_id").asText()))).isEqualTo("SYSTEM");
            } else {
                assertThat(reachedSystem).isFalse();
            }
        }
        assertThat(reachedSystem).isTrue();
        assertMatches(request(audit().param("actorId", OTHER_ACTOR)), row -> OTHER_ACTOR.equals(row.getActor()));
    }

    /** Exercises the real PARAMETERS_AUDIT dispatch with the endpoint filter.
     * @throws Exception on HTTP failure
     */
    @Test
    @DisplayName("PARAMETERS_AUDIT exports exactly the course-filtered HTTP rows in order")
    void export_courseFilter_matchesHttpRowsAndOrder() throws Exception {
        // GIVEN
        UUID course = COURSES.getFirst();
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder().courseId(course).build());
        JsonNode page = request(audit().param("courseId", course.toString()).param("sort", "occurred_at,desc"));
        assertMatches(page, row -> course.equals(row.getCourse()));
        ReportTexts texts = ReportTexts.of(ReportTexts.DEFAULT_LANGUAGE);
        List<List<String>> expected = new ArrayList<>();
        for (JsonNode item : page.path("items")) {
            expected.add(List.of(EXPORT_DATE.format(Instant.parse(item.path("occurred_at").asText())),
                    texts.get("audit.event." + item.path("event_type").asText()),
                    texts.get("audit.entity." + item.path("entity_type").asText()),
                    item.path("reason").asText("")));
        }
        // WHEN
        List<List<String>> actual = exports.getRows(ExportType.PARAMETERS_AUDIT, course.toString(),
                OffsetDateTime.ofInstant(BASE, ZoneOffset.UTC), filter, ORGANIZATION);
        // THEN: same rows in the same order, worded, without JSON nor identifiers
        // Date, event, type and reason as the endpoint answers them; the author is never an identifier
        assertThat(actual).map(row -> List.of(row.get(0), row.get(1), row.get(2), row.get(6)))
                .containsExactlyElementsOf(expected);
        assertThat(actual).allSatisfy(row -> assertThat(row.get(7)).isNotBlank().doesNotContainPattern(UUID_TEXT));
        assertThat(actual).hasSize(FIXTURES.size() * VARIANTS);
        assertThat(actual).allSatisfy(row -> assertThat(String.join(" ", row))
                .doesNotContain("{", "_id").doesNotContainPattern(UUID_TEXT));
    }

    /** Parses real envelopes with controlled course and time variants.
     * @param type fixture index
     * @param course cohort index
     * @param variant original, authorless or alternate author
     * @throws Exception if fixture loading fails
     */
    private void projectFixture(int type, int course, int variant) throws Exception {
        ObjectNode envelope;
        try (InputStream input = new ClassPathResource("events/courses/" + FIXTURES.get(type) + ".json")
                .getInputStream()) {
            envelope = (ObjectNode) json.readTree(input);
        }
        UUID eventId = UUID.randomUUID();
        Instant time = BASE.plusSeconds(variant % AUTHORED_VARIANT);
        envelope.put("event_id", eventId.toString());
        envelope.put("timestamp", time.toString());
        ObjectNode payload = (ObjectNode) envelope.path("payload");
        payload.put("course_cohort_id", COURSES.get(course).toString());
        if (variant != 0) {
            payload.remove(List.of("assigned_by_user_id", "unassigned_by_user_id"));
            payload.putNull("actor_id");
            if (variant == AUTHORED_VARIANT && !"ai-toggled".equals(FIXTURES.get(type))) {
                payload.put("actor_id", OTHER_ACTOR);
            }
        }
        CourseAuditParseResult parsed = new CourseAuditEventParser(json).parse(json.writeValueAsString(envelope));
        assertThat(parsed.getOutcome()).isEqualTo(CourseAuditParseResult.Outcome.PARSED);
        CourseAuditEvent event = parsed.getEvent();
        String actor = variant == AUTHORED_VARIANT && !"ai-toggled".equals(FIXTURES.get(type)) ? OTHER_ACTOR
                : variant == 0 && ("cohort-archived".equals(FIXTURES.get(type))
                || "professor-assigned".equals(FIXTURES.get(type))) ? ACTOR : null;
        String actorName = actor == null ? null : OTHER_ACTOR.equals(actor) ? AUTHOR_NAME : "zoe Hopper";
        when(names.resolve(ORGANIZATION, COURSES.get(course), actor, event.getProfessorId()))
                .thenReturn(CourseAuditNames.builder().courseName(LABELS.get(course))
                        .actorName(actorName).professorName("Grace Teacher").build());
        CourseAuditNames resolvedNames = names.resolve(ORGANIZATION, COURSES.get(course), actor, event.getProfessorId());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                assertThat(projector.project(event, eventId.toString(), ORGANIZATION, resolvedNames))
                        .isEqualTo(CourseAuditProjectionOutcome.RECORDED));
        rows.add(ExpectedRow.builder().id(storedId(eventId)).type(TYPES.get(type)).entityType(COURSE_TYPE)
                .key(CourseAuditEventParser.buildEntityKey(COURSES.get(course))).label(LABELS.get(course))
                .actor(actor).actorName(actorName).course(COURSES.get(course)).time(time).build());
    }

    /** Adds parameter rows with reasons that must not leak into course filters.
     * @param index parameter fixture index
     */
    private void parameter(int index) {
        UUID sourceId = UUID.randomUUID();
        String key = "PAR-0" + (index + 1);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> recorder.record(AuditRecord.builder()
                .organizationId(ORGANIZATION).occurredAt(BASE).eventType("PARAMETER_CHANGED")
                .entityType("GLOBAL_PARAMETER").entityKey(key).entityLabel("Parameter " + index)
                .actorId(ACTOR).actorName("zoe Hopper").actorKind(AuditActorKind.PERSON)
                .reason("Scheduled Maintenance " + index).sourceEventId(sourceId.toString()).build()));
        rows.add(ExpectedRow.builder().id(storedId(sourceId)).type("PARAMETER_CHANGED").entityType("GLOBAL_PARAMETER")
                .key(key).label("Parameter " + index).actor(ACTOR).actorName("zoe Hopper")
                .reason("Scheduled Maintenance " + index).time(BASE).build());
    }

    /** Retrieves only the generated identity, not the values being asserted.
     * @param sourceId source event identity
     * @return database-assigned audit identity
     */
    private UUID storedId(UUID sourceId) {
        return jdbc.queryForObject("SELECT id FROM administration.audit_entry WHERE source_event_id = ?",
                UUID.class, sourceId.toString());
    }

    /** Uses the existing trusted Gateway test identity wrapper.
     * @return organization-scoped ADMIN request
     */
    private MockHttpServletRequestBuilder audit() {
        return GatewayIdentityTestSupport.asUser(get("/api/backoffice/audit")
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION.toString()), "ADMIN");
    }

    /** Performs the real controller/service/repository read path.
     * @param query configured request
     * @return public JSON response
     * @throws Exception on HTTP failure
     */
    private JsonNode request(MockHttpServletRequestBuilder query) throws Exception {
        return json.readTree(mvc.perform(query).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    /** Checks the full default-ordered result and paging metadata.
     * @param page public response
     * @param predicate independently defined expected membership
     */
    private void assertMatches(JsonNode page, Predicate<ExpectedRow> predicate) {
        List<ExpectedRow> expected = rows.stream().filter(predicate).sorted(order("occurred_at", "desc")).toList();
        assertThat(ids(page)).containsExactlyElementsOf(identifiers(expected));
        assertThat(page.path("total").asInt()).isEqualTo(expected.size());
        assertThat(page.path("next_offset").isNull()).isTrue();
    }

    /** Extracts response identities in public order.
     * @param page public response
     * @return ordered event identities
     */
    private static List<String> ids(JsonNode page) {
        List<String> result = new ArrayList<>();
        page.path("items").forEach(item -> result.add(item.path("event_id").asText()));
        return result;
    }

    /** Converts independent fixture identities to their wire representation.
     * @param expected expected rows
     * @return ordered UUID strings
     */
    private static List<String> identifiers(List<ExpectedRow> expected) {
        return expected.stream().map(row -> row.getId().toString()).toList();
    }

    /** Reproduces the documented order without invoking production sorting.
     * @param field public sort field
     * @param direction primary direction
     * @return unsigned UUID ordering matches PostgreSQL, unlike UUID.compareTo
     */
    private static Comparator<ExpectedRow> order(String field, String direction) {
        Comparator<String> text = "desc".equals(direction) ? Comparator.reverseOrder() : Comparator.naturalOrder();
        Comparator<ExpectedRow> primary = switch (field) {
            case "occurred_at" -> Comparator.comparing(ExpectedRow::getTime,
                    "desc".equals(direction) ? Comparator.reverseOrder() : Comparator.naturalOrder());
            case "entity_key" -> Comparator.comparing(ExpectedRow::getKey, text);
            case "entity_name" -> Comparator.comparing(row -> row.getLabel().toLowerCase(Locale.ROOT), text);
            case "actor_name" -> Comparator.comparing(row -> row.getActorName() == null ? null
                    : row.getActorName().toLowerCase(Locale.ROOT), Comparator.nullsLast(text));
            case "event_type" -> Comparator.comparing(ExpectedRow::getType, text);
            case "entity_type" -> Comparator.comparing(ExpectedRow::getEntityType, text);
            default -> throw new IllegalArgumentException("Unknown fixture sort field");
        };
        if (!"occurred_at".equals(field)) {
            primary = primary.thenComparing(ExpectedRow::getTime, Comparator.reverseOrder());
        }
        return primary.thenComparing(row -> row.getId().toString(), Comparator.reverseOrder());
    }

    /** Loads real read, projection and export components without Kafka. */
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {AuditEntry.class, ProcessedEvent.class})
    @EnableJpaRepositories(basePackageClasses = {AuditEntryRepository.class, ProcessedEventRepository.class})
    @Import({AdministrativeAuditController.class, AdministrativeAuditQueryServiceImpl.class, AuditEntryMapper.class,
            CourseAuditProjector.class, CourseAuditProperties.class, JpaProcessedEventRegistry.class,
            AuditRecorderImpl.class, AuditSnapshotSanitizer.class, AuditCorrelationResolver.class, AuditActorContext.class,
            AuditExportReadServiceImpl.class, ParameterAuditRows.class, ReportDatasetFormatter.class,
            ReportEngineProperties.class})
    static class AuditConfiguration {
        /** Supplies the Jackson 2 codec for course and export contracts.
         * @return JSON codec
         */
        @Bean
        ObjectMapper auditObjectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }

    /** Independent expected row, separate from JPA and response mapping. */
    @Value
    @Builder
    private static class ExpectedRow {
        /** Generated audit identity, compared as unsigned PostgreSQL UUIDs. */
        private UUID id;
        /** Expected event type from the fixture catalogue. */
        private String type;
        /** Course or parameter discriminator. */
        private String entityType;
        /** Expected human-readable entity key. */
        private String key;
        /** Controlled historical label. */
        private String label;
        /** Expected author identity or null for SYSTEM. */
        private String actor;
        /** Expected historical name or null for SYSTEM. */
        private String actorName;
        /** Parameter rationale; course reasons remain null. */
        private String reason;
        /** Cohort scope; parameter rows remain unscoped. */
        private UUID course;
        /** Envelope time with deliberate ties. */
        private Instant time;
    }
}
