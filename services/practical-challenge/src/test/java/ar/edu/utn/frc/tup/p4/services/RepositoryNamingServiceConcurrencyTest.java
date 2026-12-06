package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.RepositoryNameReservationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;

/**
 * Real PostgreSQL verification of the readable repository namespace: Flyway
 * applies V107 additively, the canonical key and unique indexes are enforced by
 * the database, the challenge row lock serializes attempt ordinals and a unique
 * collision aborts the transaction instead of letting it continue poisoned.
 */
@Testcontainers
@DataJpaTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(RepositoryNamingService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RepositoryNamingServiceConcurrencyTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(RepositoryNamingServiceConcurrencyTest.class);

    private static final long TIMEOUT_SECONDS = 10L;

    private static final String SHA = "a".repeat(40);

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final AtomicInteger LANGUAGE_SEQUENCE = new AtomicInteger();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private RepositoryNamingService naming;

    @MockitoSpyBean
    private RepositoryNameReservationJpaRepository reservations;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanSlate() {
        reset(reservations);
        jdbc.execute("truncate table repository_name_reservations, attempts, practical_challenges, "
                + "challenge_types, profiles, languages cascade");
    }

    @Test
    void twoConcurrentAttemptStartsGetDifferentOrdinals() throws Exception {
        seedChallenge("challenge-race-attempt", "suma-prof", ProvisioningStatus.READY);
        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<AttemptRepositoryName> first = pool.submit(reserveAttempt("attempt-race-a", bothReady));
            Future<AttemptRepositoryName> second = pool.submit(reserveAttempt("attempt-race-b", bothReady));

            List<AttemptRepositoryName> names = List.of(
                    first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            assertThat(names).extracting(AttemptRepositoryName::ordinal).containsExactlyInAnyOrder(1, 2);
            assertThat(names).extracting(AttemptRepositoryName::name).doesNotHaveDuplicates();
            assertThat(jdbc.queryForObject("select count(*) from repository_name_reservations "
                    + "where practical_challenge_id = 'challenge-race-attempt'", Integer.class)).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoConcurrentTemplatesWithTheSameTitleAndProfessorGetDifferentNames() throws Exception {
        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(reserveTemplate("challenge-race-template-a", bothReady));
            Future<String> second = pool.submit(reserveTemplate("challenge-race-template-b", bothReady));

            List<String> names = List.of(
                    first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            assertThat(names).containsExactlyInAnyOrder("suma-prof", "suma-prof-2");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoConcurrentReplaysOfTheSameChallengeShareOneReservation() throws Exception {
        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = pool.submit(reserveTemplate("challenge-race-same", bothReady));
            Future<String> second = pool.submit(reserveTemplate("challenge-race-same", bothReady));

            assertThat(first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                    .isEqualTo(second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertThat(reservations.findAll().stream()
                    .filter(reservation -> reservation.getKind() == Kind.TEMPLATE)
                    .filter(reservation -> reservation.getOwnerId().equals("challenge-race-same"))
                    .count()).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void advancesPastProviderAndDatabaseCandidatesAtomically() {
        seedChallenge("challenge-next", "suma-prof", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-next", "suma", "prof");
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                "suma-prof-2", "challenge-foreign", "suma", "prof"));

        String advanced = naming.reserveNextTemplateName("challenge-next",
                List.of("suma-prof", "SUMA-PROF-2"));

        assertThat(advanced).isEqualTo("suma-prof-3");
        assertThat(challengeSlug("challenge-next")).isEqualTo("suma-prof-3");
        assertThat(reservations.existsByCanonicalRepositoryName("suma-prof")).isFalse();
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-foreign"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof-2");
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-next"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof-3");
    }

    @Test
    void rejectsAMaterializedChallengeWithoutRenamingIt() {
        seedChallenge("challenge-materialized", "suma-prof", ProvisioningStatus.READY);
        naming.reserveTemplateName("challenge-materialized", "suma", "prof");

        assertThatThrownBy(() -> naming.reserveNextTemplateName("challenge-materialized",
                List.of("suma-prof")))
                .isInstanceOf(RepositoryConflictException.class);

        assertThat(challengeSlug("challenge-materialized")).isEqualTo("suma-prof");
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-materialized"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof");
    }

    @Test
    void aUniqueCollisionAbortsTheTransactionAndAFreshRetrySucceeds() {
        seedChallenge("challenge-collision", "suma-prof", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-collision", "suma", "prof");
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                "suma-prof-2", "challenge-foreign", "suma", "prof"));
        doReturn(false).when(reservations).existsByCanonicalRepositoryName("suma-prof-2");

        assertThatThrownBy(() -> naming.reserveNextTemplateName("challenge-collision",
                List.of("suma-prof")))
                .isInstanceOf(RepositoryConflictException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        assertThat(challengeSlug("challenge-collision")).isEqualTo("suma-prof");
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-collision"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof");

        reset(reservations);
        String advanced = naming.reserveNextTemplateName("challenge-collision", List.of("suma-prof"));

        assertThat(advanced).isEqualTo("suma-prof-3");
        assertThat(challengeSlug("challenge-collision")).isEqualTo("suma-prof-3");
    }

    @Test
    void flywayV107RollsForwardLegacyRowsWithoutDataLoss() throws Exception {
        String schema = "additive_proof";
        try {
            jdbc.execute("drop schema if exists " + schema + " cascade");
            flyway(schema, MigrationVersion.fromVersion("106")).migrate();
            seedLegacySchema(schema);

            flyway(schema, MigrationVersion.fromVersion("108")).migrate();

            assertThat(jdbc.queryForObject("select count(*) from " + schema
                    + ".flyway_schema_history where version = '107' and success", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("select repository_slug from " + schema
                    + ".practical_challenges where practical_challenge_id = 'challenge-legacy'",
                    String.class)).isNull();
            assertThat(jdbc.queryForObject("select repository_name from " + schema
                    + ".attempts where attempt_id = 'attempt-legacy'", String.class)).isNull();
            assertThat(jdbc.queryForObject("select attempt_ordinal from " + schema
                    + ".attempts where attempt_id = 'attempt-legacy'", Integer.class)).isNull();
            assertThat(columnIsNullable(schema, "practical_challenges", "repository_slug")).isTrue();
            assertThat(columnIsNullable(schema, "attempts", "repository_name")).isTrue();
            assertThat(columnIsNullable(schema, "attempts", "attempt_ordinal")).isTrue();
            assertThat(indexExists(schema, "uq_attempts_attempt_ordinal")).isTrue();
        } finally {
            jdbc.execute("drop schema if exists " + schema + " cascade");
        }
    }

    @Test
    void flywayAppliesV107AdditivelyAndEnforcesTheCanonicalConstraint() {
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history "
                + "where version = '107' and success", Integer.class)).isOne();
        assertThat(columnIsNullable("practical_challenges", "repository_slug")).isTrue();
        assertThat(columnIsNullable("attempts", "repository_name")).isTrue();
        assertThat(columnIsNullable("attempts", "attempt_ordinal")).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from pg_indexes where schemaname = current_schema() "
                + "and indexname = 'uq_attempts_attempt_ordinal'", Integer.class)).isOne();

        seedLegacyChallengeAndAttempt();

        assertThat(jdbc.queryForObject("select repository_slug from practical_challenges "
                + "where practical_challenge_id = 'challenge-legacy'", String.class)).isNull();
        assertThat(jdbc.queryForObject("select repository_name from attempts "
                + "where attempt_id = 'attempt-legacy'", String.class)).isNull();
        assertThat(jdbc.queryForObject("select attempt_ordinal from attempts "
                + "where attempt_id = 'attempt-legacy'", Integer.class)).isNull();

        assertThatThrownBy(() -> jdbc.update("insert into repository_name_reservations "
                + "(canonical_repository_name, repository_name, reservation_kind, owner_id, "
                + "practical_challenge_id, student_id, academic_ordinal) "
                + "values ('suma-prof', 'otro-prof', 'ATTEMPT', 'attempt-mismatch', "
                + "'challenge-legacy', 'legacy-student', 1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Callable<AttemptRepositoryName> reserveAttempt(String attemptId, CyclicBarrier bothReady) {
        return () -> {
            bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return naming.reserveAttemptName(attemptId, "challenge-race-attempt", "student-race", "12345678");
        };
    }

    private Callable<String> reserveTemplate(String challengeId, CyclicBarrier bothReady) {
        return () -> {
            bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return naming.reserveTemplateName(challengeId, "suma", "prof");
        };
    }

    private String challengeSlug(String challengeId) {
        return jdbc.queryForObject("select repository_slug from practical_challenges "
                + "where practical_challenge_id = ?", String.class, challengeId);
    }

    private boolean columnIsNullable(String table, String column) {
        return "YES".equals(jdbc.queryForObject("select is_nullable from information_schema.columns "
                + "where table_schema = current_schema() and table_name = ? and column_name = ?",
                String.class, table, column));
    }

    private boolean columnIsNullable(String schema, String table, String column) {
        return "YES".equals(jdbc.queryForObject("select is_nullable from information_schema.columns "
                + "where table_schema = ? and table_name = ? and column_name = ?",
                String.class, schema, table, column));
    }

    private boolean indexExists(String schema, String indexName) {
        return jdbc.queryForObject("select count(*) from pg_indexes where schemaname = ? and indexname = ?",
                Integer.class, schema, indexName) == 1;
    }

    private Flyway flyway(String schema, MigrationVersion target) {
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .schemas(schema)
                .defaultSchema(schema);
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    private void seedLegacySchema(String schema) {
        jdbc.update("insert into " + schema + ".languages (language_id, name) "
                + "values ('lang-legacy', 'JAVA-LEGACY')");
        jdbc.update("insert into " + schema + ".profiles (profile_id, name, language_id, version, is_active) "
                + "values ('profile-legacy', 'Java', 'lang-legacy', 1, true)");
        jdbc.update("insert into " + schema + ".challenge_types (challenge_type_id, profile_id, "
                + "modification_datetime, version, is_active, allow_multifile) "
                + "values ('type-legacy', 'profile-legacy', now(), 1, true, false)");
        jdbc.update("insert into " + schema + ".practical_challenges (practical_challenge_id, challenge_id, "
                + "challenge_type_id, statement, repository_url, version_commit_sha, user_creator_id, "
                + "creation_datetime, version, provisioning_status) values ('challenge-legacy', "
                + "'challenge-legacy', 'type-legacy', 'statement', 'https://git.test/org/challenge-legacy', ?, "
                + "'professor-1', now(), 1, 'READY')", SHA);
        jdbc.update("insert into " + schema + ".attempts (attempt_id, practical_challenge_id, repository_url, "
                + "creation_datetime, student_id) values ('attempt-legacy', 'challenge-legacy', "
                + "'https://git.test/org/attempt-legacy', now(), 'legacy-student')");
    }

    private void seedChallenge(String id, String slug, ProvisioningStatus status) {
        seedCatalog(id);
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, version_commit_sha, repository_slug, user_creator_id, "
                + "creation_datetime, version, provisioning_status, organization_id) "
                + "values (?, ?, ?, 'statement', ?, ?, ?, 'professor-1', now(), 1, ?, ?)",
                id, id, "type-" + id, "https://git.test/org/" + id, SHA, slug, status.name(),
                TEST_ORGANIZATION_ID);
    }

    private void seedLegacyChallengeAndAttempt() {
        seedCatalog("challenge-legacy");
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, version_commit_sha, user_creator_id, creation_datetime, version, "
                + "provisioning_status, organization_id) values ('challenge-legacy', 'challenge-legacy', "
                + "'type-challenge-legacy', 'statement', 'https://git.test/org/challenge-legacy', ?, 'professor-1', "
                + "now(), 1, 'READY', ?)", SHA, TEST_ORGANIZATION_ID);
        jdbc.update("insert into attempts (attempt_id, practical_challenge_id, repository_url, "
                + "creation_datetime, student_id, organization_id) values ('attempt-legacy', 'challenge-legacy', "
                + "'https://git.test/org/attempt-legacy', now(), 'legacy-student', ?)", TEST_ORGANIZATION_ID);
    }

    private void seedCatalog(String id) {
        String languageName = "JAVA-CON-" + LANGUAGE_SEQUENCE.incrementAndGet();
        jdbc.update("insert into languages (language_id, name) values (?, ?)", "lang-" + id, languageName);
        jdbc.update("insert into profiles (profile_id, name, language_id, version, is_active) "
                + "values (?, 'Java', ?, 1, true)", "profile-" + id, "lang-" + id);
        jdbc.update("insert into challenge_types (challenge_type_id, profile_id, modification_datetime, version, "
                + "is_active, allow_multifile, frontend_kind) values (?, ?, now(), 1, true, false, 'NONE')",
                "type-" + id, "profile-" + id);
    }
}
