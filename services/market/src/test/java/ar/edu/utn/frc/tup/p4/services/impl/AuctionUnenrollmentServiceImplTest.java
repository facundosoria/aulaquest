package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit tests for {@link AuctionUnenrollmentServiceImpl} (US-8398 T03 / Task-8422). */
@ExtendWith(MockitoExtension.class)
class AuctionUnenrollmentServiceImplTest {

    private static final String COURSE_ID = "cohort-8422";
    private static final String STUDENT = "student-8422";
    private static final String FINGERPRINT = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff";
    private static final LocalDateTime AT = LocalDateTime.of(2026, 10, 22, 3, 0);

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionBidAttemptRepository attempts;
    @Mock private AuctionBidExclusionRepository exclusions;
    @Mock private AuctionBidStandings standings;
    private AuctionUnenrollmentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuctionUnenrollmentServiceImpl(auctions, bids, attempts, exclusions, standings,
                Clock.fixed(Instant.parse("2026-10-23T12:00:00Z"), ZoneOffset.UTC));
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "ACTIVE", "OUTBID", "WINNING"})
    @DisplayName("A bid that counts or holds coins is released and the student is excluded")
    void withdrawableBidIsReleasedAndExcluded(AuctionBidStatus status) {
        AuctionEntity auction = auction();
        AuctionBidEntity bid = bid(auction, status);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(ORG_A, COURSE_ID, AuctionStatus.OPEN)).thenReturn(List.of(auction));
        when(bids.findLatestBid(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, auction.getId(), STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.empty());

        int withdrawn = service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, STUDENT, AT);

        assertThat(withdrawn).isOne();
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        ArgumentCaptor<AuctionBidExclusionEntity> saved = ArgumentCaptor.forClass(AuctionBidExclusionEntity.class);
        verify(exclusions).save(saved.capture());
        assertThat(saved.getValue().getAuctionId()).isEqualTo(auction.getId());
        assertThat(saved.getValue().getStudentId()).isEqualTo(STUDENT);
        assertThat(saved.getValue().getReason()).isEqualTo(AuctionBidExclusionReason.UNENROLLED);
        assertThat(saved.getValue().getExcludedAt()).isEqualTo(AT);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        if (status.isConfirmed()) {
            verify(standings).refresh(auction, LocalDateTime.of(2026, 10, 23, 12, 0));
        } else {
            verifyNoInteractions(standings);
        }
    }

    @Test
    @DisplayName("An already released bid keeps its state and still excludes the student")
    void releasedBidStillExcludes() {
        AuctionEntity auction = auction();
        AuctionBidEntity bid = bid(auction, AuctionBidStatus.RELEASED);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(ORG_A, COURSE_ID, AuctionStatus.OPEN)).thenReturn(List.of(auction));
        when(bids.findLatestBid(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, auction.getId(), STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.empty());

        assertThat(service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, STUDENT, AT)).isOne();
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(exclusions).save(any());
        verifyNoInteractions(standings);
    }

    @Test
    @DisplayName("A pending request without a bid is rejected and excludes the student")
    void pendingRequestIsRejected() {
        AuctionEntity auction = auction();
        AuctionBidAttemptEntity pending = AuctionBidAttemptEntity.pending(ORG_A, auction.getId(), STUDENT,
                BigDecimal.TEN, "key", FINGERPRINT);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(ORG_A, COURSE_ID, AuctionStatus.OPEN)).thenReturn(List.of(auction));
        when(bids.findLatestBid(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, auction.getId(), STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.of(pending));
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.empty());

        assertThat(service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, STUDENT, AT)).isOne();
        assertThat(pending.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        verify(exclusions).save(any());
        verifyNoInteractions(standings);
    }

    @Test
    @DisplayName("An auction without the student's bid, or with only a rejected one, is not touched")
    void noParticipationNoExclusion() {
        AuctionEntity withoutBid = auction();
        AuctionEntity rejectedOnly = auction();
        AuctionBidEntity rejected = bid(rejectedOnly, AuctionBidStatus.REJECTED);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(ORG_A, COURSE_ID, AuctionStatus.OPEN))
                .thenReturn(List.of(withoutBid, rejectedOnly));
        when(bids.findLatestBid(ORG_A, withoutBid.getId(), STUDENT)).thenReturn(Optional.empty());
        when(bids.findLatestBid(ORG_A, rejectedOnly.getId(), STUDENT)).thenReturn(Optional.of(rejected));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(any(), any(), any(), any())).thenReturn(Optional.empty());

        assertThat(service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, STUDENT, AT)).isZero();
        assertThat(rejected.getStatus()).isEqualTo(AuctionBidStatus.REJECTED);
        verify(exclusions, never()).save(any());
    }

    @Test
    @DisplayName("An existing exclusion is not written twice")
    void existingExclusionIsKept() {
        AuctionEntity auction = auction();
        AuctionBidEntity bid = bid(auction, AuctionBidStatus.RELEASED);
        when(auctions.findByOrganizationIdAndCourseIdAndStatusForUpdate(ORG_A, COURSE_ID, AuctionStatus.OPEN)).thenReturn(List.of(auction));
        when(bids.findLatestBid(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, auction.getId(), STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, auction.getId(), STUDENT)).thenReturn(Optional.of(
                AuctionBidExclusionEntity.exclude(ORG_A, auction.getId(), STUDENT, AuctionBidExclusionReason.UNENROLLED, AT)));

        service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, STUDENT, AT);

        verify(exclusions, never()).save(any());
    }

    @Test
    @DisplayName("A blank cohort or student does nothing")
    void blankInputDoesNothing() {
        assertThat(service.withdrawStudentFromOpenAuctions(ORG_A, " ", STUDENT, AT)).isZero();
        assertThat(service.withdrawStudentFromOpenAuctions(ORG_A, COURSE_ID, null, AT)).isZero();
        verifyNoInteractions(auctions, bids, attempts, exclusions, standings);
    }

    private static AuctionEntity auction() {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setStatus(AuctionStatus.OPEN);
        return auction;
    }

    private static AuctionBidEntity bid(AuctionEntity auction, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, STUDENT, BigDecimal.TEN);
        bid.setStatus(status);
        return bid;
    }
}
