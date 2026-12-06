package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the auction result per state and per viewer (US-8397 / Task-11468, decision D4). */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:auction_result_11468;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("Auction result: states and visibility per role (US-8397 / Task-11468)")
class AuctionResultAcceptanceTest {

    private static final String COURSE_ID = "T11468_RESULT";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final String STUDENT = "STUDENT";
    private static final String WINNER = TestUsers.id("student-winner");
    private static final String LOSER = TestUsers.id("student-loser");
    private static final String OTHER = TestUsers.id("student-other");
    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;
    private AuctionEntity auction;
    private Long winnerBid;
    private Long loserBid;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t11468-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStartsAt(LocalDateTime.parse("2026-10-23T09:00:00"));
        auction.setEndsAt(LocalDateTime.parse("2026-10-23T11:00:00"));
        auction.transitionTo(AuctionStatus.OPEN);
        auction = auctions.saveAndFlush(auction);
        winnerBid = bid(WINNER, "50.00", AuctionBidStatus.WINNING, "hld-secret-winner");
        loserBid = bid(LOSER, "40.00", AuctionBidStatus.OUTBID, "hld-secret-loser");
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, auction.getId(), winnerBid,
                new BigDecimal("50.00"), LocalDateTime.parse("2026-10-23T11:00:01")));
        step(AuctionSettlementStepType.LEDGER_CONFIRM, winnerBid, AuctionSettlementStepStatus.CONFIRMED);
        step(AuctionSettlementStepType.ITEM_CREDIT, winnerBid, AuctionSettlementStepStatus.CONFIRMED);
        step(AuctionSettlementStepType.LOSER_RELEASE, loserBid, AuctionSettlementStepStatus.CONFIRMED);
    }

    @AfterEach
    void cleanUp() {
        steps.deleteAll(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(TestOrganizations.ORG_A, auction.getId()));
        resolutions.deleteById(auction.getId());
        bids.deleteAll(bids.findAll().stream().filter(bid -> COURSE_ID.equals(bid.getCourseId())).toList());
        auctions.deleteById(auction.getId());
    }

    @Test
    @DisplayName("the winner of a complete auction sees WON, the own amount, charge and delivery")
    void winner_should_seeTheOwnSettlement() throws Exception {
        move(AuctionStatus.CLOSED);

        String body = detailAs(WINNER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.result.state").value("COMPLETE"))
                .andExpect(jsonPath("$.result.outcome").value("WON"))
                .andExpect(jsonPath("$.result.final_amount").value(50.00))
                .andExpect(jsonPath("$.result.charge_status").value("CONFIRMED"))
                .andExpect(jsonPath("$.result.delivery_status").value("CONFIRMED"))
                .andReturn().getResponse().getContentAsString();

        assertThat(resultKeys(body)).containsExactlyInAnyOrder("state", "outcome", "final_amount", "charge_status",
                "delivery_status");
        assertNoInternals(body);
    }

    @ParameterizedTest
    @CsvSource({"EVALUATING_WINNER,PENDING,PENDING", "CONFIRMING_LEDGER,IN_FLIGHT,PENDING",
            "CREDITING_ITEM,CONFIRMED,IN_FLIGHT", "RELEASING_LOSERS,CONFIRMED,CONFIRMED"})
    @DisplayName("while closing, the winner follows the charge and delivery progress")
    void closing_should_showTheWinnerProgress(AuctionStatus state, AuctionSettlementStepStatus charge,
            AuctionSettlementStepStatus delivery) throws Exception {
        move(state);
        setStatus(AuctionSettlementStepType.LEDGER_CONFIRM, winnerBid, charge);
        setStatus(AuctionSettlementStepType.ITEM_CREDIT, winnerBid, delivery);

        detailAs(WINNER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("CLOSING"))
                .andExpect(jsonPath("$.result.outcome").value("WON"))
                .andExpect(jsonPath("$.result.charge_status").value(publicStatus(charge)))
                .andExpect(jsonPath("$.result.delivery_status").value(publicStatus(delivery)));
    }

    @Test
    @DisplayName("a failed charge shows SETTLEMENT_FAILED and a FAILED charge to the winner")
    void failedSettlement_should_showTheFailedCharge() throws Exception {
        move(AuctionStatus.FAILED_SETTLEMENT);
        setStatus(AuctionSettlementStepType.LEDGER_CONFIRM, winnerBid, AuctionSettlementStepStatus.FAILED);
        setStatus(AuctionSettlementStepType.ITEM_CREDIT, winnerBid, AuctionSettlementStepStatus.PENDING);

        detailAs(WINNER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("SETTLEMENT_FAILED"))
                .andExpect(jsonPath("$.result.charge_status").value("FAILED"))
                .andExpect(jsonPath("$.result.delivery_status").value("PENDING"));
    }

    @Test
    @DisplayName("a loser sees LOST and the release of the own bid, never the winner or the amount")
    void loser_should_seeTheOwnRelease() throws Exception {
        move(AuctionStatus.RELEASING_LOSERS);
        setStatus(AuctionSettlementStepType.LOSER_RELEASE, loserBid, AuctionSettlementStepStatus.IN_FLIGHT);

        String body = detailAs(LOSER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("CLOSING"))
                .andExpect(jsonPath("$.result.outcome").value("LOST"))
                .andExpect(jsonPath("$.result.release_status").value("IN_PROGRESS"))
                .andReturn().getResponse().getContentAsString();

        assertThat(resultKeys(body)).containsExactlyInAnyOrder("state", "outcome", "release_status");
        assertNoInternals(body);
    }

    @Test
    @DisplayName("any other student sees the auction state only")
    void otherStudent_should_seeTheStateOnly() throws Exception {
        move(AuctionStatus.CLOSED);

        String body = detailAs(OTHER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("COMPLETE"))
                .andReturn().getResponse().getContentAsString();

        assertThat(resultKeys(body)).containsExactly("state");
        assertNoInternals(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    @DisplayName("staff sees the winner, the final amount and the status of every step")
    void staff_should_seeTheWinnerAndEveryStep(String role) throws Exception {
        move(AuctionStatus.RELEASING_LOSERS);
        setStatus(AuctionSettlementStepType.LOSER_RELEASE, loserBid, AuctionSettlementStepStatus.PENDING);

        String body = detailAs(TestUsers.id("staff-1"), role).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("CLOSING"))
                .andExpect(jsonPath("$.result.winner_bid_id").value(winnerBid))
                .andExpect(jsonPath("$.result.winner_student_id").value(WINNER))
                .andExpect(jsonPath("$.result.final_amount").value(50.00))
                .andExpect(jsonPath("$.result.steps.length()").value(3))
                .andExpect(jsonPath("$.result.steps[0].step_type").value("LEDGER_CONFIRM"))
                .andExpect(jsonPath("$.result.steps[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.result.steps[2].step_type").value("LOSER_RELEASE"))
                .andExpect(jsonPath("$.result.steps[*].bid_id").doesNotExist())
                .andExpect(jsonPath("$.result.steps[2].status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        assertNoInternals(body);
    }

    @ParameterizedTest
    @CsvSource({"MARKED_DESERTED,DESERTED", "CANCELLED,CANCELLED", "OPEN,OPEN"})
    @DisplayName("states without a winner expose the state only, even to staff")
    void noWinner_should_exposeTheStateOnly(AuctionStatus state, String expected) throws Exception {
        move(state);
        jdbc.update("delete from auction_settlement_steps where auction_id = ?", auction.getId());
        jdbc.update("delete from auction_winner_candidates where auction_id = ?", auction.getId());
        jdbc.update("delete from auction_winner_resolutions where auction_id = ?", auction.getId());

        for (String[] viewer : new String[][] {{WINNER, STUDENT}, {TestUsers.id("prof-1"), "PROFESSOR"}}) {
            String body = detailAs(viewer[0], viewer[1]).andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.state").value(expected))
                    .andReturn().getResponse().getContentAsString();
            assertThat(resultKeys(body)).containsExactly("state");
        }
    }

    @Test
    @DisplayName("closing before the winner is resolved shows the state only")
    void unresolved_should_showTheStateOnly() throws Exception {
        move(AuctionStatus.EVALUATING_WINNER);
        jdbc.update("delete from auction_settlement_steps where auction_id = ?", auction.getId());
        jdbc.update("delete from auction_winner_candidates where auction_id = ?", auction.getId());
        jdbc.update("delete from auction_winner_resolutions where auction_id = ?", auction.getId());

        String body = detailAs(WINNER, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("CLOSING")).andReturn().getResponse()
                .getContentAsString();

        assertThat(resultKeys(body)).containsExactly("state");
    }

    @ParameterizedTest
    @CsvSource({"EVALUATING_WINNER,VISIBLE", "CONFIRMING_LEDGER,VISIBLE", "CREDITING_ITEM,VISIBLE",
            "RELEASING_LOSERS,VISIBLE", "FAILED_SETTLEMENT,VISIBLE", "CLOSED,VISIBLE",
            "EVALUATING_WINNER,BLIND", "CONFIRMING_LEDGER,BLIND", "CREDITING_ITEM,BLIND",
            "RELEASING_LOSERS,BLIND", "FAILED_SETTLEMENT,BLIND", "CLOSED,BLIND"})
    @DisplayName("every resolved state preserves D4 privacy in visible and blind auctions")
    void resolvedStates_should_preserveRolePrivacy(AuctionStatus state, AuctionMode mode) throws Exception {
        move(state);
        if (mode == AuctionMode.BLIND) {
            jdbc.update("update auctions set mode = 'BLIND', final_phase_minutes = null, min_increment = null "
                    + "where id = ?", auction.getId());
        }
        // A released loser must retain the result after Accounting confirms the release.
        jdbc.update("update auction_bids set status = 'RELEASED' where id = ?", loserBid);
        for (String[] viewer : new String[][] {{WINNER, STUDENT}, {LOSER, STUDENT}, {OTHER, STUDENT},
                {TestUsers.id("prof-1"), "PROFESSOR"}, {TestUsers.id("gestor-1"), "GESTOR"}, {TestUsers.id("admin-1"), "ADMIN"}}) {
            String body = detailAs(viewer[0], viewer[1]).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> keys = resultKeys(body);
            if (WINNER.equals(viewer[0])) {
                assertThat(keys).containsExactlyInAnyOrder("state", "outcome", "final_amount", "charge_status",
                        "delivery_status");
            } else if (LOSER.equals(viewer[0])) {
                assertThat(keys).containsExactlyInAnyOrder("state", "outcome", "release_status");
            } else if (OTHER.equals(viewer[0])) {
                assertThat(keys).containsExactly("state");
            } else {
                assertThat(keys).containsExactlyInAnyOrder("state", "winner_bid_id", "winner_student_id",
                        "final_amount", "steps");
                JsonNode result = JsonMapper.builder().build().readTree(body).path("result");
                result.path("steps").forEach(step -> assertThat(step.propertyNames())
                        .containsExactlyInAnyOrder("step_type", "status"));
            }
            assertNoInternals(body);
        }
    }

    @Test
    @DisplayName("repeated reads are identical and leave the stored rows untouched")
    void repeatedReads_should_beIdenticalAndReadOnly() throws Exception {
        move(AuctionStatus.RELEASING_LOSERS);
        Map<String, Object> before = rows();

        for (String[] viewer : new String[][] {{WINNER, STUDENT}, {LOSER, STUDENT}, {TestUsers.id("prof-1"), "PROFESSOR"}}) {
            String first = detailAs(viewer[0], viewer[1]).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString();
            String second = detailAs(viewer[0], viewer[1]).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString();
            assertThat(second).isEqualTo(first);
        }
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    @DisplayName("401 without a gateway identity")
    void anonymous_should_beUnauthorized() throws Exception {
        mvc.perform(get(BASE_URL + auction.getId() + "/detail")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("403 for a student who is not a member of the cohort")
    void nonMember_should_beForbidden() throws Exception {
        move(AuctionStatus.CLOSED);
        doThrow(new StudentNotEnrolledException(TestUsers.id("student-x"), COURSE_ID)).when(memberships)
                .requireStudent(any(), any());

        detailAs(TestUsers.id("student-x"), STUDENT).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"))
                .andExpect(jsonPath("$.result").doesNotExist());
    }

    @Test
    @DisplayName("403 keeps applying to an archived cohort: the result is not readable there")
    void archivedCohort_should_stayForbidden() throws Exception {
        move(AuctionStatus.CLOSED);
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());

        detailAs(WINNER, STUDENT).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
    }

    @Test
    @DisplayName("404 for an unknown auction")
    void unknown_should_beNotFound() throws Exception {
        mvc.perform(get(BASE_URL + UUID.randomUUID() + "/detail")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, WINNER)
                        .header(IdentityHeaders.USER_ROLES, STUDENT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    /**
     * Reads the detail route as one identity.
     *
     * @param userId gateway identity
     * @param roles  gateway roles header
     * @return the pending result
     */
    private ResultActions detailAs(String userId, String roles) throws Exception {
        return mvc.perform(get(BASE_URL + auction.getId() + "/detail")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    /**
     * Moves the stored auction to a state, as the closure and settlement jobs would.
     *
     * @param state target lifecycle state
     */
    private void move(AuctionStatus state) {
        jdbc.update("update auctions set status = ? where id = ?", state.name(), auction.getId());
    }

    /**
     * Inserts one bid of the auction with a hold id that must never be exposed.
     *
     * @param studentId bidding student
     * @param amount    held amount
     * @param status    bid state
     * @param holdId    hold identifier
     * @return the bid id
     */
    private Long bid(String studentId, String amount, AuctionBidStatus status, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal(amount));
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bids.saveAndFlush(bid).getId();
    }

    /**
     * Registers one settlement step with a hold id that must never be exposed.
     *
     * @param type   kind of step
     * @param bidId  bid the step settles
     * @param status stored step status
     */
    private void step(AuctionSettlementStepType type, Long bidId, AuctionSettlementStepStatus status) {
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(TestOrganizations.ORG_A, auction.getId(), type, bidId,
                "hld-secret-" + bidId, LocalDateTime.parse("2026-10-23T11:00:02")));
        setStatus(type, bidId, status);
    }

    /**
     * Overwrites the stored status of one step, as a settlement worker would.
     *
     * @param type   kind of step
     * @param bidId  bid the step settles
     * @param status new stored status
     */
    private void setStatus(AuctionSettlementStepType type, Long bidId, AuctionSettlementStepStatus status) {
        jdbc.update("update auction_settlement_steps set status = ? where auction_id = ? and step_type = ? "
                + "and bid_id = ?", status.name(), auction.getId(), type.name(), bidId);
    }

    /**
     * Maps a stored step status to the public one.
     *
     * @param status stored status
     * @return public status name
     */
    private static String publicStatus(AuctionSettlementStepStatus status) {
        return status == AuctionSettlementStepStatus.IN_FLIGHT ? "IN_PROGRESS" : status.name();
    }

    /**
     * Lists the keys of the result block.
     *
     * @param body response body
     * @return the property names of {@code result}
     */
    private static List<String> resultKeys(String body) {
        return JsonMapper.builder().build().readTree(body).path("result").propertyNames().stream().toList();
    }

    /**
     * Fails when the body leaks a hold id or a Kafka event field.
     *
     * @param body response body
     */
    private static void assertNoInternals(String body) {
        JsonNode json = JsonMapper.builder().build().readTree(body);
        assertThat(json.path("result").toString()).doesNotContain("hld-secret", "hold", "event", "attempt",
                "last_error");
    }

    /**
     * Reads the stored state of the auction, its resolution and its steps.
     *
     * @return the persisted columns, to compare before and after reading
     */
    private Map<String, Object> rows() {
        Map<String, Object> rows = new LinkedHashMap<>();
        rows.put("auction", jdbc.queryForMap("select status, version, updated_at from auctions where id = ?",
                auction.getId()));
        rows.put("steps", jdbc.queryForList("select id, status, attempts, version, updated_at "
                + "from auction_settlement_steps where auction_id = ? order by id", auction.getId()));
        rows.put("resolution", jdbc.queryForMap("select winning_bid_id, settlement_registered_at "
                + "from auction_winner_resolutions where auction_id = ?", auction.getId()));
        return rows;
    }
}
