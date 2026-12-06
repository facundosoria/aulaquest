package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.PostgresRejections.assertRejectedBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V40 and V41 applied over data written at V39: the auctions keep the withdrawal exclusion (the new flag is
 * false), every existing bid keeps the auction id as the {@code order_id} of its hold, an already withdrawn row is
 * history next to a later live one, and only the live row of a student stays unique.
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DataJpaTest
@DisplayName("Re-bid migration (V40, V41) over data that already exists at V39")
class AuctionRebidMigrationPostgresTest {

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final UUID FIRST_AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000040");
    private static final UUID SECOND_AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000041");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Migrates an isolated database to V39, writes two auctions and four bids (one of them withdrawn, two of the
     * same student in different auctions), then lets the application apply V40 and V41 and validate the schema.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target(MigrationVersion.fromVersion("39")).load().migrate();
        JdbcTemplate before = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword()));
        for (UUID auction : List.of(FIRST_AUCTION, SECOND_AUCTION)) {
            before.update("""
                    insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                        created_at, updated_at, version)
                    values (?, ?, 'pg-rebid-migration', 'prof-1', false, 'BLIND', 'DRAFT', now(), now(), 0)
                    """, auction, ORG);
        }
        insertBefore(before, FIRST_AUCTION, "student-a", "ACTIVE", "hold-a1", false);
        insertBefore(before, FIRST_AUCTION, "student-b", "WITHDRAWN", "hold-b1", true);
        insertBefore(before, SECOND_AUCTION, "student-a", "RELEASED", "hold-a2", false);
        insertBefore(before, SECOND_AUCTION, "student-c", "ACTIVE", null, false);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    private static void insertBefore(JdbcTemplate before, UUID auction, String student, String status, String holdId,
                                     boolean withdrawn) {
        before.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    hold_id, withdrawn_at, version, created_at, updated_at)
                values (?, ?, 'pg-rebid-migration', ?, 10, ?, ?, case when ? then now() end, 0, now(), now())
                """, ORG, auction, student, status, holdId, withdrawn);
    }

    @Test
    @DisplayName("every existing auction keeps excluding a withdrawn bidder: the flag is false and NOT NULL")
    void migration_should_addTheFlag_asNotNullFalse_toExistingAuctions() {
        assertThat(jdbc.queryForObject("""
                select data_type || ':' || is_nullable || ':' || column_default from information_schema.columns
                where table_schema = 'public' and table_name = 'auctions'
                    and column_name = 'allow_rebid_after_withdrawal'
                """, String.class)).isEqualTo("boolean:NO:false");
        assertThat(jdbc.queryForList("""
                select allow_rebid_after_withdrawal from auctions where id in (?, ?)
                """, Boolean.class, FIRST_AUCTION, SECOND_AUCTION)).containsExactly(false, false);
    }

    @Test
    @DisplayName("every existing bid, withdrawn or not, backfills hold_order_id with its auction id")
    void migration_should_backfillHoldOrderId_withTheAuctionId() {
        assertThat(jdbc.queryForObject("""
                select data_type || ':' || is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = 'auction_bids' and column_name = 'hold_order_id'
                """, String.class)).isEqualTo("uuid:NO");
        assertThat(jdbc.queryForObject("select count(*) from auction_bids where auction_id in (?, ?)", Integer.class,
                FIRST_AUCTION, SECOND_AUCTION)).isEqualTo(4);
        assertThat(jdbc.queryForObject("""
                select count(*) from auction_bids
                where auction_id in (?, ?) and hold_order_id = auction_id
                """, Integer.class, FIRST_AUCTION, SECOND_AUCTION)).isEqualTo(4);
    }

    @Test
    @DisplayName("the old unique constraint is gone and the live row is unique through a partial index")
    void migration_should_swapTheUniqueConstraintForAPartialIndexOnTheLiveRows() {
        assertThat(jdbc.queryForObject("""
                select count(*) from pg_constraint where conname = 'uk_auction_bid_auction_student'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'uk_auction_bid_live_student'
                """, String.class)).startsWith("CREATE UNIQUE INDEX").contains("(auction_id, student_id)")
                .contains("WHERE (withdrawn_at IS NULL)");
    }

    @Test
    @DisplayName("hold_order_id is unique per student (findByHoldOrderIdAndStudentId relies on it) and shared across "
            + "students, and a plain index covers the (auction_id, student_id) lookup of withdrawn rows")
    void migration_should_makeHoldOrderIdUniquePerStudent_andKeepTheLatestBidLookupIndexed() {
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'uk_auction_bid_hold_order_student'
                """, String.class)).startsWith("CREATE UNIQUE INDEX").contains("(hold_order_id, student_id)");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'idx_auction_bid_auction_student'
                """, String.class)).startsWith("CREATE INDEX").contains("(auction_id, student_id)")
                .doesNotContain("WHERE");
        assertRejectedBy(jdbc, "uk_auction_bid_hold_order_student", () -> jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    withdrawn_at, version, created_at, updated_at, hold_order_id)
                select organization_id, id, course_id, 'student-b', 10, 'RELEASED', now(), 0, now(), now(), id
                from auctions where id = ?
                """, FIRST_AUCTION));
        assertThat(jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    version, created_at, updated_at, hold_order_id)
                select organization_id, id, course_id, 'student-new', 10, 'ACTIVE', 0, now(), now(), id
                from auctions where id = ?
                """, FIRST_AUCTION)).as("another student may share the first-entry order id").isEqualTo(1);
    }

    @Test
    @DisplayName("a student who already withdrew a bid may have a later live row; two live rows are rejected")
    void migration_should_allowTwoWithdrawnRowsAndOneLiveRow_butNeverTwoLiveRows() {
        insertAfter(FIRST_AUCTION, "student-b", true);
        insertAfter(FIRST_AUCTION, "student-b", false);

        assertThat(jdbc.queryForObject("""
                select count(*) from auction_bids where auction_id = ? and student_id = 'student-b'
                """, Integer.class, FIRST_AUCTION)).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
                select count(*) from auction_bids
                where auction_id = ? and student_id = 'student-b' and withdrawn_at is not null
                """, Integer.class, FIRST_AUCTION)).isEqualTo(2);
        assertRejectedBy(jdbc, "uk_auction_bid_live_student", () -> insertAfter(FIRST_AUCTION, "student-b", false));
        assertRejectedBy(jdbc, "uk_auction_bid_live_student", () -> insertAfter(FIRST_AUCTION, "student-a", false));
    }

    private void insertAfter(UUID auction, String student, boolean withdrawn) {
        jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    withdrawn_at, version, created_at, updated_at, hold_order_id)
                select organization_id, id, course_id, ?, 10, ?, case when ? then now() end, 0, now(), now(),
                    gen_random_uuid()
                from auctions where id = ?
                """, student, withdrawn ? "RELEASED" : "ACTIVE", withdrawn, auction);
    }
}
