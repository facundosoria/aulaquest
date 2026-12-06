package ar.edu.utn.frc.tup.p4.repositories;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proves that the V13 provenance collapse does not silently rewrite history. */
@Testcontainers(disabledWithoutDocker = true)
class AuctionProvenanceMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void migration_should_abortOnDivergence_then_preserveMatchingHistory() {
        Flyway throughV12 = flyway("12");
        throughV12.migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        UUID matchingId = insertAuction(jdbc, 7L, 7L);
        UUID divergentId = insertAuction(jdbc, 8L, 9L);

        Flyway throughV13 = flyway("13");
        assertThatThrownBy(throughV13::migrate)
                .hasStackTraceContaining("Auction source-offer provenance columns diverge");
        assertThat(jdbc.queryForObject("select item_source_offer_id from auctions where id = ?",
                Long.class, divergentId)).isEqualTo(9L);

        jdbc.update("update auctions set item_source_offer_id = 8 where id = ?", divergentId);
        throughV13.migrate();
        assertThat(jdbc.queryForObject("select source_offer_id from auctions where id = ?",
                Long.class, matchingId)).isEqualTo(7L);
        assertThat(jdbc.queryForObject("select source_offer_id from auctions where id = ?",
                Long.class, divergentId)).isEqualTo(8L);
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'auctions' and column_name = 'item_source_offer_id'
                """, Integer.class)).isZero();
    }

    private static Flyway flyway(String version) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version)).load();
    }

    private static UUID insertAuction(JdbcTemplate jdbc, Long sourceId, Long itemSourceId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into auctions (id, course_id, created_by, source_offer_id,
                    item_source_offer_id, snapshot_frozen, mode, status, created_at, updated_at)
                values (?, 'cohort-a', 'professor-a', ?, ?, false, 'VISIBLE', 'DRAFT', now(), now())
                """, id, sourceId, itemSourceId);
        return id;
    }
}
