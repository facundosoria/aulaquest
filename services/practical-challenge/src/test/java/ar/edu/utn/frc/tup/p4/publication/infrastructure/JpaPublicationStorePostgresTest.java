package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V204 on real PostgreSQL: the declared component ids are a jsonb array that the entity reads and writes as a list,
 * and an absent set stays a SQL NULL rather than a JSON null.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class JpaPublicationStorePostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JpaPublicationStorePostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired
    private PublicationRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private static StoredPublication publication(String challenge, String operation, List<String> declared) {
        FrozenComponent api = new FrozenComponent("api", "spring-boot", "java-21", "sha256:" + "d".repeat(64),
                "BACKEND", ".", "org/template", "e".repeat(40));
        PublicationSnapshot snapshot = new PublicationSnapshot(challenge, "draft-1", "a".repeat(40), "b".repeat(40),
                UUID.fromString("00000000-0000-0000-0000-000000000001"), "1".repeat(64), "2".repeat(64),
                "3".repeat(64), List.of(api), "9".repeat(64), "{\"composition_version\": 2}\n", declared);
        return new StoredPublication(operation, "4".repeat(64), snapshot, Instant.parse("2026-10-27T00:00:00Z"));
    }

    @Test
    void theDeclaredComponentsAreAJsonbArrayThatReadsBackAsAList() {
        JpaPublicationStore store = new JpaPublicationStore(repository);
        store.save(publication("pg-challenge-1", "pg-op-1", List.of("api", "web")));
        entityManager.flush();
        entityManager.clear();

        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns "
                + "WHERE table_name = 'practical_publications' AND column_name = 'declared_components'",
                String.class)).isEqualTo("jsonb");
        assertThat(jdbc.queryForObject("SELECT declared_components::text FROM practical_publications "
                + "WHERE challenge_id = 'pg-challenge-1'", String.class)).isEqualTo("[\"api\", \"web\"]");
        assertThat(store.findLatest("pg-challenge-1").orElseThrow().snapshot().declaredComponents())
                .containsExactly("api", "web");
    }

    @Test
    void anUnknownSetIsASqlNullAndReadsBackAsNull() {
        JpaPublicationStore store = new JpaPublicationStore(repository);
        store.save(publication("pg-challenge-2", "pg-op-2", null));
        entityManager.flush();
        entityManager.clear();

        assertThat(jdbc.queryForObject("SELECT declared_components IS NULL FROM practical_publications "
                + "WHERE challenge_id = 'pg-challenge-2'", Boolean.class)).isTrue();
        assertThat(store.findLatest("pg-challenge-2").orElseThrow().snapshot().declaredComponents()).isNull();
    }

    @Test
    void aValueThatIsNotAnArrayOfIdsFailsTheReadLoudlyInsteadOfBeingTakenAsUnknown() {
        JpaPublicationStore store = new JpaPublicationStore(repository);
        store.save(publication("pg-challenge-3", "pg-op-3", List.of("api")));
        entityManager.flush();
        jdbc.update("UPDATE practical_publications SET declared_components = '{\"api\": true}'::jsonb "
                + "WHERE challenge_id = 'pg-challenge-3'");
        entityManager.clear();

        assertThatThrownBy(() -> store.findLatest("pg-challenge-3")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void aChallengeKeepsOneRowPerRevisionAndAnswersTheNewestFirst() {
        JpaPublicationStore store = new JpaPublicationStore(repository);
        StoredPublication first = publication("pg-challenge-4", "pg-op-4a", List.of("api"));
        StoredPublication second = new StoredPublication("pg-op-4b", "5".repeat(64), first.snapshot(),
                Instant.parse("2026-11-21T00:00:00Z"), 2);
        store.save(first);
        store.save(second);
        entityManager.flush();
        entityManager.clear();

        assertThat(store.findLatest("pg-challenge-4").orElseThrow().revisionNumber()).isEqualTo(2);
        assertThat(store.findAll("pg-challenge-4")).extracting(StoredPublication::revisionNumber)
                .containsExactly(1, 2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM practical_publications "
                + "WHERE challenge_id = 'pg-challenge-4'", Integer.class)).isEqualTo(2);
    }

    @Test
    void aRevisionNumberIsStoredOncePerChallenge() {
        JpaPublicationStore store = new JpaPublicationStore(repository);
        store.save(publication("pg-challenge-5", "pg-op-5a", List.of("api")));
        entityManager.flush();

        assertThatThrownBy(() -> store.save(publication("pg-challenge-5", "pg-op-5b", List.of("api"))))
                .isInstanceOf(PublicationStore.DuplicatePublicationException.class);
    }
}
