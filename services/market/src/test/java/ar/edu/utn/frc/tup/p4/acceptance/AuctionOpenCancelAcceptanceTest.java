package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of cancelling an open auction (US-8398 T01, Task-8420: CA1, CA4, BDD 1). */
@SpringBootTest
@DisplayName("Auction cancellation: open auction releases one hold per bidder (US-8398 T01)")
class AuctionOpenCancelAcceptanceTest {

    private static final String COURSE_ID = "T8420_OPEN_CANCEL";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final int CONCURRENT_CANCELS = 4;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        List<AuctionEntity> mine = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
        Set<UUID> ids = mine.stream().map(AuctionEntity::getId).collect(Collectors.toSet());
        List<AuctionBidEntity> myBids = bids.findAll().stream().filter(bid -> ids.contains(bid.getAuctionId())).toList();
        Set<Long> bidIds = myBids.stream().map(AuctionBidEntity::getId).collect(Collectors.toSet());
        outbox.deleteAll(outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())
                        && bidIds.contains(row.getAggregateId()))
                .toList());
        bids.deleteAll(myBids);
        auctions.deleteAll(mine);
    }

    @Test
    void professorCancelsAnOpenAuctionAndEachGrantedHoldIsReleasedOnce() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-a");
        AuctionBidEntity outbid = bid(auction, "student-b", AuctionBidStatus.OUTBID, "t8420-hold-b");
        AuctionBidEntity inFlight = bid(auction, "student-c", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidEntity rejected = bid(auction, "student-d", AuctionBidStatus.REJECTED, null);
        AuctionBidEntity released = bid(auction, "student-e", AuctionBidStatus.RELEASED, "t8420-hold-e");

        cancel(auction.getId(), auction.getVersion())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(auction.getId().toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.version").value(auction.getVersion() + 1));

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        List<OutboxEventEntity> releases = releasesOf(active, outbid, inFlight, rejected, released);
        assertThat(releases).hasSize(2);
        assertThat(releases).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(active.getId(), outbid.getId());
        assertThat(releases).extracting(OutboxEventEntity::getMessageKey)
                .containsExactlyInAnyOrder(TestUsers.id("student-a") + ":" + COURSE_ID, "student-b:" + COURSE_ID);
        for (OutboxEventEntity row : releases) {
            JsonNode payload = JSON.readTree(row.getPayload()).path("payload");
            assertThat(payload.path("release_reason").asText()).isEqualTo("AUCTION_CANCELLED");
            assertThat(payload.path("hold_id").asText()).isIn("t8420-hold-a", "t8420-hold-b");
            assertThat(row.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
        }
    }

    @Test
    void callerOfAnotherOrganizationCannotCancelAnOpenAuctionNorReleaseItsHolds() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-a");

        cancel(TestOrganizations.ORG_B, auction.getId(), auction.getVersion())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/auction-not-found"));

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(releasesOf(active)).isEmpty();
    }

    @Test
    void openAuctionWithoutBidsIsCancelledWithoutReleases() throws Exception {
        AuctionEntity auction = openAuction();

        cancel(auction.getId(), auction.getVersion())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    void repeatingTheCancellationConflictsAndReleasesNothingAgain() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-r");
        cancel(auction.getId(), auction.getVersion()).andExpect(status().isOk());
        long current = auctions.findById(auction.getId()).orElseThrow().getVersion();

        cancel(auction.getId(), current)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value("CANCELLED"));

        assertThat(releasesOf(active)).hasSize(1);
    }

    @Test
    void staleVersionKeepsTheAuctionOpenAndReleasesNothing() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-s");

        cancel(auction.getId(), auction.getVersion() + 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"));

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(releasesOf(active)).isEmpty();
    }

    @Test
    void concurrentCancellationsResolveOnceAndReleaseEachHoldOnce() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-c1");
        AuctionBidEntity outbid = bid(auction, "student-b", AuctionBidStatus.OUTBID, "t8420-hold-c2");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_CANCELS);
        List<Integer> answers = new ArrayList<>();
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT_CANCELS; i++) {
                Callable<Integer> call = () -> {
                    start.await();
                    return cancel(auction.getId(), auction.getVersion()).andReturn().getResponse().getStatus();
                };
                futures.add(pool.submit(call));
            }
            start.countDown();
            for (Future<Integer> future : futures) {
                answers.add(future.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).filteredOn(code -> code == 200).hasSize(1);
        assertThat(answers).filteredOn(code -> code != 200).allMatch(code -> code == 409);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(releasesOf(active)).hasSize(1);
        assertThat(releasesOf(outbid)).hasSize(1);
    }

    @Test
    void auctionWhoseClosureStartedConflictsAndReleasesNothing() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-x");
        jdbc.update("update auctions set status = 'EVALUATING_WINNER' where id = ?", auction.getId());

        cancel(auction.getId(), auction.getVersion())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"))
                .andExpect(jsonPath("$.params.status").value("EVALUATING_WINNER"));

        assertThat(releasesOf(active)).isEmpty();
    }

    @Test
    void studentCannotCancelAnOpenAuction() throws Exception {
        AuctionEntity auction = openAuction();
        AuctionBidEntity active = bid(auction, TestUsers.id("student-a"), AuctionBidStatus.ACTIVE, "t8420-hold-st");

        mvc.perform(post(BASE_URL + auction.getId() + "/cancel").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-a"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + auction.getVersion() + "}"))
                .andExpect(status().isForbidden());

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(releasesOf(active)).isEmpty();
    }

    private ResultActions cancel(UUID id, long version) throws Exception {
        return cancel(TestOrganizations.ORG_A, id, version);
    }

    private ResultActions cancel(UUID organizationId, UUID id, long version) throws Exception {
        return mvc.perform(post(BASE_URL + id + "/cancel").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"));
    }

    /**
     * Release commands written for the given bids, as {@code AUCTION_BID} rows.
     *
     * @param bidsToCheck bids whose releases are collected
     * @return the release rows
     */
    private List<OutboxEventEntity> releasesOf(AuctionBidEntity... bidsToCheck) {
        List<OutboxEventEntity> rows = new ArrayList<>();
        for (AuctionBidEntity bid : bidsToCheck) {
            outbox.findByAggregateIdAndEventType(bid.getId(), OutboxBankHoldClient.EVENT_TYPE_RELEASE).stream()
                    .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                    .forEach(rows::add);
        }
        return rows;
    }

    private AuctionEntity openAuction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8420-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.schedule(START);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(START);
        auction.setEndsAt(START.plusMinutes(120));
        return auctions.saveAndFlush(auction);
    }

    private AuctionBidEntity bid(AuctionEntity auction, String studentId, AuctionBidStatus status, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, BigDecimal.TEN);
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bids.saveAndFlush(bid);
    }
}
