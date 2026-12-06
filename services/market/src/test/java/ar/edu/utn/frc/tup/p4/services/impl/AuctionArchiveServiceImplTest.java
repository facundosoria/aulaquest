package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Draft, scheduled and open auctions of an archived cohort are cancelled; only
 * the open ones release bid holds (US-8398 T02 / Task-8421, issue #357).
 */
@ExtendWith(MockitoExtension.class)
class AuctionArchiveServiceImplTest {

    private static final String COURSE_ID = "84210000-0000-4000-8000-000000000001";

    /** Every state the archive locks: the cancellable ones and the settling ones (#357, Task #14266). */
    private static final Set<AuctionStatus> CANCELLABLE = EnumSet.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED,
            AuctionStatus.OPEN, AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
            AuctionStatus.FAILED_SETTLEMENT);

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidReleaser releaser;
    @Mock private AuctionNoticePublisher notices;
    @Mock private SettlingAuctionCanceller canceller;

    private AuctionArchiveServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuctionArchiveServiceImpl(auctions, releaser, notices, canceller);
    }

    @Test
    void eachOpenAuctionIsCancelledThenItsBidHoldsAreReleased() {
        AuctionEntity first = auction(AuctionStatus.OPEN);
        AuctionEntity second = auction(AuctionStatus.OPEN);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(first, second));
        when(auctions.saveAndFlush(first)).thenReturn(first);
        when(auctions.saveAndFlush(second)).thenReturn(second);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(2);

        assertThat(first.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(second.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        InOrder order = inOrder(auctions, releaser);
        order.verify(auctions).saveAndFlush(first);
        order.verify(releaser).releaseBidHolds(first, BankHoldReleaseReason.AUCTION_CANCELLED);
        order.verify(auctions).saveAndFlush(second);
        order.verify(releaser).releaseBidHolds(second, BankHoldReleaseReason.AUCTION_CANCELLED);
    }

    @Test
    void draftAndScheduledAuctionsAreCancelledWithoutReleasingAnything() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        AuctionEntity scheduled = auction(AuctionStatus.SCHEDULED);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(draft, scheduled));
        when(auctions.saveAndFlush(draft)).thenReturn(draft);
        when(auctions.saveAndFlush(scheduled)).thenReturn(scheduled);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(2);

        assertThat(draft.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(scheduled.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        verify(releaser, never()).releaseBidHolds(any(), any());
        // The publisher decides that a never-opened auction gets no notice.
        verify(notices).cancelled(draft, AuctionCancelCause.COURSE_ARCHIVED);
        verify(notices).cancelled(scheduled, AuctionCancelCause.COURSE_ARCHIVED);
    }

    @Test
    void mixedCohortReleasesOnlyTheOpenAuction() {
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        AuctionEntity open = auction(AuctionStatus.OPEN);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(draft, open));
        when(auctions.saveAndFlush(draft)).thenReturn(draft);
        when(auctions.saveAndFlush(open)).thenReturn(open);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(2);

        verify(releaser).releaseBidHolds(open, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(releaser, never()).releaseBidHolds(draft, BankHoldReleaseReason.AUCTION_CANCELLED);
    }

    @Test
    void cohortWithoutCancellableAuctionsChangesNothing() {
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of());

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isZero();
        verifyNoInteractions(releaser);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "OPEN"})
    void everyCancellableStateEndsCancelledAndOnlyOpenReleases(AuctionStatus status) {
        AuctionEntity auction = auction(status);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(auction));
        when(auctions.saveAndFlush(auction)).thenReturn(auction);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(1);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        verify(releaser, times(status == AuctionStatus.OPEN ? 1 : 0))
                .releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(notices).cancelled(auction, AuctionCancelCause.COURSE_ARCHIVED);
    }

    @Test
    void queriesOnlyTheCancellableStatesOfTheEventOrganization() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<AuctionStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(eq(TestOrganizations.ORG_B),
                eq(COURSE_ID), statuses.capture())).thenReturn(List.of());

        service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_B, COURSE_ID);

        assertThat(statuses.getValue()).containsExactlyInAnyOrder(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED,
                AuctionStatus.OPEN, AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
                AuctionStatus.FAILED_SETTLEMENT);
        // A charge that already won, and terminal states, are never locked nor touched by the archive
        assertThat(statuses.getValue()).doesNotContain(AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS,
                AuctionStatus.CLOSED, AuctionStatus.MARKED_DESERTED, AuctionStatus.CANCELLED);
        verify(auctions, never()).findByOrganizationIdAndCourseIdAndStatusInForUpdate(eq(TestOrganizations.ORG_A),
                any(), any());
    }

    @Test
    void openAuctionWithoutBidsIsStillCancelledAndAnnounced() {
        AuctionEntity open = auction(AuctionStatus.OPEN);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(open));
        when(auctions.saveAndFlush(open)).thenReturn(open);
        when(releaser.releaseBidHolds(open, BankHoldReleaseReason.AUCTION_CANCELLED)).thenReturn(0);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(1);

        assertThat(open.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        verify(notices).cancelled(open, AuctionCancelCause.COURSE_ARCHIVED);
    }

    @Test
    void eachAuctionIsSavedThenReleasedThenAnnounced() {
        AuctionEntity open = auction(AuctionStatus.OPEN);
        AuctionEntity draft = auction(AuctionStatus.DRAFT);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(open, draft));
        when(auctions.saveAndFlush(open)).thenReturn(open);
        when(auctions.saveAndFlush(draft)).thenReturn(draft);

        service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID);

        InOrder order = inOrder(auctions, releaser, notices);
        order.verify(auctions).findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A,
                COURSE_ID, CANCELLABLE);
        order.verify(auctions).saveAndFlush(open);
        order.verify(releaser).releaseBidHolds(open, BankHoldReleaseReason.AUCTION_CANCELLED);
        order.verify(notices).cancelled(open, AuctionCancelCause.COURSE_ARCHIVED);
        order.verify(auctions).saveAndFlush(draft);
        order.verify(notices).cancelled(draft, AuctionCancelCause.COURSE_ARCHIVED);
        order.verifyNoMoreInteractions();
    }

    @Test
    void releaseAndNoticeUseTheSavedAuction() {
        AuctionEntity open = auction(AuctionStatus.OPEN);
        AuctionEntity saved = auction(AuctionStatus.CANCELLED);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(open));
        when(auctions.saveAndFlush(open)).thenReturn(saved);

        service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID);

        verify(releaser).releaseBidHolds(same(saved), eq(BankHoldReleaseReason.AUCTION_CANCELLED));
        verify(notices).cancelled(same(saved), eq(AuctionCancelCause.COURSE_ARCHIVED));
        verify(releaser, never()).releaseBidHolds(same(open), any());
    }

    @Test
    void failedReleaseStopsTheArchiveSoTheEventIsRetried() {
        AuctionEntity first = auction(AuctionStatus.OPEN);
        AuctionEntity second = auction(AuctionStatus.OPEN);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(first, second));
        when(auctions.saveAndFlush(first)).thenReturn(first);
        IllegalStateException failure = new IllegalStateException("outbox down");
        doThrow(failure).when(releaser).releaseBidHolds(first, BankHoldReleaseReason.AUCTION_CANCELLED);

        assertThatThrownBy(() -> service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID))
                .isSameAs(failure);

        // The exception rolls the transaction back: nothing is announced and the rest is not processed
        verifyNoInteractions(notices);
        verify(auctions, never()).saveAndFlush(second);
    }

    @Test
    void auctionAwaitingItsChargeIsCancelledByTheCanceller() {
        AuctionEntity evaluating = auction(AuctionStatus.EVALUATING_WINNER);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(evaluating));

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(1);

        verify(canceller).cancel(evaluating);
        verify(auctions, never()).saveAndFlush(any());
        verifyNoInteractions(releaser, notices);
    }

    @Test
    void failedSettlementWithoutAConfirmedChargeIsCancelled() {
        AuctionEntity failed = auction(AuctionStatus.FAILED_SETTLEMENT);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(failed));
        when(canceller.chargeConfirmed(failed)).thenReturn(false);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isEqualTo(1);

        verify(canceller).cancel(failed);
    }

    @Test
    void failedSettlementWhoseChargeWonIsLeftAlone() {
        AuctionEntity failed = auction(AuctionStatus.FAILED_SETTLEMENT);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(failed));
        when(canceller.chargeConfirmed(failed)).thenReturn(true);

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isZero();

        verify(canceller, never()).cancel(any());
        assertThat(failed.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        verifyNoInteractions(releaser, notices);
        verify(auctions, never()).saveAndFlush(any());
    }

    @Test
    void auctionWithItsChargeInFlightIsFlaggedNotCancelled() {
        AuctionEntity confirming = auction(AuctionStatus.CONFIRMING_LEDGER);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusInForUpdate(TestOrganizations.ORG_A, COURSE_ID,
                CANCELLABLE)).thenReturn(List.of(confirming));

        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, COURSE_ID)).isZero();

        assertThat(confirming.isCancelPending()).isTrue();
        assertThat(confirming.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        verify(auctions).saveAndFlush(confirming);
        verifyNoInteractions(canceller, releaser, notices);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void blankCohortIsIgnored(String courseId) {
        assertThat(service.cancelAuctionsOnCohortArchived(TestOrganizations.ORG_A, courseId)).isZero();
        verifyNoInteractions(auctions, releaser);
    }

    private static AuctionEntity auction(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(status);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).build());
        return auction;
    }
}
