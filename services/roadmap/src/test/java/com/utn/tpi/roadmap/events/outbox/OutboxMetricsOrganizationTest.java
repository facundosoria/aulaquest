package com.utn.tpi.roadmap.events.outbox;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.health.OutboxHealthIndicator;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.organization.RoadmapTenantIdentifierResolver;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real migrations and active Hibernate tenancy reproduce the actuator/scheduler execution context. */
class OutboxMetricsOrganizationTest {

    private JdbcTemplate jdbc;

    private SessionFactory sessions;

    private OutboxEventRepository repository;

    private SimpleMeterRegistry registry;

    private OutboxMetrics metrics;

    @BeforeEach
    void setUp() {
        String url = System.getProperty("outbox.test.jdbc-url", "jdbc:h2:mem:outbox-org-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        boolean postgres = url.startsWith("jdbc:postgresql:");
        String schema = postgres ? "outbox_" + UUID.randomUUID().toString().replace("-", "") : "public";
        if (postgres) {
            url += (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        }
        String user = System.getProperty("outbox.test.jdbc-user", "sa");
        String password = System.getProperty("outbox.test.jdbc-password", "");
        DriverManagerDataSource source = new DriverManagerDataSource(url, user, password);
        jdbc = new JdbcTemplate(source);
        String vendor = postgres ? "postgresql" : "h2";
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration", "classpath:db/migration-vendor/" + vendor).load().migrate();
        insertPending();
        RoadmapTenantIdentifierResolver resolver = new RoadmapTenantIdentifierResolver();
        Configuration configuration = new Configuration().addAnnotatedClass(OutboxEventEntity.class)
                .setProperty("hibernate.connection.url", url).setProperty("hibernate.connection.username", user)
                .setProperty("hibernate.connection.password", password).setProperty("hibernate.default_schema", schema)
                .setProperty("hibernate.hbm2ddl.auto", "validate");
        configuration.getProperties().put("hibernate.tenant_identifier_resolver", resolver);
        sessions = configuration.buildSessionFactory();
        repository = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(sessions))
                .getRepository(OutboxEventRepository.class);
        resolver.completeBootstrap();
        registry = new SimpleMeterRegistry();
        metrics = new OutboxMetrics(jdbc, registry);
    }

    @AfterEach
    void closeResources() {
        if (sessions != null) {
            sessions.close();
        }
        if (registry != null) {
            registry.close();
        }
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void actuatorAndSchedulerWorkWithoutTenantWhileJpaRemainsClosed() {
        assertThatThrownBy(() -> repository.countByStatus(OutboxStatus.PENDING))
                .hasRootCauseInstanceOf(IllegalStateException.class);
        assertThat(metrics.capture().pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT organization_id FROM outbox_event", UUID.class))
                .isEqualTo(TestOrganization.ID);

        metrics.refresh();

        assertThat(registry.get(OutboxMetrics.PENDING_GAUGE).gauge().value()).isEqualTo(1.0d);
        assertThat(health().health().getStatus()).isEqualTo(Status.UP);
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void failuresInAnyOrganizationDegradeGlobalHealthWithoutIncludingDeletedRows() {
        UUID otherOrganization = UUID.randomUUID();
        jdbc.update("INSERT INTO outbox_event (id, event_id, event_type, aggregate_type, aggregate_id, "
                        + "course_cohort_id, message_key, payload, status, attempts, created_at, organization_id) "
                        + "VALUES (?, ?, 'NODE_COMPLETED', 'NODE', ?, ?, 'student', '{}', 'FAILED', 5, ?, ?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Timestamp.from(Instant.now()), otherOrganization);
        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            metrics.refresh();
            assertThat(registry.get(OutboxMetrics.FAILED_GAUGE).gauge().value()).isEqualTo(1.0d);
            assertThat(health().health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        });

        jdbc.update("UPDATE outbox_event SET deleted_at = CURRENT_TIMESTAMP WHERE status = 'FAILED'");

        assertThat(metrics.capture().failed()).isZero();
        assertThat(health().health().getStatus()).isEqualTo(Status.UP);
    }

    private void insertPending() {
        jdbc.update("INSERT INTO outbox_event (id, event_id, event_type, aggregate_type, aggregate_id, "
                        + "course_cohort_id, message_key, payload, status, attempts, created_at, organization_id) "
                        + "VALUES (?, ?, 'NODE_COMPLETED', 'NODE', ?, ?, 'student', '{}', 'PENDING', 0, ?, ?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Timestamp.from(Instant.now()), TestOrganization.ID);
    }

    @Test
    void outboxEventWithoutOrganizationIsRejectedAndNoDefaultRemains() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO outbox_event (id, event_id, event_type, aggregate_type, "
                        + "aggregate_id, course_cohort_id, message_key, payload, status, attempts, created_at) "
                        + "VALUES (?, ?, 'NODE_COMPLETED', 'NODE', ?, ?, 'student', '{}', 'PENDING', 0, ?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Timestamp.from(Instant.now()))).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void futureSystemBadgeSeedsRemainGlobalAfterOrganizationMigration() {
        UUID badge = UUID.randomUUID();
        jdbc.update("INSERT INTO badge (id, origin, type, name, icon_code, created_at) "
                        + "VALUES (?, 'SYSTEM', 'CROSS_CUTTING', 'Global seed', 'star', CURRENT_TIMESTAMP)", badge);

        assertThat(jdbc.queryForObject("SELECT organization_id FROM badge WHERE id = ?", UUID.class, badge))
                .isNull();
    }

    private OutboxHealthIndicator health() {
        OutboxProperties properties = new OutboxProperties(3000L, 5, 50, Duration.ofSeconds(10),
                Duration.ofSeconds(3), Duration.ofMinutes(5), Duration.ofMinutes(10));
        return new OutboxHealthIndicator(metrics, properties, true, "roadmap.events");
    }
}
