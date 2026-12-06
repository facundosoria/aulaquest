package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the settlement step contract on the V18 Flyway schema with Hibernate validation only. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Auction settlement steps on the production Flyway schema")
class AuctionSettlementStepPostgresTest extends AuctionSettlementStepRepositoryTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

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

    @ParameterizedTest
    @EnumSource(value = AuctionSettlementStepType.class, names = {"ITEM_CREDIT", "LEDGER_CONFIRM"})
    void save_should_rejectASecondWinnerStep_even_forAnotherBid(AuctionSettlementStepType type) {
        AuctionEntity auction = draft();
        repository().saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(), type,
                winner(auction, "student-a"), null, NOW));

        assertThatThrownBy(() -> repository().saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(), type,
                bid(auction, "student-b"), null, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectAStep_when_itsBidBelongsToAnotherAuction() {
        AuctionEntity auction = draft();
        Long foreignBid = bid(draft(), "student-x");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_settlement_steps (organization_id, auction_id, bid_id, step_type, status, attempts,
                    version, created_at, updated_at)
                values (?::uuid, ?, ?, 'LOSER_RELEASE', 'PENDING', 0, 0, now(), now())
                """, ORG_A, auction.getId(), foreignBid))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectAConfirmedStep_withoutItsConfirmationMoment() {
        AuctionEntity auction = draft();
        Long bid = winner(auction, "student-a");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_settlement_steps (organization_id, auction_id, bid_id, step_type, status, attempts,
                    version, created_at, updated_at)
                values (?::uuid, ?, ?, 'ITEM_CREDIT', 'CONFIRMED', 0, 0, now(), now())
                """, ORG_A, auction.getId(), bid))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest(name = "attempts={0}, answer present={1}")
    @CsvSource({"1, false", "0, true"})
    void migration_should_rejectAConfirmedStep_withoutAnAnswerOrAnAttempt(int attempts, boolean answered) {
        AuctionEntity auction = draft();
        Long bid = bid(auction, "student-a");

        assertThatThrownBy(() -> jdbc.update("""
                insert into auction_settlement_steps (organization_id, auction_id, bid_id, step_type, status, attempts,
                    answer_event_id, confirmed_at, version, created_at, updated_at)
                values (?::uuid, ?, ?, 'LOSER_RELEASE', 'CONFIRMED', ?, ?, now(), 0, now(), now())
                """, ORG_A, auction.getId(), bid, attempts, answered ? java.util.UUID.randomUUID() : null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_declareTheUniquenessAndPendingIndexes() {
        assertThat(index("uk_auction_settlement_step_winner"))
                .contains("UNIQUE INDEX").contains("(auction_id, step_type)")
                .contains("'LOSER_RELEASE'").contains("'LOSER_CHARGE'");
        assertThat(jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = 'auction_settlement_steps'::regclass and conname = 'uk_auction_settlement_step_bid'
                """, String.class)).isEqualTo("UNIQUE (auction_id, step_type, bid_id)");
        assertThat(jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = 'auction_settlement_steps'::regclass and conname = 'fk_auction_settlement_step_winner'
                """, String.class)).isEqualTo(
                "FOREIGN KEY (auction_id, winner_bid_ref) REFERENCES auction_winner_resolutions(auction_id, winning_bid_id)");
        assertThat(index("idx_auction_settlement_step_due")).contains("(next_attempt_at)")
                .contains("'CONFIRMED'");
        assertThat(index("idx_auction_settlement_step_pending_age")).contains("(step_type, created_at)")
                .contains("'CONFIRMED'");
    }

    @Test
    void migration_should_keepTheWinnerReference_onlyOnTheWinnerSteps() {
        assertThat(jdbc.queryForObject("""
                select pg_get_expr(d.adbin, d.adrelid) from pg_attrdef d
                join pg_attribute a on a.attrelid = d.adrelid and a.attnum = d.adnum
                where d.adrelid = 'auction_settlement_steps'::regclass and a.attname = 'winner_bid_ref'
                """, String.class)).contains("'LOSER_RELEASE'").contains("'LOSER_CHARGE'");
        assertThat(constraint("auction_settlement_steps", "chk_auction_settlement_step_type"))
                .contains("'ITEM_CREDIT'").contains("'LEDGER_CONFIRM'").contains("'LOSER_RELEASE'")
                .contains("'LOSER_CHARGE'");
        assertThat(constraint("auction_bids", "chk_auction_bid_status")).contains("'CHARGED'")
                .contains("'HOLD_REQUESTED'").contains("'WITHDRAWN'");
    }

    @Test
    void migration_should_acceptTwoChargesInOneAuction_withoutNamingTheWinner() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "student-w");
        Long first = bid(auction, "student-a");
        Long second = bid(auction, "student-b");

        for (Long loser : java.util.List.of(first, second)) {
            jdbc.update("""
                    insert into auction_settlement_steps (organization_id, auction_id, bid_id, step_type, status,
                        attempts, version, created_at, updated_at)
                    values (?::uuid, ?, ?, 'LOSER_CHARGE', 'PENDING', 0, 0, now(), now())
                    """, ORG_A, auction.getId(), loser);
        }

        assertThat(jdbc.queryForList("""
                select winner_bid_ref from auction_settlement_steps where auction_id = ? and step_type = 'LOSER_CHARGE'
                """, auction.getId())).hasSize(2)
                .allSatisfy(row -> assertThat(row.get("winner_bid_ref")).isNull());
        assertThat(winner).isNotIn(first, second);
    }

    private String constraint(String table, String name) {
        return jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = ?::regclass and conname = ?
                """, String.class, table, name);
    }

    private String index(String name) {
        return jdbc.queryForObject("select indexdef from pg_indexes where indexname = ?", String.class, name);
    }
}
