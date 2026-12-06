package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSources;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditRecorderImpl;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProcessedEvent;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.JpaProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Exercises course audit projection with real migrations and transactions. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = CourseAuditProjectorIntegrationTest.ProjectionConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
@DisplayName("Course audit projection on PostgreSQL")
class CourseAuditProjectorIntegrationTest {

    /** Isolated database with the production migration chain. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Tenant already resolved by the future consumer. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    /** Cohort associated with the audit entry. */
    private static final UUID COHORT_ID = UUID.randomUUID();

    /** Stable source event identity. */
    private static final String EVENT_ID = UUID.randomUUID().toString();

    /** Independent audit processing identity. */
    private static final String CONSUMER = "courses-audit-consumer";

    /** Event author, distinct from the assigned professor. */
    private static final String ACTOR_ID = UUID.randomUUID().toString();

    /** Professor affected by the assignment. */
    private static final String PROFESSOR_ID = UUID.randomUUID().toString();

    /** Reported event time with PostgreSQL-compatible precision. */
    private static final Instant OCCURRED_AT = Instant.parse("2026-11-12T10:00:00Z");

    /** Real projection orchestration. */
    private final CourseAuditProjector projector;

    /** Audit persistence and JSONB mapping. */
    private final AuditEntryRepository repository;

    /** Durable consumer-specific deduplication. */
    private final ProcessedEventRepository processedEvents;

    /** SQL cleanup bypassing the append-only DELETE trigger. */
    private final JdbcTemplate jdbc;

    /** Transaction owned by the simulated listener. */
    private final PlatformTransactionManager transactionManager;

    /** Historical names resolved by the caller before transaction entry. */
    private static final CourseAuditNames NAMES = CourseAuditNames.builder().courseName("Java")
            .actorName("An Author").professorName("A Professor").build();

