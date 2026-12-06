package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.clients.impl.LoopbackDispatcher;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.IsolationHttp;
import ar.edu.utn.frc.tup.p4.support.OrganizationPermissionTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A &lt;-&gt; B isolation of {@code POST /courses/{course}/auctions/{auction}/bids} (US-8395): a bid on the auction of
 * another organization answers the very same {@code auction-not-found} 404 as a missing auction and writes nothing;
 * the attempts, exclusions and confirmed bids of one organization neither show up in nor change the answers of the
 * other, even when both share the course, the student and the idempotency key. The route is role-only (question 19
 * of docs/identity-questions.md), so the permissions granted here do not decide anything.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Auction bids: organization isolation")
class AuctionBidOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_BIDS";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String KEY = "bid-key-isolation";

    @MockitoBean
    private CourseMembershipService memberships;

    @MockitoBean
    private CourseMarketAvailabilityService market;

    @MockitoBean
    private LoopbackDispatcher loopbacks;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private AuctionBidRepository bids;

    @Autowired
    private AuctionBidAttemptRepository attempts;

    @Autowired
    private AuctionBidRevisionRepository revisions;

    @Autowired
    private AuctionBidExclusionRepository exclusions;

    @Autowired
    private OutboxEventRepository outbox;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    private MockMvc mvc;

    private AuctionEntity ownedAuction;

    AuctionBidOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ownedAuction = openAuction(ownerOrganization);
    }

    @AfterEach
    void cleanUp() {
        List<UUID> ids = auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .map(AuctionEntity::getId).toList();
        attempts.deleteAll(attempts.findAll().stream().filter(row -> ids.contains(row.getAuctionId())).toList());
        exclusions.deleteAll(exclusions.findAll().stream().filter(row -> ids.contains(row.getAuctionId())).toList());
        bids.deleteAll(bids.findAll().stream().filter(row -> ids.contains(row.getAuctionId())).toList());
        auctions.deleteAllById(ids);
    }

    @Test
    @DisplayName("a bid on a foreign auction is the 404 of a missing one and writes nothing")
    void bidOnAForeignAuctionIsNotFoundAndWritesNothing() throws Exception {
        long outboxBefore = outbox.count();
        String url = url(ownedAuction.getId());

        MvcResult foreign = mvc.perform(bid(url, otherOrganization, "student-1", KEY, "20"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-not-found")).andReturn();

        assertThat(courseAttempts()).as("no attempt in any organization").isEmpty();
        assertThat(outbox.count()).as("a foreign bid emits nothing").isEqualTo(outboxBefore);

        auctions.deleteById(ownedAuction.getId());
        MvcResult missing = mvc.perform(bid(url, otherOrganization, "student-1", KEY, "20"))
                .andExpect(status().isNotFound()).andReturn();

        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("the owner bids on its auction and the attempt belongs to its organization")
    void ownerAttemptBelongsToTheOwnerOrganization() throws Exception {
        mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", KEY, "20"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(courseAttempts()).extracting(AuctionBidAttemptEntity::getOrganizationId)
                .containsExactly(ownerOrganization);
        AuctionBidEntity storedBid = bids.findLatestBid(
                ownerOrganization, ownedAuction.getId(), TestUsers.id("student-1")).orElseThrow();
        assertThat(storedBid.getOrganizationId()).isEqualTo(ownerOrganization);
        assertThat(outbox.findAll().stream().filter(row -> "AUCTION_BID".equals(row.getAggregateType())
                && storedBid.getId().equals(row.getAggregateId())).toList()).hasSize(1)
                .allSatisfy(row -> {
                    assertThat(row.getOrganizationId()).isEqualTo(ownerOrganization);
                    assertThat(JSON.readTree(row.getPayload()).path("organization_id").asText())
                            .isEqualTo(ownerOrganization.toString());
                });
    }

    @Test
    @DisplayName("the same student, course and idempotency key in two organizations are independent")
    void sameIdempotencyKeyInTwoOrganizationsIsIndependent() throws Exception {
        AuctionEntity foreignAuction = openAuction(otherOrganization);

        long ownerAttempt = attemptId(mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", KEY,
                "20")).andExpect(status().isAccepted()).andReturn());
        long foreignAttempt = attemptId(mvc.perform(bid(url(foreignAuction.getId()), otherOrganization,
                "student-1", KEY, "30")).andExpect(status().isAccepted()).andReturn());

        assertThat(foreignAttempt).as("the key of one organization is not a replay in the other")
                .isNotEqualTo(ownerAttempt);
        assertThat(attemptId(mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", KEY, "20"))
                .andExpect(status().isAccepted()).andReturn())).isEqualTo(ownerAttempt);
        assertThat(attemptId(mvc.perform(bid(url(foreignAuction.getId()), otherOrganization, "student-1", KEY, "30"))
                .andExpect(status().isAccepted()).andReturn())).isEqualTo(foreignAttempt);
        assertThat(courseAttempts()).extracting(AuctionBidAttemptEntity::getOrganizationId)
                .containsExactlyInAnyOrder(ownerOrganization, otherOrganization);
        assertThat(attempts.findById(ownerAttempt).orElseThrow().getRequestedTotalAmount())
                .isEqualByComparingTo("20");
        assertThat(attempts.findById(foreignAttempt).orElseThrow().getRequestedTotalAmount())
                .isEqualByComparingTo("30");
    }

    @Test
    @DisplayName("a pending attempt of one organization does not block the same student in the other")
    void pendingAttemptDoesNotBlockTheOtherOrganization() throws Exception {
        AuctionEntity foreignAuction = openAuction(otherOrganization);
        mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", "key-a", "20"))
                .andExpect(status().isAccepted());

        mvc.perform(bid(url(foreignAuction.getId()), otherOrganization, "student-1", "key-b", "20"))
                .andExpect(status().isAccepted());
        mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", "key-c", "25"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS"));

        assertThat(courseAttempts()).hasSize(2);
    }

    @Test
    @DisplayName("an exclusion and a confirmed bid of one organization change nothing in the other")
    void exclusionAndConfirmedBidDoNotCrossOrganizations() throws Exception {
        AuctionEntity foreignAuction = openAuction(otherOrganization);
        exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(ownerOrganization, ownedAuction.getId(),
                TestUsers.id("student-1"), AuctionBidExclusionReason.UNENROLLED, LocalDateTime.now()));
        AuctionBidEntity best = AuctionBidEntity.place(ownedAuction, TestUsers.id("student-2"),
                new BigDecimal("500"));
        best.setStatus(AuctionBidStatus.ACTIVE);
        bids.saveAndFlush(best);

        mvc.perform(bid(url(ownedAuction.getId()), ownerOrganization, "student-1", KEY, "20"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_STUDENT_EXCLUDED"));
        mvc.perform(bid(url(foreignAuction.getId()), otherOrganization, "student-1", KEY, "20"))
                .andExpect(status().isAccepted());

        assertThat(courseAttempts()).extracting(AuctionBidAttemptEntity::getOrganizationId)
                .containsExactly(otherOrganization);
        assertThat(revisions.findAll().stream().filter(row -> row.getAuctionId() != null)
                .filter(row -> courseAuctionIds().contains(row.getAuctionId())).toList()).isEmpty();
        assertThat(bids.findLatestBid(otherOrganization, foreignAuction.getId(),
                TestUsers.id("student-2"))).isEmpty();
    }

    @Test
    @DisplayName("without an organization the bid route answers the 404 of an unknown route")
    void withoutOrganizationTheRouteIsRouteNotFound() throws Exception {
        mvc.perform(bid(url(ownedAuction.getId()), null, "student-1", KEY, "20"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));

        assertThat(courseAttempts()).isEmpty();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder bid(String url,
            UUID organizationId, String student, String key, String amount) {
        return IsolationHttp.as(post(url).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + ",\"idempotency_key\":\"" + key + "\"}"),
                organizationId, TestUsers.id(student), "STUDENT");
    }

    private List<UUID> courseAuctionIds() {
        return auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .map(AuctionEntity::getId).toList();
    }

    private List<AuctionBidAttemptEntity> courseAttempts() {
        List<UUID> ids = courseAuctionIds();
        return attempts.findAll().stream().filter(row -> ids.contains(row.getAuctionId())).toList();
    }

    private static String url(UUID auctionId) {
        return "/api/market/courses/" + COURSE + "/auctions/" + auctionId + "/bids";
    }

    private static long attemptId(MvcResult result) throws Exception {
        JsonNode body = JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return body.path("attempt_id").asLong();
    }

    private AuctionEntity openAuction(UUID organizationId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(COURSE);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(240);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t-org-isolation-bids")
                .itemType(ItemType.SHIELD).itemName("Shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        LocalDateTime now = LocalDateTime.now();
        auction.setStartsAt(now.minusHours(1));
        auction.setEndsAt(now.plusHours(3));
        auction.transitionTo(AuctionStatus.OPEN);
        return auctions.saveAndFlush(auction);
    }
}
