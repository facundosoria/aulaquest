package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the auction ranking: the current-bid query, the privacy rules and the access. */
@SpringBootTest
@DisplayName("Auction ranking: one row per student, privacy per mode and access")
class AuctionRankingAcceptanceTest {

    private static final String COURSE_ID = "RANKING_COURSE";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final String STUDENT = "STUDENT";
    private static final String ANA = TestUsers.id("ranking-ana");
    private static final String VALENTINA = TestUsers.id("ranking-valentina");
    private static final String BRUNO = TestUsers.id("ranking-bruno");
    /** Clock instant: 12:00, outside the final phase of an auction ending at 14:00. */
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final LocalDateTime STARTS_AT = LocalDateTime.parse("2026-10-19T10:00:00");
    private static final LocalDateTime ENDS_AT = LocalDateTime.parse("2026-10-19T14:00:00");
    private static final LocalDateTime FIRST_RAISE_AT = LocalDateTime.parse("2026-10-19T11:00:00");
    private static final LocalDateTime SECOND_RAISE_AT = LocalDateTime.parse("2026-10-19T11:40:00");

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;
    @Autowired private AuctionBidExclusionRepository exclusions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuctionSettlementStepRepository steps;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(new CohortStudentRoster(true,
                List.of(new CohortStudent(ANA, "Ana Pérez"), new CohortStudent(VALENTINA, "Valentina Cabrera"))));
    }

    @AfterEach
    void cleanUp() {
        List<UUID> seededIds = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())).map(AuctionEntity::getId).toList();
        seededIds.forEach(id -> jdbc.update("delete from auction_settlement_steps where auction_id = ?", id));
        seededIds.forEach(id -> jdbc.update("update auctions set winner_bid_id = null where id = ?", id));
        exclusions.findAll().stream().filter(found -> seededIds.contains(found.getAuctionId()))
                .forEach(exclusions::delete);
        revisions.findAll().stream().filter(found -> seededIds.contains(found.getAuctionId()))
                .forEach(revisions::delete);
        attempts.findAll().stream().filter(found -> seededIds.contains(found.getAuctionId()))
                .forEach(attempts::delete);
        bids.findAll().stream().filter(found -> seededIds.contains(found.getAuctionId())).forEach(bids::delete);
        auctions.findAll().stream().filter(found -> seededIds.contains(found.getId())).forEach(auctions::delete);
    }

    @Test
    @DisplayName("an open visible auction ranks the current confirmed bid of each student, once")
    void open_should_rankOneRowPerStudent() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.VISIBLE);
        AuctionBidEntity valentina = place(saved, VALENTINA, "100", AuctionBidStatus.OUTBID);
        confirm(valentina, "100", 1L, FIRST_RAISE_AT);
        raise(valentina, "150", 2L, SECOND_RAISE_AT);
        place(saved, ANA, "120", AuctionBidStatus.OUTBID);
        place(saved, "pending-bidder", "999", AuctionBidStatus.HOLD_REQUESTED);
        place(saved, "rejected-bidder", "998", AuctionBidStatus.REJECTED);
        place(saved, "released-bidder", "997", AuctionBidStatus.RELEASED);
        AuctionBidEntity withdrawn = place(saved, "withdrawn-bidder", "996", AuctionBidStatus.ACTIVE);
        withdrawn.withdraw(SECOND_RAISE_AT);
        bids.saveAndFlush(withdrawn);

        rankingAs(saved.getId(), ANA, STUDENT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.total_bidders").value(2))
                .andExpect(jsonPath("$.my_position").value(2))
                .andExpect(jsonPath("$.my_amount").value(120.00))
                .andExpect(jsonPath("$.missing_to_lead").value(31))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].position").value(1))
                .andExpect(jsonPath("$.entries[0].display_name").value("Valentina C."))
                .andExpect(jsonPath("$.entries[0].amount").value(150.00))
                .andExpect(jsonPath("$.entries[0].placed_at").value("2026-10-19T11:40:00"))
                .andExpect(jsonPath("$.entries[0].is_me").value(false))
                .andExpect(jsonPath("$.entries[1].display_name").value("Ana P."))
                .andExpect(jsonPath("$.entries[1].is_me").value(true))
                .andExpect(jsonPath("$.entries[1].placed_at").isNotEmpty())
                .andExpect(jsonPath("$.entries[0]", not(hasKey("student_id"))));
        rankingAs(saved.getId(), TestUsers.id("ranking-staff"), "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].display_name").value("Valentina Cabrera"))
                .andExpect(jsonPath("$.my_position").value(nullValue()));
    }

    @Test
    @DisplayName("a concluded visible auction also ranks the released losers, not the withdrawn nor the excluded")
    void closed_should_rankTheLosersToo() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.VISIBLE);
        place(saved, VALENTINA, "150", AuctionBidStatus.WINNING);
        AuctionBidEntity loser = place(saved, ANA, "120", AuctionBidStatus.RELEASED);
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(TestOrganizations.ORG_A, saved.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loser.getId(), null, SECOND_RAISE_AT));
        place(saved, "expired-before-close", "999", AuctionBidStatus.RELEASED);
        AuctionBidEntity withdrawn = place(saved, BRUNO, "200", AuctionBidStatus.ACTIVE);
        withdrawn.withdraw(SECOND_RAISE_AT);
        withdrawn.setStatus(AuctionBidStatus.RELEASED);
        bids.saveAndFlush(withdrawn);
        place(saved, "excluded-bidder", "300", AuctionBidStatus.RELEASED);
        exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(TestOrganizations.ORG_A, saved.getId(),
                "excluded-bidder", AuctionBidExclusionReason.UNENROLLED, SECOND_RAISE_AT));
        jdbc.update("update auctions set status = ? where id = ?", AuctionStatus.CLOSED.name(), saved.getId());

        rankingAs(saved.getId(), ANA, STUDENT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_bidders").value(2))
                .andExpect(jsonPath("$.entries[0].amount").value(150.00))
                .andExpect(jsonPath("$.entries[1].amount").value(120.00))
                .andExpect(jsonPath("$.my_position").value(2))
                .andExpect(jsonPath("$.missing_to_lead").value(nullValue()));
    }

    @Test
    void closed_should_keepChargedLosers_andPutTheResolvedTieWinnerFirst() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.VISIBLE);
        AuctionBidEntity winner = place(saved, VALENTINA, "150", AuctionBidStatus.WINNING);
        place(saved, ANA, "150", AuctionBidStatus.CHARGED);
        jdbc.update("update auctions set status = ?, winner_bid_id = ? where id = ?",
                AuctionStatus.CLOSED.name(), winner.getId(), saved.getId());

        rankingAs(saved.getId(), ANA, STUDENT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_bidders").value(2))
                .andExpect(jsonPath("$.entries[0].display_name").value("Valentina C."))
                .andExpect(jsonPath("$.my_position").value(2))
                .andExpect(jsonPath("$.missing_to_lead").value(nullValue()));
    }

    @Test
    @DisplayName("a blind auction gives a student only the own row and no position")
    void blind_should_giveOnlyTheOwnRow() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.BLIND);
        place(saved, VALENTINA, "150", AuctionBidStatus.ACTIVE);
        place(saved, ANA, "120", AuctionBidStatus.ACTIVE);

        rankingAs(saved.getId(), ANA, STUDENT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("BLIND"))
                .andExpect(jsonPath("$.total_bidders").value(nullValue()))
                .andExpect(jsonPath("$.my_position").value(nullValue()))
                .andExpect(jsonPath("$.my_amount").value(120.00))
                .andExpect(jsonPath("$.missing_to_lead").value(nullValue()))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].is_me").value(true))
                .andExpect(jsonPath("$.entries[0].position").value(nullValue()))
                .andExpect(jsonPath("$.entries[0].amount").value(120.00));
    }

    @Test
    @DisplayName("404 for a student when the auction never opened")
    void neverOpened_should_beNotFoundForAStudent() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.DRAFT, AuctionMode.VISIBLE);

        rankingAs(saved.getId(), ANA, STUDENT)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    @Test
    @DisplayName("401 without a gateway identity")
    void anonymous_should_beUnauthorized() throws Exception {
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.VISIBLE);

        mvc.perform(get(BASE_URL + saved.getId() + "/ranking")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("403 for a student that is not enrolled in the course")
    void foreignStudent_should_beForbidden() throws Exception {
        doThrow(new StudentNotEnrolledException(BRUNO, COURSE_ID)).when(memberships).requireStudent(any(), any());
        AuctionEntity saved = seed(AuctionStatus.OPEN, AuctionMode.VISIBLE);

        rankingAs(saved.getId(), BRUNO, STUDENT)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"));
        verify(market, never()).requireEnabled(any(), any());
    }

    private ResultActions rankingAs(UUID auctionId, String userId, String roles) throws Exception {
        return mvc.perform(get(BASE_URL + auctionId + "/ranking")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    private AuctionEntity seed(AuctionStatus state, AuctionMode mode) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("ranking-prof"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(mode);
        auction.setDurationMinutes(240);
        auction.setFinalPhaseMinutes(mode == AuctionMode.VISIBLE ? 5 : null);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("ranking-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        if (state == AuctionStatus.OPEN) {
            auction.setStartsAt(STARTS_AT);
            auction.setEndsAt(ENDS_AT);
            auction.transitionTo(AuctionStatus.OPEN);
        }
        return auctions.saveAndFlush(auction);
    }

    private AuctionBidEntity place(AuctionEntity auction, String student, String amount, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        bid.setStatus(status);
        return bids.saveAndFlush(bid);
    }

    /** Raises a bid in place, as the confirmation of a hold increase does, and audits the new revision. */
    private void raise(AuctionBidEntity bid, String total, long sequence, LocalDateTime confirmedAt) {
        bid.applyIncrease(new BigDecimal(total));
        bids.saveAndFlush(bid);
        confirm(bid, total, sequence, confirmedAt);
    }

    private void confirm(AuctionBidEntity bid, String total, long sequence, LocalDateTime confirmedAt) {
        AuctionBidAttemptEntity attempt = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                bid.getOrganizationId(), bid.getAuctionId(), bid.getStudentId(), new BigDecimal(total),
                "ranking-" + bid.getStudentId() + "-" + sequence, "d".repeat(64)));
        attempt.confirmWith(bid.getId());
        attempts.saveAndFlush(attempt);
        revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(bid.getOrganizationId(), bid.getId(),
                bid.getAuctionId(), attempt.getId(), sequence, new BigDecimal(total), confirmedAt));
    }
}
