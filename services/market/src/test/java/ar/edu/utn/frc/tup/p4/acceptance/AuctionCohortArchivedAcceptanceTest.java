package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code COURSE_COHORT_ARCHIVED} cancels the draft, scheduled and open auctions
 * of the cohort (US-8398 T02, Task-8421: CA2, CA4, CA6; issue #357), and ends
 * its settling auctions by what happened first (Task #14266).
 */
@SpringBootTest
@SuppressWarnings({"PMD.TooManyMethods", "PMD.ExcessiveImports"})
@DisplayName("Archived cohort cancels its auctions and releases each bidder once (US-8398 T02, issue #357)")
class AuctionCohortArchivedAcceptanceTest {

    private static final UUID COHORT_ID = UUID.fromString("84210000-0000-4000-8000-000000000001");
    private static final UUID OTHER_COHORT_ID = UUID.fromString("84210000-0000-4000-8000-000000000002");
    private static final String COURSE_ID = COHORT_ID.toString();
    private static final String OTHER_COURSE_ID = OTHER_COHORT_ID.toString();
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;

    @Autowired private CoursesEventHandler coursesEvents;
    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private AuctionNoticeRepository notices;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        List<AuctionEntity> mine = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .toList();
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
    void archivedCohortCancelsItsOpenAuctionsAndReleasesEachGrantedHold() {
        AuctionEntity first = auctions.saveAndFlush(open(COURSE_ID));
        AuctionEntity second = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity firstActive = bid(first, "student-a", AuctionBidStatus.ACTIVE, "t8421-hold-1a");
        AuctionBidEntity firstOutbid = bid(first, "student-b", AuctionBidStatus.OUTBID, "t8421-hold-1b");
        AuctionBidEntity firstInFlight = bid(first, "student-c", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidEntity secondActive = bid(second, "student-a", AuctionBidStatus.ACTIVE, "t8421-hold-2a");

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(first)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(statusOf(second)).isEqualTo(AuctionStatus.CANCELLED);
        List<OutboxEventEntity> releases = releasesOf(firstActive, firstOutbid, firstInFlight, secondActive);
        assertThat(releases).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(firstActive.getId(), firstOutbid.getId(), secondActive.getId());
        for (OutboxEventEntity row : releases) {
            JsonNode payload = JSON.readTree(row.getPayload()).path("payload");
            assertThat(payload.path("release_reason").asText()).isEqualTo("AUCTION_CANCELLED");
        }
    }

    @Test
    void draftsAndScheduledAreCancelledSilentlyAndOtherCohortsAreLeftAsTheyAre() {
        AuctionEntity draft = auctions.saveAndFlush(draft(COURSE_ID));
        AuctionEntity scheduled = draft(COURSE_ID);
        scheduled.schedule(START);
        scheduled = auctions.saveAndFlush(scheduled);
        AuctionEntity settling = open(COURSE_ID);
        settling.transitionTo(AuctionStatus.EVALUATING_WINNER);
        settling = auctions.saveAndFlush(settling);
        AuctionBidEntity settlingBid = bid(settling, "student-b", AuctionBidStatus.WINNING, "t357-hold-settling");
        AuctionEntity foreign = auctions.saveAndFlush(open(OTHER_COURSE_ID));
        AuctionBidEntity foreignBid = bid(foreign, "student-a", AuctionBidStatus.ACTIVE, "t8421-hold-other");

        archive(COHORT_ID, UUID.randomUUID());

        // Issue #357: drafts and scheduled auctions are cancelled, with no notice since they never opened
        assertThat(statusOf(draft)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(statusOf(scheduled)).isEqualTo(AuctionStatus.CANCELLED);
        Set<UUID> silent = Set.of(draft.getId(), scheduled.getId());
        assertThat(notices.findAll()).noneMatch(notice -> silent.contains(notice.getAuctionId()));
        // Task #14266: an auction whose winner was not charged yet is cancelled and its bids released
        assertThat(statusOf(settling)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(releasesOf(settlingBid)).hasSize(1);
        assertThat(statusOf(foreign)).isEqualTo(AuctionStatus.OPEN);
        assertThat(releasesOf(foreignBid)).isEmpty();
    }

    @Test
    void repeatedArchiveReleasesEachHoldOnlyOnce() {
        AuctionEntity auction = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(auction, "student-a", AuctionBidStatus.ACTIVE, "t8421-hold-rep");
        UUID eventId = UUID.randomUUID();

        archive(COHORT_ID, eventId);
        archive(COHORT_ID, eventId);
        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(auction)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(releasesOf(active)).hasSize(1);
    }

    @Test
    void archiveIsProcessedEvenThoughTheMarketIsDisabledAndALateProfessorCancelConflicts() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
        AuctionEntity auction = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(auction, "student-a", AuctionBidStatus.ACTIVE, "t8421-hold-gate");

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(auction)).isEqualTo(AuctionStatus.CANCELLED);
        mvc.perform(post("/api/market/courses/" + COURSE_ID + "/auctions/" + auction.getId() + "/cancel")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + auction.getVersion() + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
        assertThat(releasesOf(active)).hasSize(1);
    }

    @Test
    void openAuctionWithoutBidsIsCancelledAndAnnouncedOnceEvenIfArchivedAgain() {
        AuctionEntity auction = auctions.saveAndFlush(open(COURSE_ID));

        archive(COHORT_ID, UUID.randomUUID());
        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(auction)).isEqualTo(AuctionStatus.CANCELLED);
        // An auction that was open is announced, unlike drafts and scheduled ones
        assertThat(noticesOf(auction)).extracting(AuctionNoticeEntity::getEventType)
                .containsExactly(AuctionNoticeType.AUCTION_CANCELLED);
    }

    @Test
    void draftAndScheduledAuctionsAreCancelledWithoutAnyRelease() {
        AuctionEntity draft = auctions.saveAndFlush(draft(COURSE_ID));
        AuctionEntity scheduled = draft(COURSE_ID);
        scheduled.schedule(START);
        scheduled = auctions.saveAndFlush(scheduled);
        long releasesBefore = auctionBidReleases();

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(draft)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(statusOf(scheduled)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(auctionBidReleases()).isEqualTo(releasesBefore);
    }

    @Test
    void cancelledScheduledAuctionIsNoLongerDueToOpen() {
        AuctionEntity scheduled = draft(COURSE_ID);
        scheduled.schedule(START);
        scheduled = auctions.saveAndFlush(scheduled);
        LocalDateTime now = LocalDateTime.now();
        UUID scheduledId = scheduled.getId();
        assertThat(auctions.findDueScheduled(now)).extracting(AuctionEntity::getId).contains(scheduledId);

        archive(COHORT_ID, UUID.randomUUID());

        // Before #357 it stayed SCHEDULED forever: the opening job kept finding it due
        assertThat(auctions.findDueScheduled(now)).extracting(AuctionEntity::getId).doesNotContain(scheduledId);
        assertThat(statusOf(scheduled)).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    void archiveFromAnotherOrganizationIsRejectedAndChangesNothing() {
        AuctionEntity open = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(open, "student-a", AuctionBidStatus.ACTIVE, "t357-hold-org-b");
        AuctionEntity draft = auctions.saveAndFlush(draft(COURSE_ID));

        assertThatThrownBy(() -> archive(COHORT_ID, TestOrganizations.ORG_B, UUID.randomUUID()))
                .isInstanceOf(MalformedEventException.class);

        assertThat(statusOf(open)).isEqualTo(AuctionStatus.OPEN);
        assertThat(statusOf(draft)).isEqualTo(AuctionStatus.DRAFT);
        assertThat(releasesOf(active)).isEmpty();
        assertThat(noticesOf(open)).isEmpty();
    }

    @Test
    void archivingAnotherCohortLeavesThisCohortUntouched() {
        AuctionEntity open = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(open, "student-a", AuctionBidStatus.ACTIVE, "t357-hold-untouched");
        AuctionEntity draft = auctions.saveAndFlush(draft(COURSE_ID));

        archive(OTHER_COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(open)).isEqualTo(AuctionStatus.OPEN);
        assertThat(statusOf(draft)).isEqualTo(AuctionStatus.DRAFT);
        assertThat(releasesOf(active)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"CREDITING_ITEM", "RELEASING_LOSERS", "CLOSED",
            "MARKED_DESERTED", "CANCELLED"})
    void auctionsWhoseChargeWonAndTerminalAuctionsAreLeftAsTheyAre(AuctionStatus status) {
        AuctionEntity auction = open(COURSE_ID);
        auction.setStatus(status);
        auction = auctions.saveAndFlush(auction);
        AuctionBidEntity winning = bid(auction, "student-a", AuctionBidStatus.WINNING, "t357-hold-" + status);

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(auction)).isEqualTo(status);
        assertThat(releasesOf(winning)).isEmpty();
        assertThat(noticesOf(auction)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "FAILED_SETTLEMENT"})
    void settlingAuctionWithoutAConfirmedChargeIsCancelledReleasedAndAnnounced(AuctionStatus status) {
        AuctionEntity auction = open(COURSE_ID);
        auction.setStatus(status);
        auction = auctions.saveAndFlush(auction);
        AuctionBidEntity winning = bid(auction, "student-a", AuctionBidStatus.WINNING, "t14266-hold-" + status);
        AuctionBidEntity outbid = bid(auction, "student-b", AuctionBidStatus.OUTBID, "t14266-hold-lost-" + status);

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(auction)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(releasesOf(winning, outbid)).hasSize(2);
        assertThat(noticesOf(auction)).extracting(AuctionNoticeEntity::getEventType)
                .containsExactly(AuctionNoticeType.AUCTION_CANCELLED);
    }

    @Test
    void auctionWithItsChargeInFlightIsFlaggedAndLeftWaitingForTheAnswer() {
        AuctionEntity auction = open(COURSE_ID);
        auction.setStatus(AuctionStatus.CONFIRMING_LEDGER);
        auction = auctions.saveAndFlush(auction);
        AuctionBidEntity winning = bid(auction, "student-a", AuctionBidStatus.WINNING, "t14266-hold-in-flight");

        archive(COHORT_ID, UUID.randomUUID());

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(stored.isCancelPending()).isTrue();
        assertThat(releasesOf(winning)).isEmpty();
        assertThat(noticesOf(auction)).isEmpty();
    }

    @Test
    void eachReleaseIsKeyedByTheBidderAccountAndCarriesItsHold() {
        AuctionEntity auction = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(auction, "student-a", AuctionBidStatus.ACTIVE, "t357-hold-key-a");
        AuctionBidEntity outbid = bid(auction, "student-b", AuctionBidStatus.OUTBID, "t357-hold-key-b");

        archive(COHORT_ID, UUID.randomUUID());

        OutboxEventEntity activeRelease = releasesOf(active).get(0);
        OutboxEventEntity outbidRelease = releasesOf(outbid).get(0);
        assertThat(activeRelease.getMessageKey()).isEqualTo(SagaRouting.auctionBid(active.getId(), "student-a",
                COURSE_ID, TestOrganizations.ORG_A).messageKey());
        assertThat(outbidRelease.getMessageKey()).isEqualTo(SagaRouting.auctionBid(outbid.getId(), "student-b",
                COURSE_ID, TestOrganizations.ORG_A).messageKey());
        assertThat(activeRelease.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
        assertThat(JSON.readTree(activeRelease.getPayload()).path("payload").path("hold_id").asText())
                .isEqualTo("t357-hold-key-a");
        assertThat(JSON.readTree(outbidRelease.getPayload()).path("payload").path("hold_id").asText())
                .isEqualTo("t357-hold-key-b");
    }

    @Test
    void bidsWithoutAGrantedHoldAreNotReleased() {
        AuctionEntity auction = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity requested = bid(auction, "student-a", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidEntity granted = bid(auction, "student-b", AuctionBidStatus.ACTIVE, "t357-hold-granted");

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(releasesOf(requested)).isEmpty();
        assertThat(releasesOf(granted)).hasSize(1);
    }

    @Test
    void mixedCohortCancelsEveryPendingAuctionAndReleasesOnlyTheOpenOne() {
        AuctionEntity draft = auctions.saveAndFlush(draft(COURSE_ID));
        AuctionEntity scheduled = draft(COURSE_ID);
        scheduled.schedule(START);
        scheduled = auctions.saveAndFlush(scheduled);
        AuctionEntity open = auctions.saveAndFlush(open(COURSE_ID));
        AuctionBidEntity active = bid(open, "student-a", AuctionBidStatus.ACTIVE, "t357-hold-mixed");

        archive(COHORT_ID, UUID.randomUUID());

        assertThat(List.of(statusOf(draft), statusOf(scheduled), statusOf(open)))
                .containsOnly(AuctionStatus.CANCELLED);
        assertThat(releasesOf(active)).hasSize(1);
        assertThat(noticesOf(open)).hasSize(1);
        assertThat(noticesOf(draft)).isEmpty();
        assertThat(noticesOf(scheduled)).isEmpty();
    }

    private void archive(UUID cohortId, UUID eventId) {
        archive(cohortId, TestOrganizations.ORG_A, eventId);
    }

    private void archive(UUID cohortId, UUID organizationId, UUID eventId) {
        CourseCohortArchivedDto payload = new CourseCohortArchivedDto(cohortId, UUID.randomUUID(),
                Instant.parse("2026-10-21T12:00:00Z"));
        coursesEvents.handle(new EventEnvelope<>(eventId, CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED, 1,
                Instant.now(), "course-service", payload).withOrganization(organizationId));
    }

    private List<AuctionNoticeEntity> noticesOf(AuctionEntity auction) {
        return notices.findAll().stream().filter(notice -> auction.getId().equals(notice.getAuctionId())).toList();
    }

    private long auctionBidReleases() {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())
                        && OutboxBankHoldClient.EVENT_TYPE_RELEASE.equals(row.getEventType()))
                .count();
    }

    private AuctionStatus statusOf(AuctionEntity auction) {
        return auctions.findById(auction.getId()).orElseThrow().getStatus();
    }

    private List<OutboxEventEntity> releasesOf(AuctionBidEntity... bidsToCheck) {
        List<OutboxEventEntity> rows = new ArrayList<>();
        for (AuctionBidEntity bid : bidsToCheck) {
            outbox.findByAggregateIdAndEventType(bid.getId(), OutboxBankHoldClient.EVENT_TYPE_RELEASE).stream()
                    .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                    .forEach(rows::add);
        }
        return rows;
    }

    private static AuctionEntity open(String courseId) {
        AuctionEntity auction = draft(courseId);
        auction.schedule(START);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(START);
        auction.setEndsAt(START.plusMinutes(120));
        return auction;
    }

    private static AuctionEntity draft(String courseId) {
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
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8421-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false).build());
        return auction;
    }

    private AuctionBidEntity bid(AuctionEntity auction, String studentId, AuctionBidStatus status, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, BigDecimal.TEN);
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bids.saveAndFlush(bid);
    }
}
