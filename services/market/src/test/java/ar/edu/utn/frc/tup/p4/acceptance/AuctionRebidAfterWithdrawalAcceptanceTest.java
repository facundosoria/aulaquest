package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.LoopbackDispatcher;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRankingRow;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.services.AuctionOwnBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A professor may let a student who withdrew a bid bid again
 * ({@code allow_rebid_after_withdrawal}). Every entry is its own bid row with its own hold and its own
 * Accounting {@code order_id}; the withdrawn row stays untouched. The Accounting side is played by hand:
 * the commands go to the real outbox and the answers are fed to the real hold handler, so no loopback
 * thread races the assertions. The races of this flow need the partial unique index and row locks of
 * PostgreSQL: see {@code AuctionRebidRacePostgresTest}.
 */
// PostgreSQL mode: the hold release observation resolves its conflict with ON CONFLICT DO NOTHING.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:rebid_after_withdrawal;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@Transactional
@DisplayName("Re-bid after withdrawing a bid: one row, one hold and one order id per entry")
class AuctionRebidAfterWithdrawalAcceptanceTest {

    private static final UUID ORG = TestOrganizations.ORG_A;
    private static final String COURSE = "rebid-after-withdrawal";
    private static final String STUDENT = TestUsers.id("student-rebid");
    private static final String RIVAL = TestUsers.id("student-rival");

    @MockitoBean private LoopbackDispatcher loopbacks;
    @MockitoBean private PurchaseValidationService validation;
    @Autowired private AuctionBidService service;
    @Autowired private AuctionOwnBidService ownBids;
    @Autowired private ar.edu.utn.frc.tup.p4.services.AuctionUnenrollmentService unenrollment;
    @Autowired private AccountingHoldEventHandler events;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;
    @Autowired private AuctionBidExclusionRepository exclusions;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private Clock clock;

