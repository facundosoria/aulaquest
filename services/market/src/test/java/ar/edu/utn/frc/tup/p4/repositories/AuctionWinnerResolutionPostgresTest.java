package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the winner resolution contract on the V18 Flyway schema with Hibernate validation only. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Auction winner resolution on the production Flyway schema")
class AuctionWinnerResolutionPostgresTest extends AuctionWinnerResolutionRepositoryTest {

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

    @Test
    void migration_should_keyTheResolutionByAuction_and_referenceBidsOfTheSameAuction() {
        assertThat(constraint("auction_winner_resolutions_pkey")).isEqualTo("PRIMARY KEY (auction_id)");
        assertThat(constraint("fk_auction_winner_resolution_bid"))
                .isEqualTo("FOREIGN KEY (winning_bid_id, auction_id) REFERENCES auction_bids(id, auction_id)");
        assertThat(constraint("fk_auction_winner_resolution_auction"))
                .isEqualTo("FOREIGN KEY (auction_id, organization_id) REFERENCES auctions(id, organization_id)");
    }

    @Test
    void migration_should_rejectAWinner_when_itIsABidOfAnotherAuction() {
        AuctionEntity auction = draft();
        Long foreignBid = bid(draft(), "student-x");

        assertThatThrownBy(() -> insert(auction.getId(), foreignBid, String.valueOf(foreignBid), 1, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest(name = "{0} candidates with drawn value {1}")
    @CsvSource(value = {"2, NULL", "1, 0", "2, 2", "2, -1"}, nullValues = "NULL")
    void migration_should_requireADraw_exactlyWhenThereIsATie(int count, Integer drawn) {
        AuctionEntity auction = draft();
        Long winner = bid(auction, "student-a");

        assertThatThrownBy(() -> insert(auction.getId(), winner, String.valueOf(winner), count, drawn))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migration_should_rejectACandidate_when_itIsABidOfAnotherAuction() {
        AuctionEntity auction = draft();
        Long winner = bid(auction, "student-a");
        Long foreignBid = bid(draft(), "student-x");
        insert(auction.getId(), winner, String.valueOf(winner), 2, 0);
        candidate(auction.getId(), winner, 0);

        assertThat(constraint("auction_winner_candidates", "fk_auction_winner_candidate_bid"))
                .isEqualTo("FOREIGN KEY (bid_id, auction_id) REFERENCES auction_bids(id, auction_id)");
        assertThatThrownBy(() -> candidate(auction.getId(), foreignBid, 1))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void candidate(UUID auctionId, Long bidId, int position) {
        jdbc.update("insert into auction_winner_candidates (organization_id, auction_id, bid_id, position) values (?::uuid, ?, ?, ?)",
                ORG_A, auctionId, bidId, position);
    }

    private void insert(UUID auctionId, Long winner, String ignored, int count, Integer drawn) {
        jdbc.update("""
                insert into auction_winner_resolutions (organization_id, auction_id, winning_bid_id, top_amount,
                    candidate_count, rule, drawn_value, resolved_at)
                values (?::uuid, ?, ?, 10, ?, 'SERVER_DIE_DEC_014', ?, now())
                """, ORG_A, auctionId, winner, count, drawn);
    }

    private String constraint(String name) {
        return constraint("auction_winner_resolutions", name);
    }

    private String constraint(String table, String name) {
        return jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint
                where conrelid = ?::regclass and conname = ?
                """, String.class, table, name);
    }
}
