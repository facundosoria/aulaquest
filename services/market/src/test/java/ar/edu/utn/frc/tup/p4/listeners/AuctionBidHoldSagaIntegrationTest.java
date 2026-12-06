package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * US #11436 BDD 1 and T04 on real data (DEC-038): a hold answer correlated
 * to a bidder's {@code AUCTION_BID} command reaches the bid port with that
 * bidder's bid, and an uncorrelated expiry or release is resolved by the
 * bid's persisted {@code hold_id}, deduplicated. H2 runs in PostgreSQL mode
 * because a release also stores its observation with {@code ON CONFLICT}.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:auction_bid_hold_saga;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("auction-bid: hold answers reach the bid port of the right bidder")
class AuctionBidHoldSagaIntegrationTest {

    private static final String COURSE_ID = "COURSE_AUCTION_11436";

    private static final String PRODUCER = "tema-08-accounting-service";

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private OutboxBankHoldClient outboxBankHoldClient;

    @Autowired
    private AuctionRepository auctionRepository;

    @Autowired
    private AuctionBidRepository auctionBidRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private AuctionBidHoldEventHandler auctionBidHoldEventHandler;

    private final List<UUID> eventIds = new ArrayList<>();
    private final List<UUID> outboxIds = new ArrayList<>();
    private final List<Long> bidIds = new ArrayList<>();
    private UUID auctionId;

    @AfterEach
    void cleanUp() {
        eventIds.forEach(id -> TestProcessedEvents.delete(processedEventRepository, id));
        bidIds.forEach(id -> outboxEventRepository.findByAggregateIdAndEventType(id, "HOLD_RELEASE_REQUESTED")
                .forEach(row -> outboxEventRepository.deleteById(row.getId())));
        outboxIds.forEach(outboxEventRepository::deleteById);
        bidIds.forEach(auctionBidRepository::deleteById);
        if (auctionId != null) {
            auctionRepository.deleteById(auctionId);
        }
    }

