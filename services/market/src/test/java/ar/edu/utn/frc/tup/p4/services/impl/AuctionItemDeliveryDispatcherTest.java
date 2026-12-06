package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests of {@link AuctionItemDeliveryDispatcher} (US #8397, Task #8418;
 * decision D2.3, DEC-027): the {@code ITEM_CONFIRMED} of the winner comes only
 * from the auction's frozen snapshot, keyed by the winner, with the auction id
 * as {@code order_id}.
 */
@ExtendWith(MockitoExtension.class)
class AuctionItemDeliveryDispatcherTest {

    private static final UUID AUCTION_ID = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
    private static final String COURSE = "course-1";
    private static final String WINNER = "student-9";

    @Mock
    private OrderEventPublisher orderEventPublisher;

    private AuctionItemDeliveryDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new AuctionItemDeliveryDispatcher(orderEventPublisher, new MessagingProperties(),
                new ItemConfirmedIconPolicy(false));
    }

    private ItemConfirmedPayloadDto dispatchIconAuction(boolean iconEnabled) {
        AuctionItemDeliveryDispatcher iconDispatcher = new AuctionItemDeliveryDispatcher(orderEventPublisher,
                new MessagingProperties(), new ItemConfirmedIconPolicy(iconEnabled));
        AuctionEntity auction = auction(base(ItemType.SHIELD).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).iconShape(2).iconVariant("crimson").build());

        iconDispatcher.dispatch(auction, winnerBid());

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        return (ItemConfirmedPayloadDto) envelope.getValue().payload();
    }

    @Test
    @DisplayName("US-13382 T04: with the icon property off, no icon is sent although the snapshot has one")
    void iconOff_shouldSendNoIcon() {
        ItemConfirmedPayloadDto payload = dispatchIconAuction(false);

        assertThat(payload.iconShape()).isNull();
        assertThat(payload.iconVariant()).isNull();
    }

    @Test
    @DisplayName("US-13382 T04: with the icon property on, the winner gets the snapshot's icon")
    void iconOn_shouldSendTheSnapshotIcon() {
        ItemConfirmedPayloadDto payload = dispatchIconAuction(true);

        assertThat(payload.iconShape()).isEqualTo(2);
        assertThat(payload.iconVariant()).isEqualTo("crimson");
    }

    private static AuctionEntity auction(AuctionItemSnapshot snapshot) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE);
        auction.setItemSnapshot(snapshot);
        return auction;
    }

    private static AuctionBidEntity winnerBid() {
        return winnerBid(AUCTION_ID);
    }

    private static AuctionBidEntity winnerBid(UUID holdOrderId) {
        AuctionBidEntity bid = org.mockito.Mockito.mock(AuctionBidEntity.class);
        org.mockito.Mockito.lenient().when(bid.getHoldOrderId()).thenReturn(holdOrderId);
        org.mockito.Mockito.lenient().when(bid.getId()).thenReturn(55L);
        org.mockito.Mockito.lenient().when(bid.getStudentId()).thenReturn(WINNER);
        org.mockito.Mockito.lenient().when(bid.getCourseId()).thenReturn(COURSE);
        return bid;
    }

    private static AuctionItemSnapshot.AuctionItemSnapshotBuilder base(ItemType type) {
        return AuctionItemSnapshot.builder().templateId("TPL-1").itemName("Premio").itemType(type);
    }

    @Test
    @DisplayName("A re-entered winner sends the hold order id of its winning bid as order_id, not the auction id")
    void shield_shouldSendTheWinningBidsHoldOrderId_whenTheWinnerReEntered() {
        UUID holdOrderId = UUID.fromString("5d0c1c1e-8f35-4a6e-b0f5-9f7e3c2a1b11");
        AuctionEntity auction = auction(base(ItemType.SHIELD).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).build());

        dispatcher.dispatch(auction, winnerBid(holdOrderId));

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.orderId()).isEqualTo(holdOrderId.toString()).isNotEqualTo(AUCTION_ID.toString());
        assertThat(payload.studentId()).isEqualTo(WINNER);
    }

    @Test
    @DisplayName("A shield sends its snapshot charges and scope, keyed by the winner, with the auction as order_id")
    void shield_shouldSendTheSnapshotMechanics() {
        AuctionEntity auction = auction(base(ItemType.SHIELD).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).build());

        Optional<UUID> eventId = dispatcher.dispatch(auction, winnerBid());

        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), routing.capture(), envelope.capture());
        assertThat(routing.getValue()).isEqualTo(new SagaRouting(OutboxEventEntity.AGGREGATE_AUCTION_BID, 55L,
                WINNER, WINNER, TestOrganizations.ORG_A));
        assertThat(envelope.getValue().eventType()).isEqualTo("ITEM_CONFIRMED");
        assertThat(eventId).contains(envelope.getValue().eventId());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.studentId()).isEqualTo(WINNER);
        assertThat(payload.courseId()).isEqualTo(COURSE);
        assertThat(payload.orderId()).isEqualTo(AUCTION_ID.toString());
        assertThat(payload.catalogItemId()).isEqualTo("TPL-1");
        assertThat(payload.itemName()).isEqualTo("Premio");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.multiplier()).isNull();
    }

    @Test
    @DisplayName("A PER_EXAM boost sends its attempts as max_charges and its multiplier and consumption rule")
    void perExamBoost_shouldSendAttemptsAsMaxCharges() {
        AuctionEntity auction = auction(base(ItemType.BOOST_XP).boostMode(BoostMode.PER_EXAM).attempts(2)
                .multiplier(new BigDecimal("1.50")).consumptionRule(ConsumptionRule.ALWAYS_CONSUME).build());

        dispatcher.dispatch(auction, winnerBid());

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.effect()).isEqualTo("BOOST_XP");
        assertThat(payload.maxCharges()).isEqualTo(2);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.50");
        assertThat(payload.consumptionRule()).isEqualTo(ConsumptionRule.ALWAYS_CONSUME);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.usableInExams()).isTrue();
    }

    @Test
    @DisplayName("A boost lot sends the scope and exam eligibility frozen in the auction")
    void boost_shouldSendTheSnapshotScopeAndExamEligibility() {
        AuctionEntity auction = auction(base(ItemType.BOOST_COINS).boostMode(BoostMode.TTL).durationMinutes(60)
                .multiplier(new BigDecimal("2.00")).applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .usableInExams(false).build());

        dispatcher.dispatch(auction, winnerBid());

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.usableInExams()).isFalse();
    }

    @Test
    @DisplayName("A TTL boost sends its duration and no max_charges")
    void ttlBoost_shouldSendDurationWithoutMaxCharges() {
        AuctionEntity auction = auction(base(ItemType.BOOST_COINS).boostMode(BoostMode.TTL).durationMinutes(60)
                .multiplier(new BigDecimal("2.00")).build());

        dispatcher.dispatch(auction, winnerBid());

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.maxCharges()).isNull();
        assertThat(payload.durationMinutes()).isEqualTo(60);
    }

    @Test
    @DisplayName("A prize ITEM_CONFIRMED has no mechanics for (a life) sends nothing and reports it")
    void life_shouldSendNothing() {
        AuctionEntity auction = auction(base(ItemType.LIFE).livesGranted(1).build());

        assertThat(dispatcher.dispatch(auction, winnerBid())).isEmpty();

        verifyNoInteractions(orderEventPublisher);
    }

    @Test
    @DisplayName("An AI_CREDITS prize is not deliverable via ITEM_CONFIRMED and sends nothing")
    void aiCredits_shouldSendNothing() {
        AuctionEntity auction = auction(base(ItemType.AI_CREDITS).creditsQuantity(50).build());

        assertThat(dispatcher.dispatch(auction, winnerBid())).isEmpty();

        verifyNoInteractions(orderEventPublisher);
    }

    @Test
    @DisplayName("A shield without a positive charge count is not deliverable and sends nothing")
    void shieldWithoutCharges_shouldSendNothing() {
        AuctionEntity auction = auction(base(ItemType.SHIELD).charges(0)
                .applicableChallenges(ChallengeApplicability.ALL).build());

        assertThat(dispatcher.dispatch(auction, winnerBid())).isEmpty();

        verifyNoInteractions(orderEventPublisher);
    }

    @Test
    @DisplayName("An auction without a snapshot is not deliverable and sends nothing")
    void withoutSnapshot_shouldSendNothing() {
        assertThat(dispatcher.dispatch(auction(null), winnerBid())).isEmpty();

        verifyNoInteractions(orderEventPublisher);
    }
}
