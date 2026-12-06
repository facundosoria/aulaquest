package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionDrawRandomSource;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * US #8397 Task #12132 CA4 on PostgreSQL 16: two evaluations that both drew a
 * different face store a single resolution and both return it; a retry with
 * another face keeps the stored winner.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Auction winner resolution races on PostgreSQL")
class AuctionWinnerResolutionRacePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final BigDecimal TOP = new BigDecimal("300.00");

    @MockitoBean private AuctionDrawRandomSource random;

    @Autowired private AuctionWinnerResolver resolver;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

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
    @DisplayName("Two concurrent evaluations drawing different faces store one resolution and agree on it")
    void concurrentEvaluations_should_storeOneResolution_and_returnTheSameWinner() throws Exception {
        AuctionEntity auction = auction();
        List<AuctionBidCandidate> tied = List.of(candidate(auction, "student-a"), candidate(auction, "student-b"));
        CyclicBarrier bothDrew = new CyclicBarrier(2);
        AtomicInteger faces = new AtomicInteger();
        when(random.nextInt(anyInt())).thenAnswer(invocation -> {
            int face = faces.getAndIncrement();
            bothDrew.await(10, TimeUnit.SECONDS);
            return face;
        });

        CompletableFuture<AuctionWinnerResolutionEntity> first =
                CompletableFuture.supplyAsync(() -> resolver.resolve(ORG_A, auction.getId(), tied));
        CompletableFuture<AuctionWinnerResolutionEntity> second =
                CompletableFuture.supplyAsync(() -> resolver.resolve(ORG_A, auction.getId(), tied));
        AuctionWinnerResolutionEntity one = first.get(30, TimeUnit.SECONDS);
        AuctionWinnerResolutionEntity other = second.get(30, TimeUnit.SECONDS);

        assertThat(one.getWinningBidId()).isEqualTo(other.getWinningBidId());
        assertThat(one.getDrawnValue()).isEqualTo(other.getDrawnValue());
        assertThat(jdbc.queryForObject("select count(*) from auction_winner_resolutions where auction_id = ?",
                Integer.class, auction.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select winning_bid_id from auction_winner_resolutions where auction_id = ?",
                Long.class, auction.getId())).isEqualTo(one.getWinningBidId());
    }

    @Test
    @DisplayName("Inserting the same (auction, winning bid) again is ignored without error and writes no candidate")
    void insertIfAbsent_should_ignoreTheInsert_when_theCompositeKeyAlreadyExists() {
        AuctionEntity auction = auction();
        Long winner = candidate(auction, "student-a").bidId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        boolean first = tx.execute(status -> resolutions.insertIfAbsent(direct(auction, winner)));
        boolean again = tx.execute(status -> resolutions.insertIfAbsent(direct(auction, winner)));

        assertThat(first).isTrue();
        assertThat(again).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from auction_winner_resolutions where auction_id = ?",
                Integer.class, auction.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from auction_winner_candidates where auction_id = ?",
                Integer.class, auction.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("Concurrent inserts of the same (auction, winning bid) collide on both unique keys and none fails")
    void insertIfAbsent_should_neverFail_when_twoTransactionsCollideOnTheCompositeKey() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int round = 0; round < 10; round++) {
            AuctionEntity auction = auction();
            Long winner = candidate(auction, "student-" + round).bidId();
            CyclicBarrier together = new CyclicBarrier(2);

            CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> tx.execute(status -> {
                await(together);
                return resolutions.insertIfAbsent(direct(auction, winner));
            }));
            CompletableFuture<Boolean> second = CompletableFuture.supplyAsync(() -> tx.execute(status -> {
                await(together);
                return resolutions.insertIfAbsent(direct(auction, winner));
            }));

            // get() rethrows any DataIntegrityViolationException a missing/narrow ON CONFLICT would raise.
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("select count(*) from auction_winner_resolutions where auction_id = ?",
                    Integer.class, auction.getId())).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("A retried evaluation never draws again nor changes the stored winner")
    void retriedEvaluation_should_keepTheStoredWinner() {
        AuctionEntity auction = auction();
        List<AuctionBidCandidate> tied = List.of(candidate(auction, "student-a"), candidate(auction, "student-b"));
        when(random.nextInt(anyInt())).thenReturn(1, 0);

        AuctionWinnerResolutionEntity stored = resolver.resolve(ORG_A, auction.getId(), tied);
        AuctionWinnerResolutionEntity retried = resolver.resolve(ORG_A, auction.getId(), tied);

        assertThat(stored.getWinningBidId()).isEqualTo(tied.get(1).bidId());
        assertThat(retried.getWinningBidId()).isEqualTo(stored.getWinningBidId());
        assertThat(retried.getDrawnValue()).isEqualTo(1);
        assertThat(resolver.find(ORG_A, auction.getId())).map(AuctionWinnerResolutionEntity::getResolvedAt)
                .contains(stored.getResolvedAt());
    }

    @Test
    @DisplayName("Resolving inside a transaction that locked the auction and a bid FOR UPDATE does not stall")
    void resolve_should_complete_when_theCallerHoldsRowLocksOnTheAuctionAndItsBids() {
        AuctionEntity auction = auction();
        List<AuctionBidCandidate> tied = List.of(candidate(auction, "student-a"), candidate(auction, "student-b"));
        when(random.nextInt(anyInt())).thenReturn(1);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        AuctionWinnerResolutionEntity resolved = assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> tx.execute(status -> {
                    jdbc.execute("set local lock_timeout = '5s'");
                    jdbc.queryForList("select id from auctions where id = ? for update", auction.getId());
                    jdbc.queryForList("select id from auction_bids where id = ? for update", tied.get(1).bidId());
                    return resolver.resolve(ORG_A, auction.getId(), tied);
                }));

        assertThat(resolved.getWinningBidId()).isEqualTo(tied.get(1).bidId());
        assertThat(resolver.find(ORG_A, auction.getId())).map(AuctionWinnerResolutionEntity::getCandidateBidIds)
                .contains(List.of(tied.get(0).bidId(), tied.get(1).bidId()));
    }

    @Test
    @DisplayName("A failure later in the caller's transaction rolls the resolution back with it")
    void resolve_should_joinTheCallerTransaction() {
        AuctionEntity auction = auction();
        List<AuctionBidCandidate> single = List.of(candidate(auction, "student-a"));
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            resolver.resolve(ORG_A, auction.getId(), single);
            throw new IllegalStateException("caller fails after resolving");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(resolver.find(ORG_A, auction.getId())).isEmpty();
    }

    @Test
    @DisplayName("A tie including a bid of another auction is rejected even when that bid would lose")
    void foreignCandidate_should_beRejected_even_when_itWouldLoseTheDraw() {
        AuctionEntity auction = auction();
        AuctionBidCandidate own = candidate(auction, "student-a");
        AuctionBidCandidate foreign = candidate(auction(), "student-b");
        when(random.nextInt(anyInt())).thenReturn(0);

        assertThatThrownBy(() -> resolver.resolve(ORG_A, auction.getId(), List.of(own, foreign)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("select count(*) from auction_winner_resolutions where auction_id = ?",
                Integer.class, auction.getId())).isZero();
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static AuctionWinnerResolutionEntity direct(AuctionEntity auction, Long winner) {
        return AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), winner, TOP, LocalDateTime.now());
    }

    private AuctionBidCandidate candidate(AuctionEntity auction, String studentId) {
        AuctionBidEntity bid = bids.saveAndFlush(AuctionBidEntity.place(auction, studentId, TOP));
        return new AuctionBidCandidate(bid.getId(), bid.getAmount());
    }

    private AuctionEntity auction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId("T12132_RACE");
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        return auctions.saveAndFlush(auction);
    }
}
