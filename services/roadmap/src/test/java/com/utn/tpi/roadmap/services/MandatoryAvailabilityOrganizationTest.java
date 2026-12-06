package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.organization.RoadmapTenantIdentifierResolver;
import com.utn.tpi.roadmap.entities.StudentMandatoryAvailabilityEntity;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real Flyway, Hibernate tenant filtering and repository locks without HTTP or a tenant fallback. */
class MandatoryAvailabilityOrganizationTest {

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID localId = UUID.randomUUID();

    private JdbcTemplate jdbc;

    private SessionFactory sessions;

    private StudentMandatoryAvailabilityRepository availability;

    private TransactionTemplate transactions;

    @BeforeEach
    void migrateAndStartHibernate() {
        String url = System.getProperty("availability.test.jdbc-url", "jdbc:h2:mem:availability-org-"
                + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        String schema = url.startsWith("jdbc:postgresql:")
                ? "availability_" + UUID.randomUUID().toString().replace("-", "") : "public";
        String user = System.getProperty("availability.test.jdbc-user", "sa");
        String password = System.getProperty("availability.test.jdbc-password", "");
        String vendor = url.startsWith("jdbc:postgresql:") ? "postgresql" : "h2";
        if (url.startsWith("jdbc:postgresql:")) {
            url += (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        }
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, user, password);
        jdbc = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource)
                .schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration", "classpath:db/migration-vendor/" + vendor).load().migrate();
        jdbc.update("INSERT INTO student_mandatory_availability (id, course_cohort_id, student_id, "
                        + "mandatory_completed_count, mandatory_available_count, optional_available_count, "
                        + "occurred_at, created_at, organization_id) "
                        + "VALUES (?, ?, ?, 0, 1, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?)",
                localId, course, student, TestOrganization.ID);
        RoadmapTenantIdentifierResolver resolver = new RoadmapTenantIdentifierResolver();
        Configuration configuration = new Configuration().addAnnotatedClass(StudentMandatoryAvailabilityEntity.class)
                .setProperty("hibernate.connection.url", url)
                .setProperty("hibernate.connection.username", user)
                .setProperty("hibernate.connection.password", password)
                .setProperty("hibernate.default_schema", schema)
                .setProperty("hibernate.hbm2ddl.auto", "validate");
        configuration.getProperties().put("hibernate.tenant_identifier_resolver", resolver);
        sessions = configuration.buildSessionFactory();
        availability = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(sessions))
                .getRepository(StudentMandatoryAvailabilityRepository.class);
        transactions = new TransactionTemplate(new JpaTransactionManager(sessions));
        resolver.completeBootstrap();
    }

    @AfterEach
    void closeSessionsAndCheckContext() {
        if (sessions != null) {
            sessions.close();
        }
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void organizationIsRequiredWithoutADefaultAndScopesTheUniqueConstraint() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO student_mandatory_availability (id, course_cohort_id, "
                + "student_id, mandatory_completed_count, mandatory_available_count, optional_available_count, "
                + "occurred_at, created_at) VALUES (?, ?, ?, 0, 1, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        UUID other = UUID.randomUUID();
        OrganizationContext.withOrganization(other, () -> transactions.executeWithoutResult(status ->
                availability.saveAndFlush(state(7))));
        assertThatThrownBy(() -> OrganizationContext.withOrganization(other,
                () -> transactions.executeWithoutResult(status -> availability.saveAndFlush(state(9)))))
                .hasRootCauseInstanceOf(java.sql.SQLException.class)
                .hasStackTraceContaining("uq_student_mandatory_availability");
    }

    @Test
    void readsAndLocksCannotSeeAnotherOrganizationsStateAndWritesStayLocal() {
        UUID other = UUID.randomUUID();
        OrganizationContext.withOrganization(other, () -> transactions.executeWithoutResult(status -> {
            assertThat(availability.findById(localId)).isEmpty();
            assertThat(availability.findByCourseCohortIdAndStudentId(course, student)).isEmpty();
            assertThat(availability.findWithLockByCourseCohortIdAndStudentId(course, student)).isEmpty();
            availability.saveAndFlush(state(7));
        }));
        OrganizationContext.withOrganization(TestOrganization.ID,
                () -> transactions.executeWithoutResult(status -> {
                    StudentMandatoryAvailabilityEntity local = availability
                            .findWithLockByCourseCohortIdAndStudentId(course, student).orElseThrow();
                    assertThat(local.getId()).isEqualTo(localId);
                    assertThat(local.getMandatoryAvailableCount()).isEqualTo(1);
                    local.setMandatoryAvailableCount(3);
                }));
        OrganizationContext.withOrganization(other, () -> transactions.executeWithoutResult(status -> {
            StudentMandatoryAvailabilityEntity local = availability
                    .findByCourseCohortIdAndStudentId(course, student).orElseThrow();
            assertThat(local.getOrganizationId()).isEqualTo(other);
            assertThat(local.getMandatoryAvailableCount()).isEqualTo(7);
        }));
    }

    @Test
    void aJobWithoutAnOrganizationCannotOpenATransactionInActiveMode() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> availability.findAll()))
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    private StudentMandatoryAvailabilityEntity state(int available) {
        return StudentMandatoryAvailabilityEntity.builder().courseCohortId(course).studentId(student)
                .mandatoryAvailableCount(available).occurredAt(Instant.now()).build();
    }
}