    @Test
    @DisplayName("after the refund settled, the new bid is a new row with a new hold order id and its own hold")
    void rebid_afterTheRefundSettled_createsANewRowWithItsOwnHoldAndOrderId() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);

        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));

        AuctionBidEntity second = latest(auction, STUDENT);
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(second.getAmount()).isEqualByComparingTo("130");
        assertThat(second.getHoldOrderId()).isNotEqualTo(auction.getId()).isNotEqualTo(first.getHoldOrderId());
        assertThat(first.getHoldOrderId()).isEqualTo(auction.getId());
        OutboxEventEntity create = command(second, "HOLD_CREATE_REQUESTED");
        assertThat(create.getPayload()).contains("\"order_id\":\"" + second.getHoldOrderId() + "\"")
                .doesNotContain("\"order_id\":\"" + auction.getId() + "\"");
        assertThat(command(first, "HOLD_CREATE_REQUESTED").getPayload())
                .contains("\"order_id\":\"" + auction.getId() + "\"");

        grant(create, "hold-2");

        assertThat(second.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(second.getHoldId()).isEqualTo("hold-2");
        assertThat(revisions.countByOrganizationIdAndBidId(ORG, second.getId())).isEqualTo(1L);
        assertThat(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG, auction.getId(), STUDENT,
                AuctionBidAttemptStatus.PENDING)).isEmpty();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG, auction.getId(), STUDENT)).isEmpty();
    }

    @Test
    @DisplayName("the withdrawn row keeps its hold, its amount and its withdrawal while the new entry ranks")
    void rebid_leavesTheWithdrawnRowIntact_andTheRankingShowsTheReEntry() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        AuctionBidEntity rival = confirmedBid(auction, RIVAL, "110", "hold-rival");
        withdrawAndRelease(auction, first);
        LocalDateTime withdrawnAt = first.getWithdrawnAt();

        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        grant(command(second, "HOLD_CREATE_REQUESTED"), "hold-2");

        assertThat(first.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(first.getHoldId()).isEqualTo("hold-1");
        assertThat(first.getAmount()).isEqualByComparingTo("120");
        assertThat(first.getWithdrawnAt()).isEqualTo(withdrawnAt);
        List<AuctionRankingRow> ranking = bids.findRankingRows(ORG, auction.getId(), AuctionBidStatus.confirmed());
        assertThat(ranking).extracting(AuctionRankingRow::getBidId)
                .containsExactlyInAnyOrder(second.getId(), rival.getId());
        assertThat(bids.findByHoldId("hold-1")).map(AuctionBidEntity::getId).contains(first.getId());
        assertThat(bids.findByHoldId("hold-2")).map(AuctionBidEntity::getId).contains(second.getId());
    }

    @Test
    @DisplayName("while the refund of the withdrawn row is pending the new bid is rejected and nothing is written")
    void rebid_whileTheRefundIsPending_isRejected() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        service.withdraw(ORG, COURSE, auction.getId(), STUDENT);
        assertThat(first.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);

        assertThatThrownBy(() -> service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2")))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        assertThat(rowsOf(auction, STUDENT)).hasSize(1);
        assertThat(commands(auction, STUDENT, "HOLD_CREATE_REQUESTED")).hasSize(1);
    }

    @Test
    @DisplayName("withdraw, bid again, withdraw again and bid a third time: three rows, three order ids, no cap")
    void withdrawingTwiceWithARebidBetween_keepsEveryEntryApart() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);
        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        grant(command(second, "HOLD_CREATE_REQUESTED"), "hold-2");

        AuctionBidWithdrawalResponseDto withdrawal = service.withdraw(ORG, COURSE, auction.getId(), STUDENT);

        assertThat(withdrawal.bidId()).isEqualTo(second.getId());
        assertThat(withdrawal.status()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(first.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(command(second, "HOLD_RELEASE_REQUESTED").getPayload()).contains("hold-2");
        release(second, "hold-2");
        service.register(ORG, COURSE, auction.getId(), STUDENT, request("140", "key-3"));

        List<AuctionBidEntity> rows = rowsOf(auction, STUDENT);
        assertThat(rows).hasSize(3);
        assertThat(rows).extracting(AuctionBidEntity::getHoldOrderId).doesNotHaveDuplicates();
        assertThat(rows).filteredOn(row -> row.getWithdrawnAt() == null).hasSize(1)
                .singleElement().extracting(AuctionBidEntity::getId).isEqualTo(rows.get(2).getId());
        assertThat(rows).filteredOn(row -> row.getWithdrawnAt() != null).hasSize(2);
    }

    @Test
    @DisplayName("withdrawing again with no live row replays the latest withdrawal without another release")
    void withdraw_withoutALiveRow_replaysTheLatestWithdrawnRow() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);
        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        grant(command(second, "HOLD_CREATE_REQUESTED"), "hold-2");
        AuctionBidWithdrawalResponseDto original = service.withdraw(ORG, COURSE, auction.getId(), STUDENT);
        release(second, "hold-2");

        AuctionBidWithdrawalResponseDto replay = service.withdraw(ORG, COURSE, auction.getId(), STUDENT);

        assertThat(replay.bidId()).isEqualTo(second.getId());
        assertThat(replay.status()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(replay.refundPending()).isFalse();
        assertThat(replay.withdrawnAt()).isEqualTo(original.withdrawnAt());
        assertThat(commands(auction, STUDENT, "HOLD_RELEASE_REQUESTED")).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a withdrawn student is excluded from bidding again only when the auction does not allow a re-bid")
    void afterAWithdrawal_theNextBidIsExcludedOnlyWhenTheAuctionDoesNotAllowARebid(boolean allowRebid) {
        AuctionEntity auction = open(allowRebid);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);

        if (allowRebid) {
            assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG, auction.getId(), STUDENT))
                    .isEmpty();
            assertThat(service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2")).status())
                    .isEqualTo(AuctionBidAttemptStatus.PENDING);
            assertThat(rowsOf(auction, STUDENT)).hasSize(2);
        } else {
            assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG, auction.getId(), STUDENT))
                    .isPresent();
            assertThatThrownBy(() -> service.register(ORG, COURSE, auction.getId(), STUDENT,
                    request("130", "key-2"))).isInstanceOf(AuctionBidStudentExcludedException.class);
            assertThat(rowsOf(auction, STUDENT)).hasSize(1);
        }
    }

    @Test
    @DisplayName("without the flag a withdrawn RELEASED row alone (no exclusion row) still answers 409 and writes nothing")
    void withoutTheFlag_aReleasedWithdrawnRowAlone_isNotAReEntry() {
        AuctionEntity auction = open(false);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);
        exclusions.deleteAll(exclusions.findAll());

        assertThatThrownBy(() -> service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2")))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        assertThat(rowsOf(auction, STUDENT)).hasSize(1);
    }

    @Test
    @DisplayName("unenrolling a student with a withdrawn row and a live re-entry releases the live one and excludes")
    void unenrollment_withAWithdrawnRowAndALiveReEntry_actsOnTheLiveRow() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);
        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        grant(command(second, "HOLD_CREATE_REQUESTED"), "hold-2");

        int withdrawn = unenrollment.withdrawStudentFromOpenAuctions(ORG, COURSE, STUDENT,
                LocalDateTime.now(clock));

        assertThat(withdrawn).isEqualTo(1);
        assertThat(second.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(first.getHoldId()).isEqualTo("hold-1");
        assertThat(first.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG, auction.getId(), STUDENT))
                .isPresent();
    }

    @Test
    @DisplayName("a rejected re-entry keeps today's 409: the student cannot bid again over a rejected row")
    void rejectedReEntry_keepsTheExistingConflict() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);
        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        events.handle(EventEnvelope.of("HOLD_REJECTED", "accounting-service", new HoldEventDto(
                command(second, "HOLD_CREATE_REQUESTED").getId().toString(), null, null, "INSUFFICIENT_FUNDS",
                "not enough coins", null)).withOrganization(ORG));
        assertThat(second.getStatus()).isEqualTo(AuctionBidStatus.REJECTED);

        assertThatThrownBy(() -> service.register(ORG, COURSE, auction.getId(), STUDENT, request("150", "key-3")))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        assertThat(rowsOf(auction, STUDENT)).hasSize(2);
    }

    @Test
    @DisplayName("own bid: not found after withdrawing, and the live entry after bidding again")
    void ownBid_isNotFoundAfterWithdrawing_andIsTheReEntryAfterBiddingAgain() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "120", "hold-1");
        withdrawAndRelease(auction, first);

        assertThatThrownBy(() -> ownBids.getOwnBid(ORG, COURSE, auction.getId(), STUDENT))
                .isInstanceOf(AuctionOwnBidNotFoundException.class);

        service.register(ORG, COURSE, auction.getId(), STUDENT, request("130", "key-2"));
        AuctionBidEntity second = latest(auction, STUDENT);
        grant(command(second, "HOLD_CREATE_REQUESTED"), "hold-2");

        AuctionOwnBidResponseDto own = ownBids.getOwnBid(ORG, COURSE, auction.getId(), STUDENT);
        assertThat(own.bidId()).isEqualTo(second.getId());
        assertThat(own.amount()).isEqualByComparingTo("130");
        assertThat(own.holdId()).isEqualTo("hold-2");
        assertThat(own.withdrawnAt()).isNull();
    }

    @Test
    @DisplayName("the minimum of a re-entry is the base amount, never the withdrawn amount")
    void rebid_needsOnlyTheBaseAmount() {
        AuctionEntity auction = open(true);
        AuctionBidEntity first = confirmedBid(auction, STUDENT, "500", "hold-1");
        withdrawAndRelease(auction, first);

        service.register(ORG, COURSE, auction.getId(), STUDENT, request("100", "key-2"));

        assertThat(latest(auction, STUDENT).getAmount()).isEqualByComparingTo("100");
        assertThatThrownBy(() -> service.register(ORG, COURSE, auction.getId(), RIVAL, request("99", "key-r")))
                .as("below the base amount a first bid is still refused")
                .isInstanceOfSatisfying(AuctionBidAdmissionException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_AUCTION_BID_BELOW_BASE));
    }

    private void withdrawAndRelease(AuctionEntity auction, AuctionBidEntity bid) {
        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG, COURSE, auction.getId(), STUDENT);
        assertThat(response.bidId()).isEqualTo(bid.getId());
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        release(bid, bid.getHoldId());
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
    }

    private void release(AuctionBidEntity bid, String holdId) {
        List<OutboxEventEntity> releases = commands(bid, "HOLD_RELEASE_REQUESTED");
        events.handle(event("HOLD_RELEASED", releases.getLast().getId().toString(), holdId));
    }

    private void grant(OutboxEventEntity create, String holdId) {
        events.handle(event("HOLD_CREATED", create.getId().toString(), holdId));
    }

    /** Places a bid through the service and lets Accounting grant its hold, so the bid is confirmed. */
    private AuctionBidEntity confirmedBid(AuctionEntity auction, String student, String amount, String holdId) {
        service.register(ORG, COURSE, auction.getId(), student, request(amount, "key-" + student));
        AuctionBidEntity bid = latest(auction, student);
        assertThat(bid.getHoldOrderId()).isEqualTo(auction.getId());
        grant(command(bid, "HOLD_CREATE_REQUESTED"), holdId);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        return bid;
    }

    private AuctionBidEntity latest(AuctionEntity auction, String student) {
        return bids.findLatestBid(ORG, auction.getId(), student).orElseThrow();
    }

    private List<AuctionBidEntity> rowsOf(AuctionEntity auction, String student) {
        return bids.findAll().stream().filter(row -> auction.getId().equals(row.getAuctionId())
                && student.equals(row.getStudentId())).sorted(java.util.Comparator.comparing(AuctionBidEntity::getId))
                .toList();
    }

    private OutboxEventEntity command(AuctionBidEntity bid, String type) {
        return commands(bid, type).getFirst();
    }

    private List<OutboxEventEntity> commands(AuctionBidEntity bid, String type) {
        List<OutboxEventEntity> found = outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())
                        && bid.getId().equals(row.getAggregateId()) && type.equals(row.getEventType()))
                .sorted(java.util.Comparator.comparing(OutboxEventEntity::getCreatedAt)).toList();
        assertThat(found).as("%s of bid %s", type, bid.getId()).isNotEmpty();
        return found;
    }

    private List<OutboxEventEntity> commands(AuctionEntity auction, String student, String type) {
        List<Long> ids = rowsOf(auction, student).stream().map(AuctionBidEntity::getId).toList();
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())
                        && ids.contains(row.getAggregateId()) && type.equals(row.getEventType())).toList();
    }

    private static EventEnvelope<HoldEventDto> event(String type, String correlation, String holdId) {
        return EventEnvelope.of(type, "accounting-service", new HoldEventDto(correlation, holdId,
                Instant.now().plusSeconds(3600), null, null, null)).withOrganization(ORG);
    }

    private AuctionEntity open(boolean allowRebid) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG);
        auction.setCourseId(COURSE);
        auction.setCreatedBy(TestUsers.id("prof-rebid"));
        auction.setMode(AuctionMode.BLIND);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setAllowRebidAfterWithdrawal(allowRebid);
        auction.setBaseAmount(new BigDecimal("100"));
        auction.setStartsAt(LocalDateTime.now(clock).minusMinutes(1));
        auction.setEndsAt(LocalDateTime.now(clock).plusHours(1));
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("rebid-shield").itemType(ItemType.SHIELD)
                .itemName("Escudo").charges(3).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auctions.saveAndFlush(auction);
    }

    private static AuctionBidRequestDto request(String amount, String key) {
        return new AuctionBidRequestDto(new BigDecimal(amount), key);
    }
}
