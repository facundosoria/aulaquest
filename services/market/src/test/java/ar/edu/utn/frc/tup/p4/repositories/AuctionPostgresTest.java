package ar.edu.utn.frc.tup.p4.repositories;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the entire auction persistence contract on real PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@DisplayName("Auction schema, snapshots and optimistic locking on PostgreSQL")
class AuctionPostgresTest extends AuctionRepositoryTest {

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void schema_should_useTypedColumns_and_openAuctionIndex() {
        assertThat(jdbc.queryForObject("""
                select data_type from information_schema.columns
                where table_name = 'auctions' and column_name = 'id'
                """, String.class)).isEqualTo("uuid");
        assertThat(jdbc.queryForObject("""
                select data_type from information_schema.columns
                where table_name = 'auctions' and column_name = 'item_multiplier'
                """, String.class)).isEqualTo("numeric");
        assertThat(jdbc.queryForObject("""
                select is_nullable from information_schema.columns
                where table_name = 'auctions' and column_name = 'item_charges'
                """, String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where tablename = 'auctions' and indexname = 'idx_auction_course_status_end'
                """, String.class)).contains("(organization_id, course_id, status, ends_at, id)");
    }
}
