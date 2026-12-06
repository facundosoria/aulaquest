package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionAiCreditsReservation.Verdict;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionAiCreditsReservation: LLM calls of an AI credits auction, before its transaction")
class AuctionAiCreditsReservationTest {

    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID AUCTION_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID POOL_ID = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final String STUDENT = "11111111-1111-1111-1111-111111111111";

    @Mock
    private AuctionRepository auctions;
    @Mock
    private AuctionBidRepository bids;
    @Mock
    private CourseCatalogOfferRepository offers;
    @Mock
    private AiCreditOrderService aiCredits;

    private AuctionAiCreditsReservation reservation;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        reservation = new AuctionAiCreditsReservation(auctions, bids, offers, aiCredits);
        auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        ReflectionTestUtils.setField(auction, "winnerBidId", 7L);
        ReflectionTestUtils.setField(auction, "sourceOfferId", 42L);
        ReflectionTestUtils.setField(auction, "itemSnapshot", AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50).templateId("tpl-ai-credits")
                .itemName("AI Credits").build());
        auction.setOrganizationId(ORG);
        auction.setCourseId("c1");
        lenient().when(auctions.findByOrganizationIdAndId(ORG, AUCTION_ID)).thenReturn(Optional.of(auction));
        AuctionBidEntity winner = mock(AuctionBidEntity.class);
        lenient().when(winner.getStatus()).thenReturn(AuctionBidStatus.ACTIVE);
        lenient().when(winner.getHoldId()).thenReturn("hold-1");
        lenient().when(winner.getStudentId()).thenReturn(STUDENT);
        lenient().when(bids.findById(7L)).thenReturn(Optional.of(winner));
        lenient().when(offers.findById(42L)).thenReturn(Optional.of(
                CourseCatalogOfferEntity.builder().id(42L).capacityPoolId(POOL_ID).build()));
    }

    private static AiCreditOrderEntity order(AiCreditReservationStatus status) {
        return AiCreditOrderEntity.builder().reservationStatus(status)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED).build();
    }

    @Test
    @DisplayName("Reserves for the winner and lets the settlement charge when the pool can deliver")
    void reservesAndProceedsWhenDeliverable() {
        AiCreditOrderEntity reserved = order(AiCreditReservationStatus.RESERVED);
        when(aiCredits.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.empty());
        when(aiCredits.reserve(any())).thenReturn(reserved);
        when(aiCredits.checkDeliverable(reserved)).thenReturn(Optional.of(true));

        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isFalse();

        ArgumentCaptor<AiCreditReservationCommand> cmd = ArgumentCaptor.forClass(AiCreditReservationCommand.class);
        verify(aiCredits).reserve(cmd.capture());
        assertThat(cmd.getValue().capacityPoolId()).isEqualTo(POOL_ID);
        assertThat(cmd.getValue().studentId()).isEqualTo(STUDENT);
        assertThat(cmd.getValue().creditsQuantity()).isEqualTo(50);
        verify(aiCredits, never()).requestCancellation(any(), any());
    }

    @Test
    @DisplayName("An unreadable pool makes the settlement wait instead of failing it")
    void waitsWhenThePoolCannotBeRead() {
        AiCreditOrderEntity reserved = order(AiCreditReservationStatus.RESERVED);
        when(aiCredits.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(reserved));
        when(aiCredits.checkDeliverable(reserved)).thenReturn(Optional.empty());

        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isTrue();
        verify(aiCredits, never()).reserve(any());
    }

    @Test
    @DisplayName("A restricted pool releases the reservation, outside the transaction")
    void releasesTheReservationWhenNotDeliverable() {
        AiCreditOrderEntity reserved = order(AiCreditReservationStatus.RESERVED);
        when(aiCredits.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(reserved));
        when(aiCredits.checkDeliverable(reserved)).thenReturn(Optional.of(false));

        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isFalse();
        verify(aiCredits).scheduleCancellation(AUCTION_ID, "hold-1");
        verify(aiCredits).requestCancellation(AUCTION_ID, "hold-1");
    }

    @Test
    @DisplayName("Auctions of other items and settled reservations are left alone")
    void leavesOtherAuctionsAlone() {
        ReflectionTestUtils.setField(auction, "itemSnapshot", AuctionItemSnapshot.builder()
                .itemType(ItemType.SHIELD).templateId("tpl-shield-base").itemName("Shield").build());
        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isFalse();

        ReflectionTestUtils.setField(auction, "itemSnapshot", AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50).templateId("tpl-ai-credits")
                .itemName("AI Credits").build());
        when(aiCredits.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(order(AiCreditReservationStatus.REJECTED)));
        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isFalse();

        verify(aiCredits, never()).reserve(any());
        verify(aiCredits, never()).checkDeliverable(any());
    }

    @Test
    @DisplayName("Without a pool nothing is reserved; the writer fails the settlement")
    void doesNotReserveWithoutAPool() {
        when(offers.findById(42L)).thenReturn(Optional.of(CourseCatalogOfferEntity.builder().id(42L).build()));
        when(aiCredits.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.empty());

        assertThat(reservation.mustWait(ORG, AUCTION_ID)).isFalse();
        verify(aiCredits, never()).reserve(any());
    }

    @Test
    @DisplayName("The verdict comes from the stored reservation alone")
    void verdictFollowsTheStoredReservation() {
        assertThat(AuctionAiCreditsReservation.verdictOf(null)).isEqualTo(Verdict.WAIT);
        assertThat(AuctionAiCreditsReservation.verdictOf(order(AiCreditReservationStatus.PENDING)))
                .isEqualTo(Verdict.WAIT);
        assertThat(AuctionAiCreditsReservation.verdictOf(order(AiCreditReservationStatus.REJECTED)))
                .isEqualTo(Verdict.REJECTED);
        assertThat(AuctionAiCreditsReservation.verdictOf(order(AiCreditReservationStatus.RESERVED)))
                .isEqualTo(Verdict.CHARGE);
        AiCreditOrderEntity cancelling = order(AiCreditReservationStatus.RESERVED);
        cancelling.setNextAttemptAt(LocalDateTime.now());
        assertThat(AuctionAiCreditsReservation.verdictOf(cancelling)).isEqualTo(Verdict.RESTRICTED);
        assertThat(AuctionAiCreditsReservation.verdictOf(order(AiCreditReservationStatus.CANCELLED)))
                .isEqualTo(Verdict.RESTRICTED);
    }
}
