package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the manual close of an open auction by staff (US-8397). */
@SpringBootTest
@DisplayName("Manual auction close by staff (US-8397)")
class AuctionManualCloseAcceptanceTest {

    private static final String COURSE_ID = "US8397_MANUAL_CLOSE";
    private static final String OTHER_COURSE_ID = "US8397_MANUAL_CLOSE_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 30);
    private static final LocalDateTime STARTS = NOW.minusMinutes(30);
    private static final LocalDateTime ENDS = NOW.plusMinutes(90);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionClosureService closure;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        attempts.deleteAll(attempts.findAll().stream()
                .filter(a -> auctions.findById(a.getAuctionId())
                        .map(auction -> COURSE_ID.equals(auction.getCourseId())).orElse(false)).toList());
        bids.deleteAll(bids.findAll().stream()
                .filter(bid -> COURSE_ID.equals(bid.getCourseId())).toList());
        auctions.deleteAll(auctions.findAll().stream()
                .filter(a -> COURSE_ID.equals(a.getCourseId()) || OTHER_COURSE_ID.equals(a.getCourseId()))
                .toList());
    }

    @Test
    void close_should_moveToWinnerEvaluation_when_aBidIsConfirmed_ignoringPendingOnes() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        bid(open, "student-1", AuctionBidStatus.ACTIVE);
        bid(open, "student-2", AuctionBidStatus.HOLD_REQUESTED);

        close(open.getId(), "{\"version\":" + open.getVersion() + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(open.getId().toString()))
                .andExpect(jsonPath("$.status").value("EVALUATING_WINNER"))
                .andExpect(jsonPath("$.ends_at").value("2026-10-25T11:00:00"))
                .andExpect(jsonPath("$.version").value(open.getVersion() + 1));
        AuctionEntity stored = auctions.findById(open.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(stored.getClosedAt()).isEqualTo(NOW);
        assertThat(stored.getEndsAt()).isEqualTo(ENDS);
    }

    @Test
    void close_should_markDeserted_when_noBidIsConfirmed() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        bid(open, "student-2", AuctionBidStatus.HOLD_REQUESTED);

        close(open.getId(), "{\"version\":" + open.getVersion() + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MARKED_DESERTED"));
        assertThat(auctions.findById(open.getId()).orElseThrow().getClosedAt()).isEqualTo(NOW);
    }

    @Test
    void close_should_conflictWithoutChanges_when_aBidRequestIsStillPending() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        bid(open, "student-1", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity pending = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                TestOrganizations.ORG_A, open.getId(), "student-1", BigDecimal.valueOf(20), "key-1", "a".repeat(64)));

        close(open.getId(), "{\"version\":" + open.getVersion() + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_CLOSE_PENDING_BIDS"));
        AuctionEntity stored = auctions.findById(open.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.getVersion()).isEqualTo(open.getVersion());

        pending.reject();
        attempts.saveAndFlush(pending);
        close(open.getId(), "{\"version\":" + open.getVersion() + "}").andExpect(status().isOk());
    }

    @Test
    void close_should_leaveNothingForTheExpirySweep() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        close(open.getId(), "{\"version\":" + open.getVersion() + "}").andExpect(status().isOk());
        when(clock.instant()).thenReturn(ENDS.plusMinutes(1).toInstant(ZoneOffset.UTC));
        long version = auctions.findById(open.getId()).orElseThrow().getVersion();

        closure.closeExpiredAuctions();

        assertThat(auctions.findById(open.getId()).orElseThrow().getVersion()).isEqualTo(version);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "CANCELLED", "EVALUATING_WINNER",
            "MARKED_DESERTED"})
    void close_should_conflict_when_theAuctionIsNotOpen(AuctionStatus current) throws Exception {
        AuctionEntity stored = auctions.saveAndFlush(auction(COURSE_ID, current));

        close(stored.getId(), "{\"version\":" + stored.getVersion() + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_STATE_CONFLICT"));
        assertThat(auctions.findById(stored.getId()).orElseThrow().getStatus()).isEqualTo(current);
    }

    @Test
    void close_should_conflict_when_theVersionIsStale() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));

        close(open.getId(), "{\"version\":" + (open.getVersion() + 1) + "}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_VERSION_CONFLICT"));
        assertThat(auctions.findById(open.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void close_should_conflict_on_aSecondCall() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        String body = "{\"version\":" + open.getVersion() + "}";

        close(open.getId(), body).andExpect(status().isOk());
        close(open.getId(), body).andExpect(status().isConflict());
    }

    @Test
    void close_should_requireVersion_andRejectUnknownFields() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));

        close(open.getId(), "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"));
        close(open.getId(), "{\"version\":" + open.getVersion() + ",\"status\":\"CLOSED\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("status"));
        assertThat(auctions.findById(open.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void close_should_answerNotFound_forAnotherCourse() throws Exception {
        AuctionEntity foreign = auctions.saveAndFlush(auction(OTHER_COURSE_ID, AuctionStatus.OPEN));

        close(foreign.getId(), "{\"version\":" + foreign.getVersion() + "}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        assertThat(auctions.findById(foreign.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void close_should_forbidReadOnlyProfessor_andStudent_andRequireIdentity() throws Exception {
        AuctionEntity open = auctions.saveAndFlush(auction(COURSE_ID, AuctionStatus.OPEN));
        String body = "{\"version\":" + open.getVersion() + "}";
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());

        close(open.getId(), body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        mvc.perform(post(BASE_URL + open.getId() + "/close").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE_URL + open.getId() + "/close").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThat(auctions.findById(open.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    private ResultActions close(UUID id, String body) throws Exception {
        return mvc.perform(post(BASE_URL + id + "/close").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-2"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void bid(AuctionEntity auction, String student, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, BigDecimal.TEN);
        bid.setStatus(status);
        bids.saveAndFlush(bid);
    }

    private static AuctionEntity auction(String courseId, AuctionStatus target) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("us8397-shield")
                .itemType(ItemType.SHIELD).itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        if (target != AuctionStatus.DRAFT) {
            auction.schedule(STARTS);
        }
        if (target == AuctionStatus.CANCELLED) {
            auction.transitionTo(AuctionStatus.CANCELLED);
        } else if (target != AuctionStatus.SCHEDULED && target != AuctionStatus.DRAFT) {
            auction.transitionTo(AuctionStatus.OPEN);
            auction.setStartsAt(STARTS);
            auction.setEndsAt(ENDS);
            if (target != AuctionStatus.OPEN) {
                auction.transitionTo(target);
            }
        }
        return auction;
    }
}
