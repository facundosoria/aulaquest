package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ItemCreditOwnerResolver;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Unit tests for {@link ItemCreditOwnerResolverImpl} (US-9472 T04 part b;
 * item-provisioning spec "Item credit owner resolution"): an
 * {@code ITEM_CREDITED} source reference resolves to its order, or to the
 * student's contribution to the goal whose {@code goal_ref} it is.
 */
@ExtendWith(MockitoExtension.class)
class ItemCreditOwnerResolverImplTest {

    private static final UUID REFERENCE = UUID.fromString("0b7e9a52-4f1d-4c3e-9a6b-2d8f1e0c7a35");
    private static final String STUDENT_ID = "usr-student-001";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private AuctionBidRepository auctionBidRepository;

    @InjectMocks
    private ItemCreditOwnerResolverImpl resolver;

    private AuctionEntity auctionWithWinner(Long winnerBidId) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", REFERENCE);
        ReflectionTestUtils.setField(auction, "winnerBidId", winnerBidId);
        auction.setOrganizationId(ORG_A);
        return auction;
    }

    private static AuctionBidEntity bidOf(String studentId) {
        AuctionBidEntity bid = org.mockito.Mockito.mock(AuctionBidEntity.class);
        when(bid.getStudentId()).thenReturn(studentId);
        return bid;
    }

    @Test
    @DisplayName("resolve: the auction id with the winner's student resolves to the auction and its winning bid")
    void resolve_shouldReturnAuctionWinner_whenReferenceIsAnAuctionAndTheStudentWonIt() {
        when(auctionRepository.findById(REFERENCE)).thenReturn(Optional.of(auctionWithWinner(7L)));
        AuctionBidEntity winnerBid = bidOf(STUDENT_ID);
        when(auctionBidRepository.findById(7L)).thenReturn(Optional.of(winnerBid));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner = resolver.resolve(REFERENCE.toString(), STUDENT_ID);

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.AuctionWinner(REFERENCE, 7L, ORG_A));
    }

    @Test
    @DisplayName("resolve: the hold order id of a re-entered winner resolves to its auction and winning bid")
    void resolve_shouldReturnAuctionWinner_whenReferenceIsTheHoldOrderIdOfTheWinningBid() {
        UUID holdOrderId = UUID.fromString("5d0c1c1e-8f35-4a6e-b0f5-9f7e3c2a1b11");
        AuctionBidEntity winnerBid = org.mockito.Mockito.mock(AuctionBidEntity.class);
        when(winnerBid.getId()).thenReturn(7L);
        when(winnerBid.getAuctionId()).thenReturn(REFERENCE);
        when(auctionRepository.findById(holdOrderId)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldOrderIdAndStudentId(holdOrderId, STUDENT_ID))
                .thenReturn(Optional.of(winnerBid));
        when(auctionRepository.findById(REFERENCE)).thenReturn(Optional.of(auctionWithWinner(7L)));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner = resolver.resolve(holdOrderId.toString(), STUDENT_ID);

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.AuctionWinner(REFERENCE, 7L, ORG_A));
    }

    @Test
    @DisplayName("resolve: the hold order id of a bid that did not win resolves to no owner")
    void resolve_shouldReturnEmpty_whenTheHoldOrderIdBelongsToABidThatDidNotWin() {
        UUID holdOrderId = UUID.fromString("5d0c1c1e-8f35-4a6e-b0f5-9f7e3c2a1b11");
        AuctionBidEntity losingBid = org.mockito.Mockito.mock(AuctionBidEntity.class);
        when(losingBid.getId()).thenReturn(8L);
        when(losingBid.getAuctionId()).thenReturn(REFERENCE);
        when(auctionRepository.findById(holdOrderId)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldOrderIdAndStudentId(holdOrderId, STUDENT_ID))
                .thenReturn(Optional.of(losingBid));
        when(auctionRepository.findById(REFERENCE)).thenReturn(Optional.of(auctionWithWinner(7L)));

        assertThat(resolver.resolve(holdOrderId.toString(), STUDENT_ID)).isEmpty();
    }

    @Test
    @DisplayName("resolve: a hold order id with another student resolves to no owner")
    void resolve_shouldReturnEmpty_whenTheHoldOrderIdIsNotTheStudents() {
        UUID holdOrderId = UUID.fromString("5d0c1c1e-8f35-4a6e-b0f5-9f7e3c2a1b11");
        when(auctionRepository.findById(holdOrderId)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldOrderIdAndStudentId(holdOrderId, STUDENT_ID))
                .thenReturn(Optional.empty());

        assertThat(resolver.resolve(holdOrderId.toString(), STUDENT_ID)).isEmpty();
    }

    @Test
    @DisplayName("resolve: the auction id with another bidder's student resolves to no owner")
    void resolve_shouldReturnEmpty_whenTheStudentIsNotTheWinner() {
        when(auctionRepository.findById(REFERENCE)).thenReturn(Optional.of(auctionWithWinner(7L)));
        AuctionBidEntity winnerBid = bidOf("another-student");
        when(auctionBidRepository.findById(7L)).thenReturn(Optional.of(winnerBid));

        assertThat(resolver.resolve(REFERENCE.toString(), STUDENT_ID)).isEmpty();
    }

    @Test
    @DisplayName("resolve: an auction with no winner recorded resolves to no owner")
    void resolve_shouldReturnEmpty_whenTheAuctionHasNoWinner() {
        when(auctionRepository.findById(REFERENCE)).thenReturn(Optional.of(auctionWithWinner(null)));

        assertThat(resolver.resolve(REFERENCE.toString(), STUDENT_ID)).isEmpty();
        verifyNoInteractions(auctionBidRepository);
    }

    @Test
    @DisplayName("resolve: an auction reference without a student resolves to no owner")
    void resolve_shouldNotLookUpAuctions_whenThereIsNoStudent() {
        when(orderRepository.findByOrderRef(REFERENCE)).thenReturn(Optional.empty());

        assertThat(resolver.resolve(REFERENCE.toString(), " ")).isEmpty();
        verifyNoInteractions(auctionRepository);
    }

    @Test
    @DisplayName("resolve: an active order's orderRef resolves to that order, without looking up contributions")
    void resolve_shouldReturnOrder_whenReferenceIsAnActiveOrderRef() {
        when(orderRepository.findByOrderRef(REFERENCE))
                .thenReturn(Optional.of(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).orderRef(REFERENCE).deleted(false).build()));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner = resolver.resolve(REFERENCE.toString(), STUDENT_ID);

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.Order(42L, ORG_A));
        verifyNoInteractions(goalContributionRepository);
    }

    @Test
    @DisplayName("resolve: a numeric reference resolves to the active order with that id, without looking up contributions")
    void resolve_shouldReturnOrder_whenReferenceIsANumericOrderId() {
        when(orderRepository.findByIdAndDeletedFalse(42L))
                .thenReturn(Optional.of(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).deleted(false).build()));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner = resolver.resolve("42", STUDENT_ID);

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.Order(42L, ORG_A));
        verifyNoInteractions(goalContributionRepository);
    }

    @Test
    @DisplayName("resolve: a numeric reference with no active order resolves to no owner, without looking up contributions")
    void resolve_shouldReturnEmpty_whenNumericOrderIsNotFound() {
        when(orderRepository.findByIdAndDeletedFalse(999999L)).thenReturn(Optional.empty());

        assertThat(resolver.resolve("999999", STUDENT_ID)).isEmpty();
        verifyNoInteractions(goalContributionRepository);
    }

    @Test
    @DisplayName("resolve: a goal_ref resolves to the student's contribution to that goal")
    void resolve_shouldReturnGoalContribution_whenReferenceIsAGoalRefWithTheStudentContribution() {
        when(orderRepository.findByOrderRef(REFERENCE)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByGoalRefAndStudentId(REFERENCE, STUDENT_ID))
                .thenReturn(Optional.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).studentId(STUDENT_ID).build()));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner = resolver.resolve(REFERENCE.toString(), STUDENT_ID);

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(7L, ORG_A));
    }

    @Test
    @DisplayName("resolve: a soft-deleted order's orderRef is not an owner, so contributions are looked up")
    void resolve_shouldLookUpContributions_whenOrderIsSoftDeleted() {
        when(orderRepository.findByOrderRef(REFERENCE))
                .thenReturn(Optional.of(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).orderRef(REFERENCE).deleted(true).build()));
        when(goalContributionRepository.findByGoalRefAndStudentId(REFERENCE, STUDENT_ID))
                .thenReturn(Optional.empty());

        assertThat(resolver.resolve(REFERENCE.toString(), STUDENT_ID)).isEmpty();
    }

    @Test
    @DisplayName("resolve: a goal_ref with no contribution of that student resolves to no owner")
    void resolve_shouldReturnEmpty_whenStudentHasNoContributionToTheGoal() {
        when(orderRepository.findByOrderRef(REFERENCE)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByGoalRefAndStudentId(REFERENCE, "usr-other"))
                .thenReturn(Optional.empty());

        assertThat(resolver.resolve(REFERENCE.toString(), "usr-other")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("resolve: a UUID matching no order with no student resolves to no owner, without looking up contributions")
    void resolve_shouldReturnEmpty_withoutLookingUpContributions_whenStudentIsMissing(String studentId) {
        when(orderRepository.findByOrderRef(REFERENCE)).thenReturn(Optional.empty());

        assertThat(resolver.resolve(REFERENCE.toString(), studentId)).isEmpty();
        verifyNoInteractions(goalContributionRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "non-existent-order-id"})
    @DisplayName("resolve: a missing reference, or one that is neither a UUID nor a number, resolves to no owner")
    void resolve_shouldReturnEmpty_withoutQuerying_whenReferenceIsMissingOrInvalid(String sourceReferenceId) {
        assertThat(resolver.resolve(sourceReferenceId, STUDENT_ID)).isEmpty();
        verifyNoInteractions(orderRepository, goalContributionRepository);
    }

    @Test
    @DisplayName("resolve: the reference and the student are trimmed before looking up")
    void resolve_shouldTrimReferenceAndStudent() {
        when(orderRepository.findByOrderRef(REFERENCE)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByGoalRefAndStudentId(REFERENCE, STUDENT_ID))
                .thenReturn(Optional.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).studentId(STUDENT_ID).build()));

        Optional<ItemCreditOwnerResolver.ItemCreditOwner> owner =
                resolver.resolve("  " + REFERENCE + "  ", " " + STUDENT_ID + " ");

        assertThat(owner).contains(new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(7L, ORG_A));
    }

    @Test
    @DisplayName("ItemCreditOwner: an owner cannot be built without its identifier")
    void itemCreditOwner_shouldRequireItsIdentifier() {
        assertThatNullPointerException().isThrownBy(() -> new ItemCreditOwnerResolver.ItemCreditOwner.Order(null, ORG_A));
        assertThatNullPointerException()
                .isThrownBy(() -> new ItemCreditOwnerResolver.ItemCreditOwner.GoalContribution(null, ORG_A));
    }
}
