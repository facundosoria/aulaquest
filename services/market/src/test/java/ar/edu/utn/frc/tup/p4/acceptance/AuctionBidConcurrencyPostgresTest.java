package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** PostgreSQL proof that the pending partial unique index closes request races. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-8395 pending bid concurrency on PostgreSQL")
class AuctionBidConcurrencyPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final String COURSE = "T8411_RACE";
    private static final UUID AUCTION_ID = UUID.fromString("124c5dc0-f33c-4f67-b4d2-79fd97bc5e79");

    // This test exercises pending admission only; asynchronous hold replies belong to saga tests.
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
                    starts_at, ends_at, duration_minutes, final_phase_minutes,
                    base_amount, min_increment, created_at, updated_at, version)
                values (?, ?, ?, 'professor-1', false, 'VISIBLE', 'OPEN',
                    timestamp '2026-10-21 11:00:00', timestamp '2026-10-21 13:00:00',
                    120, 5, 100.00, 10.00, timestamp '2026-10-21 11:00:00',
                    timestamp '2026-10-21 11:00:00', 0)
                """, AUCTION_ID, ORG, COURSE);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from auction_bid_revisions where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auction_bid_attempts where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auction_bids where auction_id = ?", AUCTION_ID);
        jdbc.update("delete from auctions where id = ?", AUCTION_ID);
    }

    @Test
    void sameStudentWithDifferentKeysProducesOnePendingAndOneConflict() throws Exception {
        List<Object> results = race("student-1", "key-a", "student-1", "key-b");

        assertThat(results).filteredOn(AuctionBidResponseDto.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(AuctionBidAttemptInProgressException.class::isInstance).hasSize(1);
        assertThat(countAttempts()).isEqualTo(1);
        assertThat(countBids()).isEqualTo(1);
    }

    @Test
    void differentStudentsCanCreateIndependentPendingAttempts() throws Exception {
        List<Object> results = race("student-1", "key-a", "student-2", "key-b");

        assertThat(results).allMatch(AuctionBidResponseDto.class::isInstance);
        assertThat(countAttempts()).isEqualTo(2);
        assertThat(countBids()).isEqualTo(2);
    }

    private List<Object> race(String firstStudent, String firstKey, String secondStudent, String secondKey)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Object> first = CompletableFuture.supplyAsync(
                () -> callAfter(start, firstStudent, firstKey));
        CompletableFuture<Object> second = CompletableFuture.supplyAsync(
                () -> callAfter(start, secondStudent, secondKey));
        start.countDown();
        return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
    }

    private Object callAfter(CountDownLatch start, String student, String key) {
        await(start);
        try {
            return service.register(ORG, COURSE, AUCTION_ID, student,
                    new AuctionBidRequestDto(new BigDecimal("100.00"), key));
        } catch (RuntimeException ex) {
            return ex;
        }
    }

    private long countAttempts() {
        return jdbc.queryForObject("select count(*) from auction_bid_attempts where auction_id = ?",
                Long.class, AUCTION_ID);
    }

    private long countBids() {
        return jdbc.queryForObject("select count(*) from auction_bids where auction_id = ?",
                Long.class, AUCTION_ID);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while starting the bid race", ex);
        }
    }
}