    @Test
    @DisplayName("handle: HOLD_CREATED of each bidder's command reaches the port with that bidder's bid only")
    void handle_shouldDispatchEachAnswerToItsOwnBid_whenTwoStudentsBid() {
        AuctionEntity auction = auction();
        AuctionBidEntity first = bid(auction, "usr-bidder-a", null);
        AuctionBidEntity second = bid(auction, "usr-bidder-b", null);
        UUID firstCommand = requestHold(auction, first);
        UUID secondCommand = requestHold(auction, second);

        handle("HOLD_CREATED", new HoldEventDto(secondCommand.toString(), "hld-b", Instant.now(), null, null,
                null));
        handle("HOLD_CREATED", new HoldEventDto(firstCommand.toString(), "hld-a", Instant.now(), null, null,
                null));

        verify(auctionBidHoldEventHandler).applyHoldResult(eq(first.getId()),
                argThat(result -> result instanceof BankHoldResultDto.Granted granted
                        && "hld-a".equals(granted.holdId())));
        verify(auctionBidHoldEventHandler).applyHoldResult(eq(second.getId()),
                argThat(result -> result instanceof BankHoldResultDto.Granted granted
                        && "hld-b".equals(granted.holdId())));
        assertThat(outboxEventRepository.findById(firstCommand).orElseThrow().getMessageKey())
                .isEqualTo("usr-bidder-a:" + COURSE_ID);
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlation_id is resolved by the bid's hold_id, once")
    void handle_shouldApplyBidHoldExpired_byHoldId_andDedupe() {
        String holdId = "hld-bid-exp-" + UUID.randomUUID();
        AuctionBidEntity bid = bid(auction(), "usr-bidder-exp", holdId);
        EventEnvelope<HoldEventDto> expired = handle("HOLD_EXPIRED",
                new HoldEventDto(null, holdId, null, null, null, null));

        accountingHoldEventHandler.handle(expired);

        verify(auctionBidHoldEventHandler, times(1)).applyHoldExpired(bid.getId(), holdId);
        verify(auctionBidHoldEventHandler, never()).applyHoldReleased(any(), any());
        assertThat(TestProcessedEvents.contains(processedEventRepository, expired.eventId())).isTrue();
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlation_id is resolved by the bid's hold_id")
    void handle_shouldApplyBidHoldReleased_byHoldId() {
        String holdId = "hld-bid-rel-" + UUID.randomUUID();
        AuctionBidEntity bid = bid(auction(), "usr-bidder-rel", holdId);

        handle("HOLD_RELEASED", new HoldEventDto(null, holdId, null, "ACCOUNT_DEACTIVATED", null, null));

        verify(auctionBidHoldEventHandler).applyHoldReleased(bid.getId(), holdId);
    }

    @Test
    @DisplayName("late HOLD_CREATED is returned once through the real transactional outbox")
    void handle_shouldReleaseLateHoldOnceWithoutActivatingBid_whenAuctionAlreadyClosed() {
        AuctionEntity auction = auction();
        AuctionBidEntity bid = bid(auction, "usr-late-bidder", null);
        UUID commandId = requestHold(auction, bid);
        auction.setEndsAt(LocalDateTime.now().minusSeconds(1));
        auction.closeAsDeserted(LocalDateTime.now());
        auctionRepository.saveAndFlush(auction);
        HoldEventDto granted = new HoldEventDto(commandId.toString(), "hld-late", Instant.now(), null, null, null);

        handle("HOLD_CREATED", granted);
        handle("HOLD_CREATED", granted); // Different envelope ids exercise aggregate-level idempotency.

        assertThat(auctionBidRepository.findById(bid.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(bid.getId(), "HOLD_RELEASE_REQUESTED"))
                .singleElement().satisfies(row -> {
                    assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_AUCTION_BID);
                    assertThat(row.getPayload()).contains("hld-late", "AUCTION_LOST");
                });

        handle("HOLD_RELEASED", new HoldEventDto(null, "hld-late", null, "AUCTION_LOST", null, null));

        assertThat(auctionBidRepository.findById(bid.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionBidStatus.RELEASED);
    }

    private EventEnvelope<HoldEventDto> handle(String eventType, HoldEventDto payload) {
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of(eventType, PRODUCER, payload)
                .withOrganization(TestOrganizations.ORG_A);
        eventIds.add(envelope.eventId());
        accountingHoldEventHandler.handle(envelope);
        return envelope;
    }

    private UUID requestHold(AuctionEntity auction, AuctionBidEntity bid) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> outboxBankHoldClient.requestHold(
                SagaRouting.auctionBid(bid.getId(), bid.getStudentId(), bid.getCourseId(), TestOrganizations.ORG_A),
                new BankHoldRequestDto(auction.getId().toString(), bid.getStudentId(), bid.getCourseId(),
                        "AUCTION_BID", bid.getAmount(), 3600L)));
        UUID commandId = outboxEventRepository.findByAggregateIdAndEventType(bid.getId(), "HOLD_CREATE_REQUESTED")
                .stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .map(OutboxEventEntity::getId)
                .findFirst()
                .orElseThrow();
        outboxIds.add(commandId);
        return commandId;
    }

    private AuctionBidEntity bid(AuctionEntity auction, String studentId, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal("50.00"));
        bid.setHoldId(holdId);
        AuctionBidEntity saved = auctionBidRepository.saveAndFlush(bid);
        bidIds.add(0, saved.getId());
        return saved;
    }

    private AuctionEntity auction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy("PROF_11436");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("hold-saga-shield")
                .itemType(ItemType.SHIELD).itemName("Hold saga shield").charges(1)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(LocalDateTime.now().minusMinutes(1));
        auction.setEndsAt(LocalDateTime.now().plusHours(1));
        AuctionEntity saved = auctionRepository.saveAndFlush(auction);
        auctionId = saved.getId();
        return saved;
    }
}
