package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.StudentUnenrolledDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.listeners.AuctionBidHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * {@code STUDENT_UNENROLLED} withdraws only the student's bids from the open
 * auctions of the cohort, which go on for the others (US-8398 T03, Task-8422:
 * CA3, CA4, CA5). Mercado requests no release, because Accounting releases the
 * holds itself with {@code ACCOUNT_DEACTIVATED} ({@code tpi-market#200}), and
 * excludes the student only where it took part (Q-032, option 1). The
 * visible standings are refreshed, so the best remaining bid becomes active.
 */
@SpringBootTest
@DisplayName("Student unenrollment withdraws only the student's bids and the auction goes on (US-8398 T03)")
class AuctionStudentUnenrolledAcceptanceTest {

    private static final UUID COHORT_ID = UUID.fromString("84220000-0000-4000-8000-000000000001");
    private static final UUID OTHER_COHORT_ID = UUID.fromString("84220000-0000-4000-8000-000000000002");
    private static final String COURSE_ID = COHORT_ID.toString();
    private static final String OTHER_COURSE_ID = OTHER_COHORT_ID.toString();
    private static final UUID LEAVING_ID = UUID.fromString("84220000-0000-4000-8000-0000000000aa");
    private static final String LEAVING = LEAVING_ID.toString();
    private static final String STAYING = "84220000-0000-4000-8000-0000000000bb";
    private static final Instant UNENROLLED_AT = Instant.parse("2026-10-22T03:00:00Z");
    private static final String FINGERPRINT = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff";
    private static final LocalDateTime START = LocalDateTime.of(2099, 1, 1, 9, 0);

    @MockitoBean private PurchaseValidationService purchaseValidation;
    @MockitoBean private Clock clock;

    @Autowired private CoursesEventHandler coursesEvents;
    @Autowired private AuctionBidService bidService;
    @Autowired private AuctionBidHoldEventHandler holdAnswers;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidExclusionRepository exclusions;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JdbcTemplate jdbc;

    private final List<UUID> seeded = new ArrayList<>();

    @BeforeEach
    void setClock() {
        when(clock.instant()).thenReturn(START.plusMinutes(30).toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        for (UUID id : seeded) {
            jdbc.update("delete from outbox_events where aggregate_type = 'AUCTION_BID' and aggregate_id in "
                    + "(select id from auction_bids where auction_id = ?)", id);
            jdbc.update("delete from auction_bid_attempts where auction_id = ?", id);
            jdbc.update("delete from auction_bid_exclusions where auction_id = ?", id);
            jdbc.update("delete from auction_bids where auction_id = ?", id);
            jdbc.update("delete from auctions where id = ?", id);
        }
    }

    @Test
    void unenrollmentWithdrawsOnlyTheStudentsBidsAndTheAuctionsStayOpen() {
        AuctionEntity first = seedOpen(COURSE_ID);
        AuctionEntity second = seedOpen(COURSE_ID);
        AuctionEntity untouched = seedOpen(COURSE_ID);
        AuctionBidEntity leavingFirst = bid(first, LEAVING, AuctionBidStatus.ACTIVE, "t8422-hold-1a");
        AuctionBidEntity stayingFirst = bid(first, STAYING, AuctionBidStatus.OUTBID, "t8422-hold-1b");
        AuctionBidEntity leavingSecond = bid(second, LEAVING, AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidEntity stayingUntouched = bid(untouched, STAYING, AuctionBidStatus.ACTIVE, "t8422-hold-3b");
        Long firstVersion = first.getVersion();

        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());

        assertThat(List.of(first, second, untouched)).extracting(this::statusOf)
                .containsOnly(AuctionStatus.OPEN);
        assertThat(auctions.findById(first.getId()).orElseThrow().getVersion()).isEqualTo(firstVersion);
        assertThat(statusOf(leavingFirst)).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(statusOf(leavingSecond)).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(statusOf(stayingFirst)).as("best remaining bid of a visible auction")
                .isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(statusOf(stayingUntouched)).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(ORG_A, first.getId(), AuctionBidStatus.confirmed()))
                .contains(new BigDecimal("50.00"));
        assertThat(releasesOf(leavingFirst, stayingFirst, leavingSecond, stayingUntouched)).isZero();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, first.getId(), LEAVING)).hasValueSatisfying(exclusion -> {
            assertThat(exclusion.getReason()).isEqualTo(AuctionBidExclusionReason.UNENROLLED);
            assertThat(exclusion.getExcludedAt()).isEqualTo(LocalDateTime.of(2026, 10, 22, 3, 0));
        });
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, second.getId(), LEAVING)).isPresent();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, untouched.getId(), LEAVING)).isEmpty();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, first.getId(), STAYING)).isEmpty();
    }

    @Test
    void aPendingRequestIsRejectedAndExcludesTheStudent() {
        AuctionEntity auction = seedOpen(COURSE_ID);
        AuctionBidAttemptEntity pending = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                ORG_A, auction.getId(), LEAVING, new BigDecimal("30.00"), "t8422-key", FINGERPRINT));

        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());

        assertThat(attempts.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, auction.getId(), LEAVING)).isPresent();
    }

    @Test
    void otherCohortsDraftsAndRejectedBidsAreLeftAlone() {
        AuctionEntity foreign = seedOpen(OTHER_COURSE_ID);
        AuctionBidEntity foreignBid = bid(foreign, LEAVING, AuctionBidStatus.ACTIVE, "t8422-hold-other");
        AuctionEntity draft = seed(draft(COURSE_ID));
        AuctionEntity rejectedOnly = seedOpen(COURSE_ID);
        AuctionBidEntity rejected = bid(rejectedOnly, LEAVING, AuctionBidStatus.REJECTED, null);

        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(foreignBid)).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(statusOf(draft)).isEqualTo(AuctionStatus.DRAFT);
        assertThat(statusOf(rejected)).isEqualTo(AuctionBidStatus.REJECTED);
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, foreign.getId(), LEAVING)).isEmpty();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, rejectedOnly.getId(), LEAVING)).isEmpty();
    }

    @Test
    void aRepeatedOrSecondUnenrollmentChangesNothingAgain() {
        AuctionEntity auction = seedOpen(COURSE_ID);
        AuctionBidEntity leaving = bid(auction, LEAVING, AuctionBidStatus.ACTIVE, "t8422-hold-rep");
        UUID eventId = UUID.randomUUID();

        unenroll(LEAVING_ID, COHORT_ID, eventId);
        Long versionAfterFirst = bids.findById(leaving.getId()).orElseThrow().getVersion();
        unenroll(LEAVING_ID, COHORT_ID, eventId);
        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());

        assertThat(statusOf(leaving)).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bids.findById(leaving.getId()).orElseThrow().getVersion()).isEqualTo(versionAfterFirst);
        assertThat(exclusions.findAll()).filteredOn(e -> e.getAuctionId().equals(auction.getId())).hasSize(1);
        assertThat(releasesOf(leaving)).isZero();
    }

    @Test
    void aReactivatedStudentCannotBidAgainWhereItHadABidButCanElsewhere() {
        AuctionEntity hadBid = seedOpen(COURSE_ID);
        AuctionEntity noBid = seedOpen(COURSE_ID);
        bid(hadBid, LEAVING, AuctionBidStatus.ACTIVE, "t8422-hold-react");

        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());

        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("60.00"), "t8422-react");
        assertThatThrownBy(() -> bidService.register(ORG_A, COURSE_ID, hadBid.getId(), LEAVING, request))
                .isInstanceOf(AuctionBidStudentExcludedException.class);
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, noBid.getId(), LEAVING)).isEmpty();
    }

    @Test
    void lateHoldAnswersDoNotReactivateAWithdrawnBid() {
        AuctionEntity auction = seedOpen(COURSE_ID);
        AuctionBidEntity inFlight = bid(auction, LEAVING, AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidEntity raising = bid(seedOpen(COURSE_ID), LEAVING, AuctionBidStatus.ACTIVE, "t8422-hold-raise");
        attempts.saveAndFlush(AuctionBidAttemptEntity.pending(ORG_A, raising.getAuctionId(), LEAVING,
                new BigDecimal("95.00"), "t8422-raise", FINGERPRINT));

        unenroll(LEAVING_ID, COHORT_ID, UUID.randomUUID());
        holdAnswers.applyHoldResult(inFlight.getId(),
                new BankHoldResultDto.Granted(null, "t8422-hold-late", Instant.parse("2026-11-01T00:00:00Z")));
        holdAnswers.applyIncreaseResult(raising.getId(),
                new BankHoldIncreaseResultDto.Increased("t8422-hold-raise", new BigDecimal("95.00")));

        assertThat(statusOf(inFlight)).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bids.findById(inFlight.getId()).orElseThrow().getHoldId()).isNull();
        AuctionBidEntity raised = bids.findById(raising.getId()).orElseThrow();
        assertThat(raised.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(raised.getAmount()).isEqualByComparingTo("80.00");
    }

    private void unenroll(UUID studentId, UUID cohortId, UUID eventId) {
        StudentUnenrolledDto payload = new StudentUnenrolledDto(UUID.randomUUID(), cohortId, studentId,
                "Baja solicitada por el alumno", UUID.randomUUID(), UNENROLLED_AT);
        coursesEvents.handleStudentUnenrolled(new EventEnvelope<>(eventId,
                CoursesEventHandler.EVENT_TYPE_STUDENT_UNENROLLED, 1, Instant.now(),
                "tema-02-cursos-matricula", payload).withOrganization(ORG_A));
    }

    private AuctionStatus statusOf(AuctionEntity auction) {
        return auctions.findById(auction.getId()).orElseThrow().getStatus();
    }

    private AuctionBidStatus statusOf(AuctionBidEntity bid) {
        return bids.findById(bid.getId()).orElseThrow().getStatus();
    }

    private long releasesOf(AuctionBidEntity... bidsToCheck) {
        long count = 0;
        for (AuctionBidEntity bid : bidsToCheck) {
            count += outbox.findByAggregateIdAndEventType(bid.getId(), OutboxBankHoldClient.EVENT_TYPE_RELEASE).size();
        }
        return count;
    }

    private AuctionEntity seedOpen(String courseId) {
        AuctionEntity auction = draft(courseId);
        auction.schedule(START);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(START);
        auction.setEndsAt(START.plusMinutes(120));
        return seed(auction);
    }

    private AuctionEntity seed(AuctionEntity auction) {
        AuctionEntity saved = auctions.saveAndFlush(auction);
        seeded.add(saved.getId());
        return saved;
    }

    private static AuctionEntity draft(String courseId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8422-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }

    private AuctionBidEntity bid(AuctionEntity auction, String studentId, AuctionBidStatus status, String holdId) {
        BigDecimal amount = LEAVING.equals(studentId) ? new BigDecimal("80.00") : new BigDecimal("50.00");
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, amount);
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bids.saveAndFlush(bid);
    }
}
