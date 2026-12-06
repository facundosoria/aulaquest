package ar.edu.utn.frc.tup.p4.repositories;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the auction contract on Flyway migrations with Hibernate validation only. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Auction persistence on the production Flyway schema")
class AuctionMigrationPostgresTest extends AuctionRepositoryTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Selects the production schema mechanism on an isolated PostgreSQL database.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    void migration_should_createTypedSnapshot_and_openAuctionIndex() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14",
                        "15", "16", "17", "18", "19", "21", "22", "23", "26", "27", "28", "29", "30",
                        "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47",
                        "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions'
                  and column_name = 'item_source_offer_id'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions'
                  and column_name = 'source_offer_id'
                """, String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("""
                select data_type from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'id'
                """, String.class)).isEqualTo("uuid");
        assertThat(jdbc.queryForObject("""
                select numeric_precision from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'item_multiplier'
                """, Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("""
                select numeric_scale from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'item_multiplier'
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'item_charges'
                """, String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("""
                select data_type || ':' || is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'duration_minutes'
                """, String.class)).isEqualTo("integer:YES");
        assertThat(jdbc.queryForObject("""
                select is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'mode'
                """, String.class)).isEqualTo("NO");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auctions'
                  and indexname = 'idx_auction_course_status_end'
                """, String.class)).contains("(organization_id, course_id, status, ends_at, id)");
    }

    @Test
    void migration_should_addLosingBidsPay_asNotNullFalseByDefault() {
        assertThat(jdbc.queryForObject("""
                select data_type || ':' || is_nullable || ':' || column_default from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'losing_bids_pay'
                """, String.class)).isEqualTo("boolean:NO:false");
    }

    @Test
    void migration_should_addNullableClosingMoment_withTheTimestampPrecision() {
        assertThat(jdbc.queryForObject("""
                select data_type || ':' || is_nullable || ':' || datetime_precision from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions' and column_name = 'closed_at'
                """, String.class)).isEqualTo("timestamp without time zone:YES:6");
    }

    @Test
    void migration_should_serveTheGlobalExpirySweep_withThePartialOpenIndex() {
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auctions' and indexname = 'idx_auction_open_end'
                """, String.class)).contains("(ends_at, id)").contains("WHERE ((status)::text = 'OPEN'::text)");
        // A small table is always scanned sequentially; disabling that path shows the index the planner can use.
        String plan = jdbc.execute((ConnectionCallback<String>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("set enable_seqscan = off");
                StringBuilder lines = new StringBuilder();
                try (ResultSet rows = statement.executeQuery("""
                        explain select * from auctions
                        where status = 'OPEN' and ends_at <= timestamp '2026-10-21 12:00:00'
                        order by ends_at, id limit 50
                        """)) {
                    while (rows.next()) {
                        lines.append(rows.getString(1)).append('\n');
                    }
                }
                statement.execute("reset enable_seqscan");
                return lines.toString();
            }
        });
        assertThat(plan).contains("idx_auction_open_end").doesNotContain("Sort");
    }
}
