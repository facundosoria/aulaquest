package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertCoursesUnavailable;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertMarketDisabled;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.outboxEventsSince;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.send;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * US-8395 / Task-8411 end to end: {@code POST /courses/{courseId}/auctions/{auctionId}/bids} through the real
 * Gateway identity filter, security, guards and persistence. An admitted request answers {@code 202} with a
 * PENDING attempt while creating the {@code AUCTION_BID} hold command; the bid becomes ACTIVE only after
 * Accounting confirms the hold. Every rejection keeps the existing error contract.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-8395 T8411: registrar una oferta pendiente de punta a punta")
class AuctionBidAcceptanceTest {

    private static final String COURSE_ID = "COURSE_T8411_BIDS";
    private static final String STUDENT_A = TestUsers.id("usr-student-t8411-a");
    private static final String STUDENT_B = TestUsers.id("usr-student-t8411-b");
    private static final String URI = "/api/market/courses/%s/auctions/%s/bids";
    private static final BigDecimal BASE = new BigDecimal("100.00");

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    /**
     * The hold release observations are written with a PostgreSQL idempotent
     * insert that the H2 test schema cannot run, as the repository documents.
     * This scenario asserts the auction outcome of a release, not the
     * bookkeeping of the answer, so the observation is not persisted here.
     */
    @MockitoBean
    private AuctionHoldReleaseObservationRepository holdReleaseObservations;

    @LocalServerPort
    private int port;

    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidExclusionRepository exclusions;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private AuctionClosureService closure;

