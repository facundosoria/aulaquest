package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage of the evaluation transaction of one auction (Task-8418):
 * confirmed bids only are candidates, the winner is resolved before the
 * settlement is registered with every other candidate as a loser, and an
 * auction that is no longer the one the sweep read is left untouched.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Winner evaluation of one auction (Task-8418)")
class AuctionWinnerEvaluationWriterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionWinnerResolver resolver;
    @Mock private AuctionSettlementLedger ledger;

    private AuctionWinnerEvaluationWriter writer;

    @BeforeEach
    void setUp() {
        writer = new AuctionWinnerEvaluationWriter(auctions, bids, resolver, ledger);
    }

    @Test
    void evaluate_should_resolveRecordAndRegister_when_aSingleBidHoldsTheTopAmount() {
        AuctionEntity auction = evaluating(2L);
        List<AuctionBidEntity> confirmed = List.of(bid(auction, 11L, "50.00"), bid(auction, 12L, "80.00"),
                bid(auction, 13L, "30.00"));
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.empty());
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG_A, auction.getId(), AuctionBidStatus.confirmed()))
                .thenReturn(confirmed);
        when(resolver.resolve(ORG_A, auction.getId(), candidates(confirmed)))
                .thenReturn(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), 12L, new BigDecimal("80.00"), NOW));

        AuctionWinnerEvaluationWriter.Outcome outcome = writer.evaluate(ORG_A, auction.getId(), 2L);

        assertThat(outcome).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.EVALUATED);
        assertThat(auction.getWinnerBidId()).isEqualTo(12L);
        assertThat(auction.getFinalAmount()).isEqualByComparingTo("80.00");
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        InOrder order = inOrder(resolver, auctions, ledger);
        order.verify(resolver).resolve(ORG_A, auction.getId(), candidates(confirmed));
        order.verify(auctions).saveAndFlush(auction);
        order.verify(ledger).registerSettlement(ORG_A, auction.getId(), List.of(11L, 13L));
    }

    @Test
    void evaluate_should_reportTieDrawn_when_theResolutionWasDrawn() {
        AuctionEntity auction = evaluating(0L);
        List<AuctionBidEntity> confirmed = List.of(bid(auction, 21L, "90.00"), bid(auction, 22L, "90.00"),
                bid(auction, 23L, "10.00"));
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.empty());
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG_A, auction.getId(), AuctionBidStatus.confirmed()))
                .thenReturn(confirmed);
        when(resolver.resolve(ORG_A, auction.getId(), candidates(confirmed))).thenReturn(AuctionWinnerResolutionEntity.drawn(ORG_A, auction.getId(), List.of(21L, 22L), new BigDecimal("90.00"), "SERVER_DIE", 1, NOW));

        AuctionWinnerEvaluationWriter.Outcome outcome = writer.evaluate(ORG_A, auction.getId(), 0L);

        assertThat(outcome).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.TIE_DRAWN);
        assertThat(auction.getWinnerBidId()).isEqualTo(22L);
        verify(ledger).registerSettlement(ORG_A, auction.getId(), List.of(21L, 23L));
    }

    @Test
    void evaluate_should_registerNoLosers_when_theOnlyConfirmedBidWins() {
        AuctionEntity auction = evaluating(0L);
        List<AuctionBidEntity> confirmed = List.of(bid(auction, 31L, "40.00"));
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.empty());
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG_A, auction.getId(), AuctionBidStatus.confirmed()))
                .thenReturn(confirmed);
        when(resolver.resolve(ORG_A, auction.getId(), candidates(confirmed)))
                .thenReturn(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), 31L, new BigDecimal("40.00"), NOW));

        writer.evaluate(ORG_A, auction.getId(), 0L);

        verify(ledger).registerSettlement(ORG_A, auction.getId(), List.of());
    }

    @Test
    void evaluate_should_skip_when_theSettlementIsAlreadyRegistered() {
        AuctionEntity auction = evaluating(0L);
        AuctionWinnerResolutionEntity registered = AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), 12L,
                BigDecimal.TEN, NOW);
        registered.markSettlementRegistered(NOW);
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.of(registered));

        assertThat(writer.evaluate(ORG_A, auction.getId(), 0L)).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        verify(resolver, never()).resolve(any(), any(), anyCollection());
        verify(auctions, never()).saveAndFlush(any());
        verifyNoInteractions(ledger);
    }

    @Test
    void evaluate_should_skip_when_noConfirmedBidRemains() {
        AuctionEntity auction = evaluating(0L);
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.empty());
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG_A, auction.getId(), AuctionBidStatus.confirmed()))
                .thenReturn(List.of());

        assertThat(writer.evaluate(ORG_A, auction.getId(), 0L))
                .isEqualTo(AuctionWinnerEvaluationWriter.Outcome.NO_CONFIRMED_BIDS);

        verify(resolver, never()).resolve(any(), any(), anyCollection());
        verify(auctions, never()).saveAndFlush(any());
        verifyNoInteractions(ledger);
    }

    @Test
    void evaluate_should_skip_when_theAuctionNoLongerExists() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndId(ORG_A, id)).thenReturn(Optional.empty());

        assertThat(writer.evaluate(ORG_A, id, 0L)).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        verifyNoInteractions(bids, resolver, ledger);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "EVALUATING_WINNER", mode = EnumSource.Mode.EXCLUDE)
    void evaluate_should_skip_when_theAuctionIsNoLongerEvaluatingItsWinner(AuctionStatus status) {
        AuctionEntity auction = evaluating(1L);
        auction.setStatus(status);
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));

        assertThat(writer.evaluate(ORG_A, auction.getId(), 1L)).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        assertThat(auction.getStatus()).isEqualTo(status);
        assertThat(auction.getWinnerBidId()).isNull();
        verifyNoInteractions(bids, resolver, ledger);
        verify(auctions, never()).saveAndFlush(any());
    }

    @Test
    void evaluate_should_skip_when_theVersionChangedSinceTheSweepReadIt() {
        AuctionEntity auction = evaluating(4L);
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));

        assertThat(writer.evaluate(ORG_A, auction.getId(), 3L)).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        verifyNoInteractions(bids, resolver, ledger);
    }

    @Test
    void evaluate_should_failWithoutRegistering_when_anotherWinnerIsAlreadyRecorded() {
        AuctionEntity auction = evaluating(0L);
        auction.recordWinner(99L, BigDecimal.TEN);
        List<AuctionBidEntity> confirmed = List.of(bid(auction, 11L, "50.00"));
        when(auctions.findByOrganizationIdAndId(ORG_A, auction.getId())).thenReturn(Optional.of(auction));
        when(resolver.find(ORG_A, auction.getId())).thenReturn(Optional.empty());
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG_A, auction.getId(), AuctionBidStatus.confirmed()))
                .thenReturn(confirmed);
        when(resolver.resolve(ORG_A, auction.getId(), candidates(confirmed)))
                .thenReturn(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), 11L, new BigDecimal("50.00"), NOW));

        assertThatThrownBy(() -> writer.evaluate(ORG_A, auction.getId(), 0L)).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(ledger);
    }

    private static List<AuctionBidCandidate> candidates(List<AuctionBidEntity> confirmed) {
        return confirmed.stream().map(bid -> new AuctionBidCandidate(bid.getId(), bid.getAmount())).toList();
    }

    private static AuctionBidEntity bid(AuctionEntity auction, long id, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-" + id, new BigDecimal(amount));
        ReflectionTestUtils.setField(bid, "id", id);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bid;
    }

    private static AuctionEntity evaluating(long version) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        auction.setStatus(AuctionStatus.EVALUATING_WINNER);
        auction.setStartsAt(NOW.minusHours(2));
        auction.setEndsAt(NOW.minusHours(1));
        return auction;
    }
}
