package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * PostgreSQL proof of the races of a re-bid after a withdrawal: the partial unique index on the live row and the row
 * lock of the live bid keep one live row per student, and a withdrawal never succeeds next to an increase in flight.
 * H2 cannot run them: it has neither the partial index nor the same lock semantics.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Re-bid after a withdrawal: races on PostgreSQL")
class AuctionRebidRacePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final String COURSE = "REBID_RACE";
    private static final String STUDENT = "student-race";
    private static final UUID AUCTION_ID = UUID.fromString("5b7c3f0e-6d2a-4f3b-9a41-0c8d7e6f5a12");

    // Only the admission is exercised: Accounting never answers.
    @MockitoBean private BankHoldClient bankHoldClient;
    @MockitoBean private PurchaseValidationService validation;
    @MockitoBean private Clock clock;

    @Autowired private AuctionBidService service;
    @Autowired private JdbcTemplate jdbc;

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

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(Instant.parse("2026-10-21T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        jdbc.update("""
                insert into auctions (
                    id, organization_id, course_id, created_by, snapshot_frozen, mode, status,
                    starts_at, ends_at, duration_minutes, base_amount, allow_rebid_after_withdrawal,
                    created_at, updated_at, version)
                values (?, ?, ?, 'professor-1', false, 'BLIND', 'OPEN',
                    timestamp '2026-10-21 11:00:00', timestamp '2026-10-21 13:00:00',
                    120, 100.00, true, timestamp '2026-10-21 11:00:00', timestamp '2026-10-21 11:00:00', 0)
                """, AUCTION_ID, ORG, COURSE);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from auction_bid_revisions where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auction_bid_attempts where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auction_bid_exclusions where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auction_bids where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auctions where id = ?", AUCTION_ID);
    }

    @Test
    @DisplayName("two re-bids of the same student at once: one new live row, the other one is in progress")
    void twoReBids_createOneLiveRow_andOneConflict() throws Exception {
        insertBid("RELEASED", "hold-old", true, AUCTION_ID);

        List<Object> results = race(() -> bid("key-a", "120.00"), () -> bid("key-b", "130.00"));

        assertThat(results).filteredOn(AuctionBidResponseDto.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(AuctionBidAttemptInProgressException.class::isInstance).hasSize(1);
        assertThat(count("select count(*) from auction_bids where auction_id = ?")).isEqualTo(2);
        assertThat(count("select count(*) from auction_bids where auction_id = ? and withdrawn_at is null"))
                .isEqualTo(1);
        assertThat(count("select count(*) from auction_bid_attempts where auction_id = ? and status = 'PENDING'"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a withdrawal and an increase of the live bid at once: exactly one of them wins")
    void withdrawalAndIncrease_neverBothSucceed() throws Exception {
        insertBid("ACTIVE", "hold-live", false, UUID.randomUUID());

        List<Object> results = race(() -> service.withdraw(ORG, COURSE, AUCTION_ID, STUDENT),
                () -> bid("key-up", "150.00"));

        assertThat(results).filteredOn(r -> r instanceof AuctionBidWithdrawalResponseDto
                || r instanceof AuctionBidResponseDto).hasSize(1);
        assertThat(results).filteredOn(AuctionBidAttemptInProgressException.class::isInstance).hasSize(1);
        boolean withdrawn = results.stream().anyMatch(AuctionBidWithdrawalResponseDto.class::isInstance);
        assertThat(count("select count(*) from auction_bids where auction_id = ? and withdrawn_at is not null"))
                .isEqualTo(withdrawn ? 1 : 0);
        assertThat(count("select count(*) from auction_bid_attempts where auction_id = ? and status = 'PENDING'"))
                .as("an increase in flight and a withdrawal never coexist")
                .isEqualTo(withdrawn ? 0 : 1);
    }

    private Object bid(String key, String amount) {
        return service.register(ORG, COURSE, AUCTION_ID, STUDENT, new AuctionBidRequestDto(new BigDecimal(amount), key));
    }

    private void insertBid(String status, String holdId, boolean withdrawn, UUID holdOrderId) {
        jdbc.update("""
                insert into auction_bids (organization_id, auction_id, course_id, student_id, amount, status, hold_id,
                    withdrawn_at, version, created_at, updated_at, hold_order_id)
                values (?, ?, ?, ?, 110.00, ?, ?, case when ? then timestamp '2026-10-21 11:30:00' end, 0,
                    timestamp '2026-10-21 11:10:00', timestamp '2026-10-21 11:10:00', ?)
                """, ORG, AUCTION_ID, COURSE, STUDENT, status, holdId, withdrawn, holdOrderId);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class, AUCTION_ID);
    }

    private List<Object> race(Callable<Object> first, Callable<Object> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Object> one = CompletableFuture.supplyAsync(() -> callAfter(start, first));
        CompletableFuture<Object> two = CompletableFuture.supplyAsync(() -> callAfter(start, second));
        start.countDown();
        return List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
    }

    private static Object callAfter(CountDownLatch start, Callable<Object> call) {
        try {
            start.await(10, TimeUnit.SECONDS);
            return call.call();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while starting the race", ex);
        } catch (Exception ex) {
            return ex;
        }
    }
}
