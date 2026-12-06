package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.PostgresRejections.assertRejectedBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the auction bid contract on the Flyway schema with Hibernate validation only. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Auction bid persistence on the production Flyway schema")
class AuctionBidMigrationPostgresTest extends AuctionBidRepositoryTest {

    private static final UUID PRE_V15_ID = UUID.fromString("c0000000-0000-0000-0000-000000000001");

    private static final UUID OTHER = TestOrganizations.ORG_B;

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Last version that can still hold rows written before organizations: V31 adds
     * {@code organization_id NOT NULL} without a backfill, because volumes start empty.
     */
    private static final String LAST_VERSION_BEFORE_ORGANIZATIONS = "30";

    /** {@code winner_bid_id} and {@code status} of the pre-V15 auction, read at V30. */
    private static Map<String, Object> preV15AuctionBeforeOrganizations;

    /**
     * Migrates an isolated database to V14, writes an auction whose
     * {@code winner_bid_id} still holds a UUID, applies V15 to V30 and records
     * that row. The row is then removed, since V31 cannot run over it, and the
     * application applies the remaining migrations and validates the schema.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").target(MigrationVersion.fromVersion("14")).load().migrate();
        JdbcTemplate preOrganizations = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword()));
        preOrganizations.update("""
                insert into auctions (id, course_id, created_by, snapshot_frozen, mode, status,
                    winner_bid_id, created_at, updated_at, version)
                values (?, 'pg-pre-v15', 'prof-1', false, 'VISIBLE', 'DRAFT', ?, now(), now(), 0)
                """, PRE_V15_ID, UUID.randomUUID());
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(LAST_VERSION_BEFORE_ORGANIZATIONS)).load().migrate();
        preV15AuctionBeforeOrganizations = preOrganizations.queryForMap(
                "select winner_bid_id, status from auctions where id = ?", PRE_V15_ID);
        preOrganizations.update("delete from auctions where id = ?", PRE_V15_ID);
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    void migration_should_createBidTable_with_bigserialIdentity_and_constraints() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success and version = '15'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success and version = '19'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success and version = '23'", Integer.class))
                .isEqualTo(1);
        assertThat(column("auction_bids", "id")).isEqualTo("bigint:NO");
        assertThat(jdbc.queryForObject("""
                select column_default from information_schema.columns
                where table_schema = 'public' and table_name = 'auction_bids' and column_name = 'id'
                """, String.class)).startsWith("nextval(");
        assertThat(column("auction_bids", "auction_id")).isEqualTo("uuid:NO");
        assertThat(column("auction_bids", "course_id")).isEqualTo("character varying:NO");
        assertThat(column("auction_bids", "hold_id")).isEqualTo("character varying:YES");
        assertThat(jdbc.queryForObject("""
                select count(*) from pg_constraint where conname = 'uk_auction_bid_auction_student'
                """, Integer.class)).as("V41 replaced it with a partial unique index on the live rows").isZero();
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'uk_auction_bid_live_student'
                """, String.class)).startsWith("CREATE UNIQUE INDEX").contains("(auction_id, student_id)")
                .contains("WHERE (withdrawn_at IS NULL)");
        assertThat(column("auction_bids", "hold_order_id")).isEqualTo("uuid:NO");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'uk_auction_bid_hold_order_student'
                """, String.class)).startsWith("CREATE UNIQUE INDEX").contains("(hold_order_id, student_id)");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes where schemaname = 'public' and tablename = 'auction_bids'
                    and indexname = 'idx_auction_bid_auction_student'
                """, String.class)).startsWith("CREATE INDEX").contains("(auction_id, student_id)")
                .doesNotContain("WHERE");
        assertThat(constraint("auction_bids", "fk_auction_bid_auction"))
                .isEqualTo("FOREIGN KEY (auction_id, organization_id) REFERENCES auctions(id, organization_id)");
        assertThat(constraint("auction_bids", "chk_auction_bid_amount_positive")).contains("amount > ");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auction_bids' and indexname = 'idx_auction_bid_hold_id'
                """, String.class)).startsWith("CREATE UNIQUE INDEX").contains("(hold_id)");
    }

    @Test
    void migration_should_rejectASecondLiveBid_ofTheSameStudentInTheSameAuction() {
        UUID auctionId = auction("pg-two-live");
        insertBid(auctionId, "student-a", false);

        assertRejectedBy(jdbc, "uk_auction_bid_live_student", () -> insertBid(auctionId, "student-a", false));
    }

    @Test
    void migration_should_allowManyWithdrawnRowsAndOneLiveRow_ofTheSameStudent() {
        UUID auctionId = auction("pg-many-withdrawn");
        insertBid(auctionId, "student-a", true);
        insertBid(auctionId, "student-a", true);
        insertBid(auctionId, "student-a", false);

        assertThat(jdbc.queryForObject("select count(*) from auction_bids where auction_id = ?", Integer.class,
                auctionId)).isEqualTo(3);
        assertRejectedBy(jdbc, "uk_auction_bid_live_student", () -> insertBid(auctionId, "student-a", false));
        insertBid(auctionId, "student-b", false);
    }

    private void insertBid(UUID auctionId, String student, boolean withdrawn) {
        jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, version,
                    withdrawn_at, created_at, updated_at, hold_order_id)
                select organization_id, id, course_id, ?, 10, ?, 0, case when ? then now() end, now(), now(),
                    gen_random_uuid()
                from auctions where id = ?
                """, student, withdrawn ? "RELEASED" : "ACTIVE", withdrawn, auctionId);
    }

    @Test
    void migration_should_turnWinnerBidIdIntoBigintReferencingTheBid() {
        assertThat(column("auctions", "winner_bid_id")).isEqualTo("bigint:YES");
        assertThat(constraint("auctions", "fk_auction_winner_bid"))
                .isEqualTo("FOREIGN KEY (winner_bid_id, id) REFERENCES auction_bids(id, auction_id)");
    }

    @Test
    void migration_should_rejectWinnerBid_when_itBelongsToAnotherAuction() {
        UUID winnerAuction = auction("pg-winner");
        UUID otherAuction = auction("pg-other");
        Long otherBid = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    version, created_at, updated_at, hold_order_id)
                values ('%s', ?, 'pg-other', 'student-x', 10, 'ACTIVE', 0, now(), now(), ?) returning id
                """.formatted(TestOrganizations.ORG_A), Long.class, otherAuction, otherAuction);

        assertThatThrownBy(() -> jdbc.update("update auctions set winner_bid_id = ? where id = ?",
                otherBid, winnerAuction))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID auction(String courseId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    created_at, updated_at, version)
                values (?, '%s', ?, 'prof-1', false, 'VISIBLE', 'DRAFT', now(), now(), 0)
                """.formatted(TestOrganizations.ORG_A), id, courseId);
        return id;
    }

    @Test
    void migration_should_clearPreV15WinnerUuid_since_noBidExistedBefore() {
        assertThat(preV15AuctionBeforeOrganizations).containsEntry("winner_bid_id", null)
                .containsEntry("status", "DRAFT");
    }

    @Test
    void migration_should_createAttemptRevisionAndExclusionConstraints() {
        assertThat(column("auction_bid_attempts", "requested_total_amount")).isEqualTo("numeric:NO");
        assertThat(column("auction_bid_attempts", "bid_id")).isEqualTo("bigint:YES");
        assertThat(constraint("auction_bid_attempts", "uk_auction_bid_attempt_idempotency"))
                .isEqualTo("UNIQUE (auction_id, student_id, idempotency_key)");
        assertThat(constraint("auction_bid_revisions", "uk_auction_bid_revision_sequence"))
                .isEqualTo("UNIQUE (bid_id, revision_sequence)");
        assertThat(constraint("auction_bid_revisions", "uk_auction_bid_revision_attempt"))
                .isEqualTo("UNIQUE (originating_attempt_id)");
        assertThat(constraint("auction_bid_exclusions", "uk_auction_bid_exclusion_student"))
                .isEqualTo("UNIQUE (auction_id, student_id)");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auction_bid_attempts'
                    and indexname = 'uk_auction_bid_attempt_pending'
                """, String.class)).contains("UNIQUE").contains("(auction_id, student_id)")
                .contains("WHERE ((status)::text = 'PENDING'::text)");
    }

    @Test
    void migration_should_rejectSecondPendingAttempt_forSameAuctionAndStudent() {
        UUID auctionId = auction("pg-attempt");
        insertAttempt(auctionId, "student-a", "request-1", 10);

        assertThatThrownBy(() -> insertAttempt(auctionId, "student-a", "request-2", 20))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectNonPositiveAttemptAmount() {
        UUID auctionId = auction("pg-attempt-amount");

        assertThatThrownBy(() -> insertAttempt(auctionId, "student-a", "request-1", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectNonPositiveRevisionAmount() {
        UUID auctionId = auction("pg-amount");
        Long attemptId = insertAttempt(auctionId, "student-a", "request-1", 10);
        Long bidId = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    version, created_at, updated_at, hold_order_id)
                values ('%s', ?, 'pg-amount', 'student-a', 10, 'ACTIVE', 0, now(), now(), ?) returning id
                """.formatted(TestOrganizations.ORG_A), Long.class, auctionId, auctionId);

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_bid_revisions (organization_id, bid_id, auction_id, originating_attempt_id,
                    confirmed_total_amount, revision_sequence, confirmed_at)
                values (?::uuid, ?, ?, ?, 0, 1, now())
                """, TestOrganizations.ORG_A.toString(), bidId, auctionId, attemptId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_acceptWithdrawnBidStatus_and_rejectAnUnknownOne() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success and version = '22'", Integer.class))
                .isEqualTo(1);
        UUID auctionId = auction("pg-withdrawn-status");
        Long bidId = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, version,
                    created_at, updated_at, hold_order_id)
                select organization_id, id, 'pg-withdrawn-status', 'student-w', 10, 'WITHDRAWN', 0, now(), now(), id from auctions where id = ? returning id
                """, Long.class, auctionId);

        assertThat(jdbc.queryForObject("select status from auction_bids where id = ?", String.class, bidId))
                .isEqualTo("WITHDRAWN");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, version,
                    created_at, updated_at, hold_order_id)
                select organization_id, id, 'pg-withdrawn-status', 'student-x', 10, 'CANCELLED', 0, now(), now(), id
                from auctions where id = ?
                """, auctionId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_indexRevisionsByAuctionAndConfirmationTime_for_theFrozenBest() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success and version = '28'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auction_bid_revisions'
                    and indexname = 'idx_auction_bid_revision_auction_confirmed'
                """, String.class)).startsWith("CREATE INDEX").contains("(auction_id, confirmed_at)");
    }

    @Test
    void migration_should_addANullableWithdrawnAtColumn() {
        assertThat(column("auction_bids", "withdrawn_at")).isEqualTo("timestamp without time zone:YES");
        UUID auctionId = auction("pg-withdrawn-at");
        Long bidId = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, version,
                    withdrawn_at, created_at, updated_at, hold_order_id)
                select organization_id, id, 'pg-withdrawn-at', 'student-w', 10, 'WITHDRAWN', 0, now(), now(), now(), id from auctions where id = ? returning id
                """, Long.class, auctionId);

        assertThat(jdbc.queryForObject("select withdrawn_at from auction_bids where id = ?",
                java.sql.Timestamp.class, bidId)).isNotNull();
        assertThat(jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, version,
                    created_at, updated_at, hold_order_id)
                select organization_id, id, 'pg-withdrawn-at', 'student-y', 10, 'ACTIVE', 0, now(), now(), id from auctions where id = ? returning withdrawn_at
                """, java.sql.Timestamp.class, auctionId)).isNull();
    }

    @Test
    void migration_should_acceptWithdrawnExclusionReason_and_rejectAnUnknownOne() {
        UUID auctionId = auction("pg-withdrawn-exclusion");
        jdbc.update("""
                insert into auction_bid_exclusions (organization_id, auction_id, student_id, reason, excluded_at)
                select organization_id, id, 'student-w', 'WITHDRAWN', now() from auctions where id = ?
                """, auctionId);

        assertThat(jdbc.queryForObject("""
                select reason from auction_bid_exclusions where auction_id = ? and student_id = 'student-w'
                """, String.class, auctionId)).isEqualTo("WITHDRAWN");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_bid_exclusions (organization_id, auction_id, student_id, reason, excluded_at)
                select organization_id, id, 'student-x', 'BANNED', now() from auctions where id = ?
                """, auctionId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private Long insertAttempt(UUID auctionId, String studentId, String key, int amount) {
        return insertAttempt(TestOrganizations.ORG_A, auctionId, studentId, key, amount);
    }

    private Long insertAttempt(UUID organizationId, UUID auctionId, String studentId, String key, int amount) {
        return jdbc.queryForObject("""
                insert into auction_bid_attempts (organization_id, auction_id, student_id,
                    requested_total_amount, idempotency_key, request_fingerprint, status, version, created_at,
                    updated_at)
                values (?, ?, ?, ?, ?, ?, 'PENDING', 0, now(), now()) returning id
                """, Long.class, organizationId, auctionId, studentId, amount, key, "a".repeat(64));
    }

    private UUID auctionOf(UUID organizationId, String courseId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into auctions (id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    created_at, updated_at, version)
                values (?, ?, ?, 'prof-1', false, 'VISIBLE', 'DRAFT', now(), now(), 0)
                """, id, organizationId, courseId);
        return id;
    }

    @Test
    void migration_should_scopeTheBidTablesByOrganization() {
        for (String table : new String[] {"auction_bid_attempts", "auction_bid_revisions", "auction_bid_exclusions"}) {
            assertThat(jdbc.queryForObject("""
                    select data_type || ':' || is_nullable || ':' || coalesce(column_default, 'none')
                    from information_schema.columns
                    where table_schema = 'public' and table_name = ? and column_name = 'organization_id'
                    """, String.class, table)).as(table).isEqualTo("uuid:NO:none");
        }
        assertThat(constraint("auction_bid_attempts", "fk_auction_bid_attempt_auction"))
                .isEqualTo("FOREIGN KEY (auction_id, organization_id) REFERENCES auctions(id, organization_id)");
        assertThat(constraint("auction_bid_attempts", "uk_auction_bid_attempt_id_organization"))
                .isEqualTo("UNIQUE (id, organization_id)");
        assertThat(constraint("auction_bid_revisions", "fk_auction_bid_revision_auction"))
                .isEqualTo("FOREIGN KEY (auction_id, organization_id) REFERENCES auctions(id, organization_id)");
        assertThat(constraint("auction_bid_revisions", "fk_auction_bid_revision_attempt")).isEqualTo(
                "FOREIGN KEY (originating_attempt_id, organization_id) "
                        + "REFERENCES auction_bid_attempts(id, organization_id)");
        assertThat(constraint("auction_bid_exclusions", "fk_auction_bid_exclusion_auction"))
                .isEqualTo("FOREIGN KEY (auction_id, organization_id) REFERENCES auctions(id, organization_id)");
    }

    @Test
    void migration_should_rejectAttempt_ofAnotherOrganizationThanItsAuction() {
        UUID auctionId = auction("pg-foreign-attempt");

        assertThatThrownBy(() -> insertAttempt(OTHER, auctionId, "student-a", "request-1", 10))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectExclusion_ofAnotherOrganizationThanItsAuction() {
        UUID auctionId = auction("pg-foreign-exclusion");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_bid_exclusions (organization_id, auction_id, student_id, reason, excluded_at)
                values (?, ?, 'student-a', 'UNENROLLED', now())
                """, OTHER, auctionId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectRevision_ofAnotherOrganizationThanItsAttemptAndAuction() {
        UUID auctionId = auction("pg-foreign-revision");
        Long attemptId = insertAttempt(auctionId, "student-a", "request-1", 10);
        Long bidId = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    version, created_at, updated_at, hold_order_id)
                values (?, ?, 'pg-foreign-revision', 'student-a', 10, 'ACTIVE', 0, now(), now(), ?) returning id
                """, Long.class, TestOrganizations.ORG_A, auctionId, auctionId);

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_bid_revisions (organization_id, bid_id, auction_id, originating_attempt_id,
                    confirmed_total_amount, revision_sequence, confirmed_at)
                values (?, ?, ?, ?, 10, 1, now())
                """, OTHER, bidId, auctionId, attemptId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_acceptRevision_ofTheOrganizationOfItsAttemptAndAuction() {
        UUID auctionId = auction("pg-own-revision");
        Long attemptId = insertAttempt(auctionId, "student-a", "request-1", 10);
        Long bidId = jdbc.queryForObject("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status,
                    version, created_at, updated_at, hold_order_id)
                values (?, ?, 'pg-own-revision', 'student-a', 10, 'ACTIVE', 0, now(), now(), ?) returning id
                """, Long.class, TestOrganizations.ORG_A, auctionId, auctionId);

        assertThat(jdbc.update("""
                insert into auction_bid_revisions (organization_id, bid_id, auction_id, originating_attempt_id,
                    confirmed_total_amount, revision_sequence, confirmed_at)
                values (?, ?, ?, ?, 10, 1, now())
                """, TestOrganizations.ORG_A, bidId, auctionId, attemptId)).isEqualTo(1);
    }

    @Test
    void migration_should_keepTheSameIdempotencyKey_independentInTwoOrganizations() {
        UUID ofA = auctionOf(TestOrganizations.ORG_A, "pg-shared-key");
        UUID ofB = auctionOf(OTHER, "pg-shared-key");

        Long first = insertAttempt(TestOrganizations.ORG_A, ofA, "student-a", "same-key", 10);
        Long second = insertAttempt(OTHER, ofB, "student-a", "same-key", 10);

        assertThat(first).isNotEqualTo(second);
        assertThat(jdbc.queryForObject(
                "select count(*) from auction_bid_attempts where idempotency_key = 'same-key' and student_id = "
                        + "'student-a' and auction_id in (?, ?)", Integer.class, ofA, ofB)).isEqualTo(2);
    }

    private String column(String table, String column) {
        return jdbc.queryForObject("""
                select data_type || ':' || is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = ? and column_name = ?
                """, String.class, table, column);
    }

    private String constraint(String table, String name) {
        return jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = ?::regclass and conname = ?
                """, String.class, table, name);
    }
}
