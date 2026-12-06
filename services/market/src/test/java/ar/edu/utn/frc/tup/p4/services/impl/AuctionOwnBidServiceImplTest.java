package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuctionOwnBidServiceImplTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = "student-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");

    @Mock private AuctionBidRepository bids;
    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidExclusionRepository exclusions;
    @Mock private PurchaseValidationService purchaseValidationService;
    @InjectMocks private AuctionOwnBidServiceImpl service;

    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setCourseId(COURSE);
    }

    @Test
    void getOwnBid_should_returnConfirmedBid() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(bid(AuctionBidStatus.ACTIVE)));

        AuctionOwnBidResponseDto response = service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, " " + STUDENT + " ");

        assertThat(response.bidId()).isEqualTo(9L);
        assertThat(response.amount()).isEqualByComparingTo("125.00");
        verify(purchaseValidationService).validateStudentCanPurchase(COURSE, STUDENT);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"ACTIVE", "OUTBID", "WINNING"})
    void getOwnBid_should_throwNotFound_when_bidIsNotConfirmed(AuctionBidStatus status) {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.of(bid(status)));

        assertThatThrownBy(() -> service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionOwnBidNotFoundException.class);
    }

    @Test
    void getOwnBid_should_throwNotFound_when_studentNeverBid() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionOwnBidNotFoundException.class);
    }

    @Test
    void getOwnBid_should_answerTheLiveReEntry_andNeverLookAtTheLatestRow() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        AuctionBidEntity reEntry = bid(AuctionBidStatus.ACTIVE);
        ReflectionTestUtils.setField(reEntry, "id", 12L);
        when(bids.findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.of(reEntry));

        AuctionOwnBidResponseDto response = service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.bidId()).isEqualTo(12L);
        verify(bids, never()).findLatestBid(any(), any(), any());
    }

    @Test
    void getOwnBid_should_throwNotFound_when_theOnlyRowWasWithdrawn() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionOwnBidNotFoundException.class);
        verify(bids, never()).findLatestBid(any(), any(), any());
    }

    @Test
    void getOwnBid_should_throwAuctionNotFound_when_auctionIsNotInCourse() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionNotFoundException.class);
        verify(bids, never()).findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT);
    }

    @Test
    void getOwnBid_should_throwExcluded_when_studentIsExcluded() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(TestOrganizations.ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(mock(AuctionBidExclusionEntity.class)));

        assertThatThrownBy(() -> service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionBidStudentExcludedException.class);
        verify(bids, never()).findLiveBid(TestOrganizations.ORG_A, AUCTION_ID, STUDENT);
    }

    private AuctionBidEntity bid(AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("125.00"));
        ReflectionTestUtils.setField(bid, "id", 9L);
        bid.setStatus(status);
        return bid;
    }
}