    /** Uses PostgreSQL and production migrations through the audit foundation.
     * @param registry dynamic test settings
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

    /** Resets both stores without invoking append-only row triggers. */
    @AfterEach
    void cleanEntries() {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry, reporting.processed_event");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Verifies the persisted row and its independent processing marker. */
    @Test
    @DisplayName("One accepted event persists the complete audit column contract")
    void project_newEvent_persistsExpectedColumns() {
        // GIVEN
        CourseAuditEvent event = assignment();
        // WHEN
        CourseAuditProjectionOutcome outcome = project(event);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.RECORDED);
        assertThat(repository.findAll()).singleElement().satisfies(entry -> {
            assertThat(entry.getId()).isNotNull();
            assertThat(entry.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
            assertThat(entry.getOccurredAt()).isEqualTo(OCCURRED_AT);
            assertThat(entry.getEventType()).isEqualTo(AuditActions.PROFESSOR_ASSIGNED);
            assertThat(entry.getEntityType()).isEqualTo(AuditEntityTypes.COURSE_COHORT);
            assertThat(entry.getEntityKey()).isEqualTo(event.getEntityKey());
            assertThat(entry.getEntityLabel()).isEqualTo("Java");
            assertThat(entry.getCourseId()).isEqualTo(COHORT_ID);
            assertThat(entry.getActorId()).isEqualTo(ACTOR_ID);
            assertThat(entry.getActorName()).isEqualTo("An Author");
            assertThat(entry.getActorKind()).isEqualTo("PERSON");
            assertThat(entry.getActorRole()).isNull();
            assertThat(entry.getOldValue()).isNull();
            assertThat(entry.getNewValue()).isEqualTo(Map.of("professor_id", PROFESSOR_ID,
                    "professor_name", "A Professor", "role", "PROFESSOR"));
            assertThat(entry.getReason()).isNull();
            assertThat(entry.getCorrelationId()).isEqualTo("request-1");
            assertThat(entry.getSource()).isEqualTo(AuditSources.COURSE_SERVICE);
            assertThat(entry.getSourceEventId()).isEqualTo(EVENT_ID);
        });
        assertThat(processedEvents.findAll()).singleElement().satisfies(marker -> {
            assertThat(marker.getConsumer()).isEqualTo(CONSUMER);
            assertThat(marker.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
            assertThat(marker.getEventId()).isEqualTo(EVENT_ID);
            assertThat(marker.getEventType()).isEqualTo(event.getEventType());
            assertThat(marker.getSourceTopic()).isEqualTo("courses.events");
        });
    }

    /** Redelivery retains one audit row with pre-resolved names. */
    @Test
    @DisplayName("Redelivery commits one row using pre-resolved names")
    void project_sameEventTwice_recordsOnce() {
        // GIVEN
        CourseAuditEvent event = assignment();
        project(event);
        // WHEN
        CourseAuditProjectionOutcome outcome = project(event);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.DUPLICATE);
        assertThat(repository.count()).isEqualTo(1L);
        assertThat(processedEvents.count()).isEqualTo(1L);
    }

    /** Audit source identity survives loss of the processed-event marker. */
    @Test
    @DisplayName("Replay after processed-event loss still leaves one audit row")
    void project_markerLost_usesAuditBackstop() {
        // GIVEN
        CourseAuditEvent event = assignment();
        project(event);
        jdbc.execute("TRUNCATE TABLE reporting.processed_event");
        // WHEN
        CourseAuditProjectionOutcome outcome = project(event);
        // THEN
        assertThat(outcome).isEqualTo(CourseAuditProjectionOutcome.DUPLICATE);
        assertThat(repository.count()).isEqualTo(1L);
        assertThat(processedEvents.count()).isEqualTo(1L);
    }

    /** Both writes must roll back when the caller fails after projection. */
    @Test
    @DisplayName("Caller rollback removes both the audit row and processing marker")
    void project_callerFails_rollsBackBothWrites() {
        // GIVEN
        CourseAuditEvent event = assignment();
        // WHEN
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            projector.project(event, EVENT_ID, ORGANIZATION_ID, NAMES);
            repository.flush();
            processedEvents.flush();
            throw new IllegalStateException("Listener failed after projection");
        }));
        // THEN
        assertThat(repository.count()).isZero();
        assertThat(processedEvents.count()).isZero();
        assertThat(project(event)).isEqualTo(CourseAuditProjectionOutcome.RECORDED);
    }

    /** Executes one simulated listener transaction.
     * @param event parsed facts
     * @return projection result after commit
     */
    private CourseAuditProjectionOutcome project(CourseAuditEvent event) {
        return new TransactionTemplate(transactionManager).execute(status -> projector.project(event, EVENT_ID, ORGANIZATION_ID, NAMES));
    }

    /** Supplies already parsed professor assignment facts.
     * @return immutable event snapshots
     */
    private static CourseAuditEvent assignment() {
        return CourseAuditEvent.builder().eventType(AuditActions.PROFESSOR_ASSIGNED)
                .cohortId(COHORT_ID).actorId(ACTOR_ID).professorId(PROFESSOR_ID)
                .professorRole("PROFESSOR").occurredAt(OCCURRED_AT)
                .entityKey("COH-ABCDEF12").correlationId("request-1")
                .newValue(Map.of("professor_id", PROFESSOR_ID, "role", "PROFESSOR")).build();
    }

    /** Loads persistence and projection without Kafka or remote clients. */
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {AuditEntry.class, ProcessedEvent.class})
    @EnableJpaRepositories(basePackageClasses = {AuditEntryRepository.class, ProcessedEventRepository.class})
    @Import({CourseAuditProjector.class, CourseAuditProperties.class, JpaProcessedEventRegistry.class,
            AuditRecorderImpl.class, AuditSnapshotSanitizer.class, AuditCorrelationResolver.class,
            AuditActorContext.class})
    static class ProjectionConfiguration {
    }
}
