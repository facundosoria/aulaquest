package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies that quarantined ownership is hidden by every normal repository reader. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Course ownership logical invalidation")
class CourseOrganizationInvalidationTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String ACTIVE = "ae5f644b-d588-4ccc-bf8a-306a198f3632";
    private static final String INVALID = "02f49488-634e-461b-b986-de4127583823";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static SessionFactory sessionFactory;
    private EntityManager entityManager;
    private CourseOrganizationRepository repository;

    @BeforeAll
    static void prepareSchema() {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute("CREATE SCHEMA reporting");
        jdbc.execute("CREATE TABLE reporting.course_organization (course_id VARCHAR(64) PRIMARY KEY, "
                + "organization_id UUID NOT NULL, registered_at TIMESTAMPTZ NOT NULL DEFAULT now())");
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("reporting").locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion(MigrationVersion.fromVersion("180"))
                .target(MigrationVersion.fromVersion("181")).load().migrate();
        sessionFactory = new Configuration().addAnnotatedClass(CourseOrganization.class)
                .setProperty("hibernate.connection.url", POSTGRES.getJdbcUrl())
                .setProperty("hibernate.connection.username", POSTGRES.getUsername())
                .setProperty("hibernate.connection.password", POSTGRES.getPassword())
                .setProperty("hibernate.hbm2ddl.auto", "validate").buildSessionFactory();
    }

    @BeforeEach
    void openTransaction() {
        entityManager = sessionFactory.createEntityManager();
        entityManager.getTransaction().begin();
        repository = new JpaRepositoryFactory(entityManager).getRepository(CourseOrganizationRepository.class);
        CourseOrganization active = ownership(ACTIVE);
        CourseOrganization invalid = ownership(INVALID);
        invalid.setInvalidatedAt(OffsetDateTime.parse("2026-11-17T12:00:00Z"));
        invalid.setInvalidationReason("ENROLLMENT_KEY_AS_COURSE");
        entityManager.persist(active);
        entityManager.persist(invalid);
        entityManager.flush();
        entityManager.clear();
    }

    @AfterEach
    void rollbackTransaction() {
        entityManager.getTransaction().rollback();
        entityManager.close();
    }

    @AfterAll
    static void closeFactory() {
        if (sessionFactory != null) {
            sessionFactory.close();
        }
    }

    @Test
    @DisplayName("Lookup by ID hides the invalid row and retains its physical evidence")
    void findById_invalidatedAssociation_returnsEmptyWithoutDeletingRow() {
        // GIVEN
        assertTrue(repository.findById(ACTIVE).isPresent());
        // WHEN
        boolean visible = repository.findById(INVALID).isPresent();
        // THEN
        assertFalse(visible);
        Number count = (Number) entityManager.createNativeQuery(
                "SELECT count(*) FROM reporting.course_organization WHERE course_id = :id")
                .setParameter("id", INVALID).getSingleResult();
        assertEquals(1L, count.longValue());
    }

    @Test
    @DisplayName("Refresh and name readers do not receive invalidated associations")
    void findAllAndFindAllById_invalidatedAssociation_returnOnlyActiveOwnership() {
        // GIVEN
        List<String> identifiers = List.of(ACTIVE, INVALID);
        // WHEN
        List<CourseOrganization> all = repository.findAll();
        List<CourseOrganization> selected = repository.findAllById(identifiers);
        // THEN
        assertEquals(List.of(ACTIVE), all.stream().map(CourseOrganization::getCourseId).toList());
        assertEquals(List.of(ACTIVE), selected.stream().map(CourseOrganization::getCourseId).toList());
    }

    @Test
    @DisplayName("Platform export discovery excludes enrollment-key contamination")
    void findCourseIdsByOrganizationId_invalidatedEnrollment_returnsRealCohort() {
        // GIVEN
        UUID otherOrganization = UUID.randomUUID();
        // WHEN
        List<String> actual = repository.findCourseIdsByOrganizationId(ORGANIZATION);
        // THEN
        assertEquals(List.of(ACTIVE), actual);
        assertTrue(repository.findCourseIdsByOrganizationId(otherOrganization).isEmpty());
    }

    @Test
    @DisplayName("The native conflict-safe insert cannot reactivate a quarantined primary key")
    void insertIfAbsent_invalidatedIdentifier_doesNotReactivateOrReassignIt() {
        // GIVEN
        UUID otherOrganization = UUID.randomUUID();
        // WHEN
        int inserted = repository.insertIfAbsent(INVALID, otherOrganization);
        entityManager.clear();
        // THEN
        assertEquals(0, inserted);
        assertFalse(repository.findById(INVALID).isPresent());
        Object owner = entityManager.createNativeQuery(
                "SELECT organization_id FROM reporting.course_organization WHERE course_id = :id")
                .setParameter("id", INVALID).getSingleResult();
        assertEquals(ORGANIZATION.toString(), owner.toString());
    }

    private static CourseOrganization ownership(String identifier) {
        CourseOrganization ownership = new CourseOrganization();
        ownership.setCourseId(identifier);
        ownership.setOrganizationId(ORGANIZATION);
        return ownership;
    }
}