    private RestClient client;
    private final List<UUID> seededAuctions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        for (UUID id : seededAuctions) {
            jdbc.update("delete from auction_bid_revisions where auction_id = ?", id);
            jdbc.update("delete from auction_bid_attempts where auction_id = ?", id);
            jdbc.update("delete from auction_bid_exclusions where auction_id = ?", id);
            jdbc.update("delete from auction_bids where auction_id = ?", id);
            jdbc.update("delete from auctions where id = ?", id);
        }
    }

    @Test
    @DisplayName("Alumno habilitado: 202 snake_case, intento y HOLD_CREATE AUCTION_BID")
    void eligibleStudent_isAcceptedAndPersistsOnlyAPendingAttempt() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        Instant start = Instant.now();

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode body = parse(response);
        assertThat(body.path("attempt_id").asLong()).isPositive();
        assertThat(body.path("auction_id").asText()).isEqualTo(auctionId.toString());
        assertThat(body.path("status").asText()).isEqualTo("PENDING");
        assertThat(body.path("requested_total_amount").decimalValue()).isEqualByComparingTo("125.00");
        assertThat(body.path("sealed_phase").asBoolean()).isFalse();
        assertThat(body.path("created_at").asText()).isNotBlank();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AuctionBidEntity active = bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow();
            assertThat(attemptRows(auctionId, STUDENT_A))
                    .containsExactly(Map.of("status", "CONFIRMED", "bid_id", String.valueOf(active.getId())));
            assertThat(active.getAmount()).isEqualByComparingTo("125.00");
            assertThat(active.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
            assertThat(active.getHoldId()).isNotBlank();
            assertThat(outboxEventsSince(outbox, start, auctionId.toString())).isGreaterThanOrEqualTo(1);
        });
    }

    @Test
    @DisplayName("Mismo cuerpo y misma clave: devuelve el mismo intento y deja una sola fila")
    void idempotentReplay_returnsTheSameAttemptAndKeepsOneRow() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));

        ResponseEntity<String> first = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        ResponseEntity<String> replay = bid(COURSE_ID, auctionId, STUDENT_A, "125.0", "key-1");

        assertThat(replay.getStatusCode()).as("body %s", replay.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(parse(replay).path("attempt_id").asLong()).isEqualTo(parse(first).path("attempt_id").asLong());
        assertThat(parse(replay).path("created_at").asText()).isEqualTo(parse(first).path("created_at").asText());
        assertThat(attemptRows(auctionId, STUDENT_A)).hasSize(1);
    }

    @Test
    @DisplayName("Misma clave con otro cuerpo: 409 MARKET_IDEMPOTENCY_KEY_CONFLICT sin otra fila")
    void sameKeyWithOtherBody_isAnIdempotencyConflict() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "130.00", "key-1");

        assertProblem(response, HttpStatus.CONFLICT, "idempotency-key-conflict");
        assertThat(parse(response).path("code").asText()).isEqualTo("MARKET_IDEMPOTENCY_KEY_CONFLICT");
        assertThat(attemptRows(auctionId, STUDENT_A)).hasSize(1);
    }

    @Test
    @DisplayName("Clave nueva del mismo alumno con el mismo total confirmado: 409")
    void newKeyAtTheConfirmedAmount_isRejected() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.ACTIVE));

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-2");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(attemptRows(auctionId, STUDENT_A)).hasSize(1);
    }

    @Test
    @DisplayName("Otro alumno con su propia clave no queda bloqueado por el intento PENDING ajeno")
    void otherStudent_isNotBlockedByAForeignPendingAttempt() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_B, "140.00", "key-1");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(attemptRows(auctionId, STUDENT_B)).hasSize(1);
    }

    @Test
    @DisplayName("Mejora sobre una puja confirmada: aumenta el hold, confirma el intento y agrega la revisión")
    void improvement_increasesTheConfirmedBidAndAppendsTheRevision() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "110.00", "key-1");
        AtomicReference<Long> bidId = new AtomicReference<>();
        AtomicReference<String> holdId = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AuctionBidEntity active = bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow();
            assertThat(active.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
            assertThat(active.getAmount()).isEqualByComparingTo("110.00");
            assertThat(active.getHoldId()).isNotBlank();
            bidId.set(active.getId());
            holdId.set(active.getHoldId());
        });

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "130.00", "key-2");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode body = parse(response);
        assertThat(body.path("status").asText()).isEqualTo("PENDING");
        assertThat(body.path("requested_total_amount").decimalValue()).isEqualByComparingTo("130.00");
        AuctionBidEntity requested = bids.findById(bidId.get()).orElseThrow();
        assertThat(requested.getId()).isEqualTo(bidId.get());
        assertThat(requested.getHoldId()).isEqualTo(holdId.get());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AuctionBidEntity improved = bids.findById(bidId.get()).orElseThrow();
            assertThat(improved.getAmount()).isEqualByComparingTo("130.00");
            assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
            assertThat(improved.getHoldId()).isEqualTo(holdId.get());
            assertThat(attemptRows(auctionId, STUDENT_A)).containsExactlyInAnyOrder(
                    Map.of("status", "CONFIRMED", "bid_id", String.valueOf(bidId.get())),
                    Map.of("status", "CONFIRMED", "bid_id", String.valueOf(bidId.get())));
            assertThat(revisionRows(bidId.get())).containsExactly("1=110.00", "2=130.00");
        });
        assertThat(bidsSignals(auctionId)).as("tpi-market#445: the first confirmation and the increase")
                .hasSize(2).allSatisfy(row -> assertThat(row.getAggregateId()).isEqualTo(bidId.get()));
    }

    @Test
    @DisplayName("Mejora con el mismo total confirmado: 409 y sin un tercer intento")
    void improvementAtTheConfirmedTotal_isRejected() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "110.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getAmount())
                        .isEqualByComparingTo("110.00"));
        bid(COURSE_ID, auctionId, STUDENT_A, "130.00", "key-2");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getAmount())
                        .isEqualByComparingTo("130.00"));

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "130.00", "key-3");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(attemptRows(auctionId, STUDENT_A)).hasSize(2);
    }

    @Test
    @DisplayName("Subasta terminada por ends_at: 409 MARKET_AUCTION_BID_ENDED aunque siga OPEN")
    void endedAuction_propagatesItsCode() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(-1));

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        assertRejected(response, HttpStatus.CONFLICT, "MARKET_AUCTION_BID_ENDED");
        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
    }

    @Test
    @DisplayName("Subasta cerrada a mano antes de ends_at: 409 MARKET_AUCTION_BID_NOT_OPEN y ends_at intacto")
    void manuallyClosedAuction_rejectsBidsByStatusAndKeepsItsEnd() {
        LocalDateTime scheduledEnd = ends(120).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        UUID auctionId = seedOpenAuction(COURSE_ID, scheduledEnd);
        AuctionEntity open = auctions.findById(auctionId).orElseThrow();
        open.closeEarlyForWinnerEvaluation(LocalDateTime.now(clock));
        auctions.saveAndFlush(open);

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        assertRejected(response, HttpStatus.CONFLICT, "MARKET_AUCTION_BID_NOT_OPEN");
        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
        assertThat(auctions.findById(auctionId).orElseThrow().getEndsAt()).isEqualTo(scheduledEnd);
    }

    @Test
    @DisplayName("Primera oferta debajo de la base: 409 MARKET_AUCTION_BID_BELOW_BASE")
    void belowBase_propagatesItsCode() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "99.99", "key-1");

        assertRejected(response, HttpStatus.CONFLICT, "MARKET_AUCTION_BID_BELOW_BASE");
        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
    }

    @Test
    @DisplayName("Subasta inexistente en el curso: 404 auction-not-found")
    void unknownAuction_isNotFound() {
        UUID foreign = seedOpenAuction("COURSE_T8411_OTHER", ends(120));

        ResponseEntity<String> response = bid(COURSE_ID, foreign, STUDENT_A, "125.00", "key-1");

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(parse(response).path("code").asText()).isEqualTo("MARKET_AUCTION_NOT_FOUND");
        assertThat(attemptRows(foreign, STUDENT_A)).isEmpty();
    }

    @Test
    @DisplayName("Alumno excluido de la subasta: 403 MARKET_AUCTION_BID_STUDENT_EXCLUDED")
    void excludedStudent_isRejected() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(ORG_A, auctionId, STUDENT_A,
                AuctionBidExclusionReason.UNENROLLED, LocalDateTime.now(clock)));

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");

        assertProblem(response, HttpStatus.FORBIDDEN, "auction-bid-student-excluded");
        assertThat(parse(response).path("code").asText()).isEqualTo("MARKET_AUCTION_BID_STUDENT_EXCLUDED");
        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
    }

    @ParameterizedTest(name = "rol {0}")
    @ValueSource(strings = {"PROFESSOR", "ADMIN", "GESTOR"})
    @DisplayName("Un rol que no es STUDENT no oferta: 403 access-denied")
    void nonStudentRole_isForbidden(String role) {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));

        ResponseEntity<String> response = send(client, HttpMethod.POST, URI.formatted(COURSE_ID, auctionId),
                user("usr-staff-t8411", role), body("125.00", "key-1"));

        assertProblem(response, HttpStatus.FORBIDDEN, "access-denied");
        assertThat(jdbc.queryForObject("select count(*) from auction_bid_attempts where auction_id = ?",
                Long.class, auctionId)).isZero();
    }

    @Test
    @DisplayName("Alumno no matriculado: 403 student-not-enrolled con el contrato existente")
    void unenrolledStudent_isForbidden() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        String student = TestUsers.id(CourseCohortClientStub.UNENROLLED_STUDENT_ID);

        ResponseEntity<String> response = bid(COURSE_ID, auctionId, student, "125.00", "key-1");

        assertProblem(response, HttpStatus.FORBIDDEN, "student-not-enrolled");
        assertThat(attemptRows(auctionId, student)).isEmpty();
    }

    @Test
    @DisplayName("Mercado deshabilitado: 403 COURSE_MARKET_DISABLED sin intento")
    void marketDisabled_isForbidden() {
        String course = CourseCohortClientStub.DRAFT_COURSE_ID;
        UUID auctionId = seedOpenAuction(course, ends(120));

        assertMarketDisabled(bid(course, auctionId, STUDENT_A, "125.00", "key-1"));

        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
    }

    @Test
    @DisplayName("Cursos caído: 503 course-service-unavailable sin intento")
    void coursesUnavailable_isServiceUnavailable() {
        String course = CourseCohortClientStub.TIMEOUT_COURSE_ID;
        UUID auctionId = seedOpenAuction(course, ends(120));

        assertCoursesUnavailable(bid(course, auctionId, STUDENT_A, "125.00", "key-1"));

        assertThat(attemptRows(auctionId, STUDENT_A)).isEmpty();
    }

    @Test
    @DisplayName("Retiro en subasta a ciegas: 200 WITHDRAWN, libera el hold y excluye al alumno")
    void withdrawalInABlindAuction_releasesTheHoldAndExcludesTheStudent() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120), AuctionMode.BLIND);
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        AtomicReference<String> holdId = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AuctionBidEntity active = bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow();
            assertThat(active.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
            assertThat(active.getHoldId()).isNotBlank();
            holdId.set(active.getHoldId());
        });
        Instant start = Instant.now();

        ResponseEntity<String> response = withdraw(COURSE_ID, auctionId, STUDENT_A);

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = parse(response);
        assertThat(body.path("bid_id").asLong()).isPositive();
        assertThat(body.path("auction_id").asText()).isEqualTo(auctionId.toString());
        assertThat(body.path("status").asText()).isEqualTo("WITHDRAWN");
        assertThat(body.path("amount").decimalValue()).isEqualByComparingTo("125.00");
        assertThat(body.path("refund_pending").asBoolean()).isTrue();
        assertThat(body.path("withdrawn_at").asText()).isNotBlank();
        assertThat(exclusionReasons(auctionId, STUDENT_A)).containsExactly("WITHDRAWN");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.RELEASED));
        assertThat(outboxPayloadsSince(start, holdId.get())).singleElement()
                .satisfies(payload -> assertThat(payload).contains("AUCTION_BID_WITHDRAWN"));
        assertThat(bidsSignals(auctionId))
                .as("tpi-market#445: the confirmation and the withdrawal; the later release changes nothing")
                .hasSize(2);
    }

    @Test
    @DisplayName("Retiro repetido: 200 otra vez, una sola exclusión, un solo release y el mismo withdrawn_at")
    void repeatedWithdrawal_keepsOneExclusionAndOneRelease() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120), AuctionMode.BLIND);
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        AtomicReference<String> holdId = new AtomicReference<>();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AuctionBidEntity active = bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow();
            assertThat(active.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
            assertThat(active.getHoldId()).isNotBlank();
            holdId.set(active.getHoldId());
        });
        Instant start = Instant.now();
        ResponseEntity<String> first = withdraw(COURSE_ID, auctionId, STUDENT_A);
        assertThat(first.getStatusCode()).as("body %s", first.getBody()).isEqualTo(HttpStatus.OK);
        String withdrawnAt = parse(first).path("withdrawn_at").asText();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.RELEASED));
        Instant replayStart = Instant.now();

        ResponseEntity<String> replay = withdraw(COURSE_ID, auctionId, STUDENT_A);

        assertThat(replay.getStatusCode()).as("body %s", replay.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(replay).path("status").asText()).isEqualTo("RELEASED");
        assertThat(parse(replay).path("refund_pending").asBoolean()).isFalse();
        assertThat(parse(replay).path("withdrawn_at").asText())
                .as("the persisted withdrawal instant, not the replay instant").isEqualTo(withdrawnAt);
        assertThat(exclusionReasons(auctionId, STUDENT_A)).containsExactly("WITHDRAWN");
        assertThat(outboxPayloadsSince(replayStart, holdId.get())).isEmpty();
        assertThat(outboxPayloadsSince(start, holdId.get())).hasSize(1);
    }

    @Test
    @DisplayName("Retiro con una exclusión previa de otro motivo: el reintento tras el refund sigue siendo 200")
    void withdrawalWithAnExistingUnenrolledExclusion_replaysAfterTheRefund() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120), AuctionMode.BLIND);
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.ACTIVE));
        exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(ORG_A, auctionId, STUDENT_A,
                AuctionBidExclusionReason.UNENROLLED, LocalDateTime.now(clock).minusDays(1)));

        ResponseEntity<String> first = withdraw(COURSE_ID, auctionId, STUDENT_A);
        assertThat(first.getStatusCode()).as("body %s", first.getBody()).isEqualTo(HttpStatus.OK);
        String withdrawnAt = parse(first).path("withdrawn_at").asText();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.RELEASED));

        ResponseEntity<String> replay = withdraw(COURSE_ID, auctionId, STUDENT_A);

        assertThat(replay.getStatusCode()).as("body %s", replay.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(replay).path("withdrawn_at").asText()).isEqualTo(withdrawnAt);
        assertThat(exclusionReasons(auctionId, STUDENT_A)).containsExactly("UNENROLLED");
    }

    @Test
    @DisplayName("Alumno que retiró su oferta: 403 MARKET_AUCTION_BID_STUDENT_EXCLUDED al volver a ofertar")
    void withdrawnStudent_cannotBidAgainInTheSameAuction() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120), AuctionMode.BLIND);
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.ACTIVE));
        assertThat(withdraw(COURSE_ID, auctionId, STUDENT_A).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> again = bid(COURSE_ID, auctionId, STUDENT_A, "150.00", "key-2");

        assertProblem(again, HttpStatus.FORBIDDEN, "auction-bid-student-excluded");
        assertThat(parse(again).path("code").asText()).isEqualTo("MARKET_AUCTION_BID_STUDENT_EXCLUDED");
        assertThat(exclusionReasons(auctionId, STUDENT_A)).containsExactly("WITHDRAWN");
        assertThat(attemptRows(auctionId, STUDENT_A)).hasSize(1);
    }

    @Test
    @DisplayName("Subasta a ciegas cuyo único bid confirmado se retiró: cierra MARKED_DESERTED")
    void auctionWhoseOnlyConfirmedBidWasWithdrawn_shouldCloseAsMarkedDeserted() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120), AuctionMode.BLIND);
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.ACTIVE));
        assertThat(withdraw(COURSE_ID, auctionId, STUDENT_A).getStatusCode()).isEqualTo(HttpStatus.OK);

        jdbc.update("update auctions set ends_at = ? where id = ?",
                LocalDateTime.now(clock).minusMinutes(1), auctionId);
        closure.closeExpiredAuctions();

        assertThat(auctions.findById(auctionId).orElseThrow().getStatus())
                .as("a withdrawn bid is not a confirmed offer, so the auction is deserted")
                .isEqualTo(AuctionStatus.MARKED_DESERTED);
    }

    @Test
    @DisplayName("Retiro en subasta visible: 409 y la puja sigue confirmada")
    void withdrawalInAVisibleAuction_isRejected() {
        UUID auctionId = seedOpenAuction(COURSE_ID, ends(120));
        bid(COURSE_ID, auctionId, STUDENT_A, "125.00", "key-1");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                        .isEqualTo(AuctionBidStatus.ACTIVE));

        ResponseEntity<String> response = withdraw(COURSE_ID, auctionId, STUDENT_A);

        assertRejected(response, HttpStatus.CONFLICT, "MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED");
        assertThat(bids.findLatestBid(ORG_A, auctionId, STUDENT_A).orElseThrow().getStatus())
                .isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(exclusionReasons(auctionId, STUDENT_A)).isEmpty();
    }

    private ResponseEntity<String> bid(String courseId, UUID auctionId, String studentId, String amount,
                                       String key) {
        Consumer<HttpHeaders> headers = user(studentId, "STUDENT");
        return send(client, HttpMethod.POST, URI.formatted(courseId, auctionId), headers, body(amount, key));
    }

    private ResponseEntity<String> withdraw(String courseId, UUID auctionId, String studentId) {
        return send(client, HttpMethod.DELETE, URI.formatted(courseId, auctionId), user(studentId, "STUDENT"), null);
    }

    private List<String> exclusionReasons(UUID auctionId, String studentId) {
        return jdbc.queryForList("select reason from auction_bid_exclusions where auction_id = ? and student_id = ?",
                String.class, auctionId, studentId);
    }

    /** {@code market.auction-bids} rows of the auction, each checked against the contract (tpi-market#445). */
    private List<OutboxEventEntity> bidsSignals(UUID auctionId) {
        List<OutboxEventEntity> rows = outbox.findAll().stream()
                .filter(event -> OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(event.getAggregateType()))
                .filter(event -> event.getPayload().contains("\"auction_id\":\"" + auctionId + "\""))
                .toList();
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getMessageKey()).isEqualTo(COURSE_ID);
            assertThat(row.getPayload()).contains("\"resource\":\"market.auction-bids\"",
                    "\"course_id\":\"" + COURSE_ID + "\"", "\"audience\":\"course_staff\"");
        });
        return rows;
    }

    private List<String> outboxPayloadsSince(Instant since, String mention) {
        return outbox.findAll().stream()
                .filter(event -> !event.getCreatedAt().isBefore(since))
                .map(OutboxEventEntity::getPayload)
                .filter(payload -> payload != null && payload.contains(mention))
                .toList();
    }

    private static Map<String, Object> body(String amount, String key) {
        return Map.of("amount", new BigDecimal(amount), "idempotency_key", key);
    }

    private static void assertRejected(ResponseEntity<String> response, HttpStatus status, String code) {
        assertProblem(response, status, "auction-bid-rejected");
        assertThat(parse(response).path("code").asText()).isEqualTo(code);
    }

    private List<Map<String, String>> attemptRows(UUID auctionId, String studentId) {
        return jdbc.query("select status, bid_id from auction_bid_attempts where auction_id = ? and student_id = ?",
                (rs, row) -> Map.of("status", rs.getString("status"), "bid_id", String.valueOf(rs.getObject("bid_id"))),
                auctionId, studentId);
    }

    private List<String> revisionRows(Long bidId) {
        return jdbc.query("select revision_sequence, confirmed_total_amount from auction_bid_revisions "
                        + "where bid_id = ? order by revision_sequence",
                (rs, row) -> rs.getLong("revision_sequence") + "="
                        + rs.getBigDecimal("confirmed_total_amount").toPlainString(),
                bidId);
    }

    private LocalDateTime ends(int minutesFromNow) {
        return LocalDateTime.now(clock).plusMinutes(minutesFromNow);
    }

    private UUID seedOpenAuction(String courseId, LocalDateTime endsAt) {
        return seedOpenAuction(courseId, endsAt, AuctionMode.VISIBLE);
    }

    private UUID seedOpenAuction(String courseId, LocalDateTime endsAt, AuctionMode mode) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy("prof-t8411");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(mode);
        auction.setDurationMinutes(240);
        auction.setFinalPhaseMinutes(5);
        auction.setBaseAmount(BASE);
        auction.setMinIncrement(new BigDecimal("10.00"));
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8411-bids").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStartsAt(LocalDateTime.now(clock).minusHours(2));
        auction.setEndsAt(endsAt);
        auction.transitionTo(AuctionStatus.OPEN);
        UUID id = auctions.saveAndFlush(auction).getId();
        seededAuctions.add(id);
        return id;
    }
}
