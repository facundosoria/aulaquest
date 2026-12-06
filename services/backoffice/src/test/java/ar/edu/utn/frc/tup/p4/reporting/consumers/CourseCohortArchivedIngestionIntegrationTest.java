package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.configs.SurveyIngestionProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortAcademicOutcome;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortAcademicOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.AcademicOutcomeQueryStrategy;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportPlan;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * COURSE_COHORT_ARCHIVED of courses.events against a real PostgreSQL (tpi-course#289): the event goes
 * through the consumer, its deduplication and the table of the final academic status counts in one
 * transaction, and the academic outcome strategy then reads it back through the row level security of the
 * organization. The unit tests mock each of those steps.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "audit.course-events.enabled=false")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("COURSE_COHORT_ARCHIVED ingestion and promotion and dropout rates through courses.events")
class CourseCohortArchivedIngestionIntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static final String TOPIC = "courses.events";

    private static final String EVENT_TYPE = "COURSE_COHORT_ARCHIVED";

    /** Name the course consumer registers its processed events under. */
    private static final String CONSUMER = "courses-lifecycle-consumer";

    private static final String SOURCE_TEAM = "T02";

    private static final String PRODUCER = "tema-02-cursos";

    private static final List<ReportMetric> RATES = List.of(ReportMetric.PROMOTION_RATE, ReportMetric.DROPOUT_RATE);

    @MockitoBean
    private DeadLetterPublisher deadLetterPublisher;

    @MockitoSpyBean
    private SurveyIngestionProperties ingestionProperties;

    private final CourseEventConsumer courseEventConsumer;

    private final CohortAcademicOutcomeRepository outcomeRepository;

    private final ProcessedEventRepository processedEventRepository;

    private final IngestionCounterRepository counterRepository;

    private final JdbcTemplate jdbcTemplate;

    private final TenantContext tenantContext;

    private final TransactionTemplate transactionTemplate;

    private final PlatformTransactionManager transactionManager;

    private final AcademicOutcomeQueryStrategy strategy;

    private long offset;

    CourseCohortArchivedIngestionIntegrationTest(CourseEventConsumer courseEventConsumer,
                                                 CohortAcademicOutcomeRepository outcomeRepository,
                                                 ProcessedEventRepository processedEventRepository,
                                                 IngestionCounterRepository counterRepository,
                                                 JdbcTemplate jdbcTemplate,
                                                 TenantContext tenantContext,
                                                 TransactionTemplate transactionTemplate,
                                                 PlatformTransactionManager transactionManager,
                                                 AcademicOutcomeQueryStrategy strategy) {
        this.courseEventConsumer = courseEventConsumer;
        this.outcomeRepository = outcomeRepository;
        this.processedEventRepository = processedEventRepository;
        this.counterRepository = counterRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.transactionTemplate = transactionTemplate;
        this.transactionManager = transactionManager;
        this.strategy = strategy;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
        registry.add("reporting.ingestion.t02-cohort-archived-enabled", () -> "true");
    }

    /** The container is shared: counters of earlier tests must not leak in. */
    @BeforeEach
    void cleanCounters() {
        counterRepository.deleteAll();
        jdbcTemplate.update("INSERT INTO reporting.organization_status (organization_id, status, event_timestamp) "
                + "VALUES (?, 'ACTIVE', now()) ON CONFLICT (organization_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
    }

    private static String newCohort() {
        return "COH-IT-" + UUID.randomUUID();
    }

    private static String envelope(String eventId, String payloadJson) {
        return "{"
                + "\"event_id\":\"" + eventId + "\","
                + "\"event_type\":\"" + EVENT_TYPE + "\","
                + "\"event_version\":1,"
                + "\"timestamp\":\"2026-12-01T03:00:00Z\","
                + "\"producer\":\"" + PRODUCER + "\","
                + "\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE + "\","
                + "\"payload\":" + payloadJson
                + "}";
    }

    /** The payload Courses sends: the fields of the contract plus the ones the Backoffice ignores. */
    private static String archived(String cohort, String counts, String validated) {
        return "{\"course_cohort_id\":\"" + cohort + "\",\"course_base_id\":\"base-1\",\"actor_id\":\"u-1\","
                + "\"user_ids\":[\"u-2\",\"u-3\"],\"archived_at\":\"2026-12-01T03:00:00Z\""
                + (counts == null ? "" : ",\"final_academic_status_counts\":" + counts)
                + (validated == null ? "" : ",\"validated_enrollments\":" + validated) + "}";
    }

    private void consume(String cohort, String value) {
        offset++;
        courseEventConsumer.onCourseEvent(new ConsumerRecord<>(TOPIC, 0, offset, cohort, value));
    }

    private Optional<CohortAcademicOutcome> outcomeOf(String cohort) {
        return transactionTemplate.execute(status -> {
            tenantContext.apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
            return outcomeRepository.findById(cohort);
        });
    }

    private IngestionCounter counter() {
        return counterRepository.findById(SOURCE_TEAM).orElseThrow();
    }

    /**
     * Runs the strategy the way a report does: in a read-only transaction, where the context switches to the
     * restricted role (so the policies apply even to the superuser of the container), with the organization
     * scope and every cohort of it.
     */
    private List<ReportRowDto> rates(List<ReportDimension> groupBy, int minimumSample) {
        ReportPlan plan = new ReportPlan(RATES, groupBy, List.of(), new ReportPlan.Period(LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), Instant.parse("2026-09-01T03:00:00Z"),
                Instant.parse("2026-10-01T03:00:00Z"), ZoneOffset.UTC));
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        return readOnly.execute(status -> {
            tenantContext.apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
            return strategy.execute(plan, ReportScope.all(), minimumSample);
        });
    }

    @Test
    @DisplayName("An archived cohort stores its counts for the organization and marks the event processed")
    void onCourseEvent_archivedWithCounts_storesThem() {
        // GIVEN
        String cohort = newCohort();
        String eventId = UUID.randomUUID().toString();

        // WHEN
        consume(cohort, envelope(eventId, archived(cohort,
                "{\"PROMOTED\":20,\"REGULAR\":8,\"NOT_REGULAR\":2,\"DROPPED_OUT\":1}", "31")));

        // THEN
        CohortAcademicOutcome stored = outcomeOf(cohort).orElseThrow();
        assertThat(stored.getValidatedEnrollments()).isEqualTo(31);
        assertThat(stored.getStatusCounts())
                .containsExactlyInAnyOrderEntriesOf(Map.of("PROMOTED", 20, "REGULAR", 8, "NOT_REGULAR", 2, "DROPPED_OUT", 1));
        assertThat(stored.getOrganizationId()).isEqualTo(TestOrganizations.ORGANIZATION_ID);
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
    }

    @Test
    @DisplayName("A redelivered event id is stored once")
    void onCourseEvent_sameEventIdTwice_storesOnce() {
        // GIVEN
        String cohort = newCohort();
        String value = envelope(UUID.randomUUID().toString(), archived(cohort, "{\"PROMOTED\":4}", "4"));
        consume(cohort, value);

        // WHEN
        consume(cohort, value);

        // THEN
        assertThat(outcomeOf(cohort).orElseThrow().getValidatedEnrollments()).isEqualTo(4);
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
        assertThat(counter().getDuplicatesDiscarded()).isEqualTo(1L);
    }

    @Test
    @DisplayName("A later event of the same cohort replaces the counts instead of adding to them")
    void onCourseEvent_sameCohortNewEvent_replacesTheCounts() {
        // GIVEN
        String cohort = newCohort();
        consume(cohort, envelope(UUID.randomUUID().toString(), archived(cohort, "{\"PROMOTED\":4}", "4")));

        // WHEN
        consume(cohort, envelope(UUID.randomUUID().toString(),
                archived(cohort, "{\"PROMOTED\":3,\"DROPPED_OUT\":2}", "5")));

        // THEN
        CohortAcademicOutcome stored = outcomeOf(cohort).orElseThrow();
        assertThat(stored.getValidatedEnrollments()).isEqualTo(5);
        assertThat(stored.getStatusCounts()).containsExactlyInAnyOrderEntriesOf(Map.of("PROMOTED", 3, "DROPPED_OUT", 2));
    }

    @Test
    @DisplayName("An event from a Courses version without the counts is marked processed and stores nothing")
    void onCourseEvent_archivedWithoutCounts_storesNothing() {
        // GIVEN
        String cohort = newCohort();
        String eventId = UUID.randomUUID().toString();

        // WHEN
        consume(cohort, envelope(eventId, archived(cohort, null, null)));

        // THEN
        assertThat(outcomeOf(cohort)).isEmpty();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isTrue();
        assertThat(counter().getEventsProcessed()).isEqualTo(1L);
        verify(deadLetterPublisher, never()).publish(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Counts that do not add up to the total go to the dead letter topic and store nothing")
    void onCourseEvent_countsDoNotAddUp_deadLettersWithoutStoring() {
        // GIVEN
        String cohort = newCohort();
        String eventId = UUID.randomUUID().toString();
        String value = envelope(eventId, archived(cohort, "{\"PROMOTED\":4,\"DROPPED_OUT\":1}", "6"));

        // WHEN
        consume(cohort, value);

        // THEN: and the event id stays free, so a corrected event can be processed
        verify(deadLetterPublisher).publish(TOPIC, cohort, value,
                "malformed COURSE_COHORT_ARCHIVED payload: final_academic_status_counts add up to 5 "
                        + "but validated_enrollments is 6");
        assertThat(outcomeOf(cohort)).isEmpty();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isFalse();
        assertThat(counter().getDeadLettered()).isEqualTo(1L);
    }

    @Test
    @DisplayName("With the flag off the event stores nothing and is not marked processed, so a replay stores it")
    void onCourseEvent_flagOff_storesNothingAndAcceptsTheReplay() {
        // GIVEN
        doReturn(false).when(ingestionProperties).isT02CohortArchivedEnabled();
        String cohort = newCohort();
        String eventId = UUID.randomUUID().toString();
        String value = envelope(eventId, archived(cohort, "{\"PROMOTED\":4}", "4"));

        // WHEN: it arrives with the flag off
        consume(cohort, value);

        // THEN
        assertThat(outcomeOf(cohort)).isEmpty();
        assertThat(processedEventRepository.existsByConsumerAndEventId(CONSUMER, eventId)).isFalse();
        assertThat(counterRepository.findAll()).isEmpty();

        // AND: the same event after the flag is turned on is stored, not taken for a duplicate
        doReturn(true).when(ingestionProperties).isT02CohortArchivedEnabled();
        consume(cohort, value);
        assertThat(outcomeOf(cohort).orElseThrow().getValidatedEnrollments()).isEqualTo(4);
    }

    @Test
    @DisplayName("A payload that names another cohort than the record key stores nothing")
    void onCourseEvent_payloadCohortDiffersFromKey_deadLetters() {
        // GIVEN
        String key = newCohort();
        String foreign = newCohort();
        String value = envelope(UUID.randomUUID().toString(), archived(foreign, "{\"PROMOTED\":4}", "4"));

        // WHEN
        consume(key, value);

        // THEN
        verify(deadLetterPublisher).publish(TOPIC, key, value,
                "COURSE_COHORT_ARCHIVED cohort does not match the record key");
        assertThat(outcomeOf(foreign)).isEmpty();
        assertThat(outcomeOf(key)).isEmpty();
    }

    @Test
    @DisplayName("The rates of a stored cohort come out of the strategy as a percentage of its validated enrollments")
    void strategy_storedCohort_computesBothRates() {
        // GIVEN: 20 promoted and 1 dropped out of 31
        String cohort = newCohort();
        consume(cohort, envelope(UUID.randomUUID().toString(), archived(cohort,
                "{\"PROMOTED\":20,\"REGULAR\":8,\"NOT_REGULAR\":2,\"DROPPED_OUT\":1}", "31")));

        // WHEN
        List<ReportRowDto> rows = rates(List.of(ReportDimension.COURSE), 5);

        // THEN
        ReportRowDto row = rows.stream()
                .filter(candidate -> cohort.equals(candidate.getDimensions().get(ReportDimension.COURSE)))
                .findFirst().orElseThrow();
        assertThat(row.getValues().get(ReportMetric.PROMOTION_RATE)).isEqualByComparingTo(new BigDecimal("64.5"));
        assertThat(row.getValues().get(ReportMetric.DROPOUT_RATE)).isEqualByComparingTo(new BigDecimal("3.2"));
    }

    @Test
    @DisplayName("A cohort below the minimum sample keeps its cells empty")
    void strategy_cohortBelowTheMinimum_keepsTheCellsEmpty() {
        // GIVEN: 3 validated enrollments against a minimum of 5
        String cohort = newCohort();
        consume(cohort, envelope(UUID.randomUUID().toString(), archived(cohort,
                "{\"PROMOTED\":2,\"DROPPED_OUT\":1}", "3")));

        // WHEN
        List<ReportRowDto> rows = rates(List.of(ReportDimension.COURSE), 5);

        // THEN
        ReportRowDto row = rows.stream()
                .filter(candidate -> cohort.equals(candidate.getDimensions().get(ReportDimension.COURSE)))
                .findFirst().orElseThrow();
        assertThat(row.getValues().get(ReportMetric.PROMOTION_RATE)).isNull();
        assertThat(row.getValues().get(ReportMetric.DROPOUT_RATE)).isNull();
    }

    @Test
    @DisplayName("A cohort of another organization is never read by the scope of this one")
    void strategy_cohortOfAnotherOrganization_isInvisible() {
        // GIVEN: a cohort stored for another organization, straight in the table
        String foreign = newCohort();
        UUID otherOrganization = UUID.fromString("33333333-3333-4333-8333-333333333333");
        jdbcTemplate.update("INSERT INTO reporting.cohort_academic_outcome "
                + "(course_id, organization_id, validated_enrollments, status_counts) VALUES (?, ?, 10, '{\"PROMOTED\":10}')",
                foreign, otherOrganization);

        // WHEN
        List<ReportRowDto> rows = rates(List.of(ReportDimension.COURSE), 5);

        // THEN
        assertThat(rows).noneMatch(row -> foreign.equals(row.getDimensions().get(ReportDimension.COURSE)));
    }
}
