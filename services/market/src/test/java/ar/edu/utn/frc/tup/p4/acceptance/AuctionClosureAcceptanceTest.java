package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionClosureMetrics;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionNoticePublisherImpl;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-to-H2 acceptance of the closing of expired auctions with a controlled
 * clock (US-8397, Task-8417): an auction is launched through the existing
 * route, the clock moves past its end and one closing sweep runs.
 */
@SpringBootTest
@DisplayName("Closing of expired auctions with a controlled clock (Task-8417)")
class AuctionClosureAcceptanceTest {

    private static final String COURSE_ID = "T8417_CLOSURE";
    private static final String URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String TEMPLATE_ID = "t8417-shield";
    private static final LocalDateTime LAUNCH = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final int DURATION = 60;
    private static final LocalDateTime END = LAUNCH.plusMinutes(DURATION);

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private MeterRegistry registry;

    private MockMvc mvc;
    private Long templateKey;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        at(LAUNCH);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        templateKey = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        bids.deleteAll(bids.findAll().stream().filter(bid -> COURSE_ID.equals(bid.getCourseId())).toList());
        auctions.deleteAll(courseAuctions());
        templates.deleteById(templateKey);
    }

    @Test
    void expiredAuctionWithoutBids_should_beMarkedDeserted_withItsClosingMoment_and_leaveTheOpenListing()
            throws Exception {
        UUID id = launch();
        long outboxBefore = outbox.count();
        double desertedBefore = processed(AuctionClosureMetrics.Result.DESERTED);
        LocalDateTime closing = END.plusSeconds(20);
        at(closing);

        closure.closeExpiredAuctions();

        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(stored.getClosedAt()).isEqualTo(closing);
        assertThat(stored.getEndsAt()).isEqualTo(END);
        assertThat(outbox.count()).as("only the final notice is emitted, without an Accounting command")
                .isEqualTo(outboxBefore + 1);
        assertThat(outbox.findById(AuctionNoticePublisherImpl.eventIdOf("AUCTION_CLOSED:" + id))
                .orElseThrow().getPayload()).contains("\"AUCTION_CLOSED\"", "\"DESERTED\"");
        assertThat(processed(AuctionClosureMetrics.Result.DESERTED)).isEqualTo(desertedBefore + 1);
        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID", "WINNING"})
    void expiredAuctionWithAConfirmedBid_should_moveToWinnerEvaluation(AuctionBidStatus confirmed)
            throws Exception {
        UUID id = launch();
        bid(id, "student-pending", AuctionBidStatus.HOLD_REQUESTED);
        bid(id, "student-confirmed", confirmed);
        long outboxBefore = outbox.count();
        at(END);

        closure.closeExpiredAuctions();

        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(stored.getClosedAt()).isEqualTo(END);
        assertThat(outbox.count()).isEqualTo(outboxBefore);
    }

    @Test
    void expiredAuctionWithOnlyUnconfirmedBids_should_beMarkedDeserted() throws Exception {
        UUID id = launch();
        bid(id, "student-pending", AuctionBidStatus.HOLD_REQUESTED);
        bid(id, "student-released", AuctionBidStatus.RELEASED);
        bid(id, "student-rejected", AuctionBidStatus.REJECTED);
        at(END.plusMinutes(1));

        closure.closeExpiredAuctions();

        assertThat(auctions.findById(id).orElseThrow().getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
    }

    @Test
    void auctionStillRunning_should_stayOpen_untilItsEndIsReached() throws Exception {
        UUID id = launch();
        AuctionEntity before = auctions.findById(id).orElseThrow();
        at(END.minusNanos(1000));

        closure.closeExpiredAuctions();

        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.getClosedAt()).isNull();
        assertThat(stored.getVersion()).isEqualTo(before.getVersion());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "CANCELLED"})
    void auctionThatIsNotOpen_should_beLeftUntouched_evenWithItsEndPassed(AuctionStatus status) {
        AuctionEntity stored = notOpen(status);
        at(END.plusDays(1));

        closure.closeExpiredAuctions();

        AuctionEntity reloaded = auctions.findById(stored.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(status);
        assertThat(reloaded.getClosedAt()).isNull();
        assertThat(reloaded.getVersion()).isEqualTo(stored.getVersion());
    }

    @Test
    void professorCancellationBeforeTheSweep_should_win_overTheClosing() throws Exception {
        UUID id = launch();
        at(END.plusMinutes(1));
        long version = auctions.findById(id).orElseThrow().getVersion();
        mvc.perform(post(URL + "/" + id + "/cancel").header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + version + "}"))
                .andExpect(status().isOk());
        double skippedBefore = processed(AuctionClosureMetrics.Result.SKIPPED)
                + processed(AuctionClosureMetrics.Result.CONFLICT);

        closure.closeExpiredAuctions();

        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(stored.getClosedAt()).isNull();
        assertThat(stored.getVersion()).isEqualTo(version + 1);
        assertThat(processed(AuctionClosureMetrics.Result.SKIPPED)
                + processed(AuctionClosureMetrics.Result.CONFLICT)).isEqualTo(skippedBefore);
    }

    @Test
    void repeatedSweeps_should_changeTheStateOnce() throws Exception {
        UUID id = launch();
        long version = auctions.findById(id).orElseThrow().getVersion();
        LocalDateTime closing = END.plusSeconds(1);
        at(closing);

        closure.closeExpiredAuctions();
        at(closing.plusMinutes(5));
        closure.closeExpiredAuctions();

        AuctionEntity stored = auctions.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(stored.getVersion()).isEqualTo(version + 1);
        assertThat(stored.getClosedAt()).isEqualTo(closing);
    }

    @Test
    void sweepAfterADowntime_should_closeWhatExpiredMeanwhile_and_timeTheLagFromTheEnd() throws Exception {
        UUID first = launch();
        UUID second = launch();
        Timer lag = registry.get(AuctionClosureMetrics.LAG_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, AuctionClosureMetrics.Result.DESERTED.name()).timer();
        long timedBefore = lag.count();
        double secondsBefore = lag.totalTime(TimeUnit.SECONDS);
        at(END.plusHours(3));

        closure.closeExpiredAuctions();

        assertThat(List.of(first, second)).allSatisfy(id -> assertThat(auctions.findById(id).orElseThrow()
                .getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED));
        assertThat(lag.count()).isEqualTo(timedBefore + 2);
        assertThat(lag.totalTime(TimeUnit.SECONDS) - secondsBefore).isEqualTo(2 * 3 * 3600.0);
    }

    private void at(LocalDateTime now) {
        when(clock.instant()).thenReturn(now.toInstant(ZoneOffset.UTC));
    }

    private double processed(AuctionClosureMetrics.Result result) {
        return registry.get(AuctionClosureMetrics.PROCESSED_METRIC)
                .tag(AuctionClosureMetrics.OUTCOME_TAG, result.name()).counter().count();
    }

    private UUID launch() throws Exception {
        List<UUID> before = courseAuctions().stream().map(AuctionEntity::getId).toList();
        mvc.perform(post(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"" + TEMPLATE_ID + "\"},\"mode\":\"VISIBLE\""
                                + ",\"duration_minutes\":" + DURATION + ",\"final_phase_minutes\":5}"))
                .andExpect(status().isCreated());
        AuctionEntity launched = courseAuctions().stream()
                .filter(auction -> !before.contains(auction.getId())).findFirst().orElseThrow();
        assertThat(launched.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(launched.getEndsAt()).isEqualTo(END);
        return launched.getId();
    }

    private void bid(UUID auctionId, String studentId, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auctions.findById(auctionId).orElseThrow(), studentId,
                BigDecimal.TEN);
        bid.setStatus(status);
        bids.saveAndFlush(bid);
    }

    private AuctionEntity notOpen(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId(COURSE_ID);
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE_ID)
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).build());
        auction.setEndsAt(END);
        if (status == AuctionStatus.SCHEDULED) {
            auction.schedule(LAUNCH);
        } else if (status == AuctionStatus.CANCELLED) {
            auction.transitionTo(AuctionStatus.CANCELLED);
        }
        return auctions.saveAndFlush(auction);
    }

    private List<AuctionEntity> courseAuctions() {
        return auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
    }
}
