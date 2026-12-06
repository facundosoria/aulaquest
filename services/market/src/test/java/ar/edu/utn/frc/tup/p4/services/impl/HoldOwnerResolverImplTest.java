package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.HoldOwnerResolver;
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

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Unit tests for {@link HoldOwnerResolverImpl} (US-9472 T05; bank-hold spec
 * "Hold owner resolution by hold_id"): an Accounting {@code hold_id} resolves
 * to the order, the goal contribution or the auction bid that holds it, in
 * that order (US-11436 T04: bids are looked up last).
 */
@ExtendWith(MockitoExtension.class)
class HoldOwnerResolverImplTest {

    private static final String HOLD_ID = "hld-77";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @Mock
    private AuctionBidRepository auctionBidRepository;

    @InjectMocks
    private HoldOwnerResolverImpl resolver;

    @Test
    @DisplayName("resolve: an order's hold_id resolves to that order, with the organization of the order")
    void resolve_shouldReturnOrder_whenAnOrderHoldsTheHold() {
        when(goalContributionRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(orderRepository.findByHoldId(HOLD_ID))
                .thenReturn(Optional.of(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).holdId(HOLD_ID).build()));

        Optional<HoldOwnerResolver.HoldOwner> owner = resolver.resolve(HOLD_ID);

        assertThat(owner).contains(new HoldOwnerResolver.HoldOwner.Order(7L, ORG_A));
    }

    @Test
    @DisplayName("resolve: a goal contribution's hold_id resolves to that contribution of its organization")
    void resolve_shouldReturnGoalContribution_whenOnlyAContributionHoldsTheHold() {
        when(orderRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByHoldId(HOLD_ID))
                .thenReturn(Optional.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).holdId(HOLD_ID).build()));

        Optional<HoldOwnerResolver.HoldOwner> owner = resolver.resolve(HOLD_ID);

        assertThat(owner).contains(new HoldOwnerResolver.HoldOwner.GoalContribution(42L, ORG_A));
    }

    @Test
    @DisplayName("resolve: an auction bid's hold_id resolves to that bid and its organization (US-11436 T04)")
    void resolve_shouldReturnAuctionBid_whenOnlyABidHoldsTheHold() {
        AuctionBidEntity bid = mock(AuctionBidEntity.class);
        when(bid.getId()).thenReturn(11L);
        when(bid.getOrganizationId()).thenReturn(ORG_A);
        when(orderRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(goalContributionRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.of(bid));

        Optional<HoldOwnerResolver.HoldOwner> owner = resolver.resolve(HOLD_ID);

        assertThat(owner).contains(new HoldOwnerResolver.HoldOwner.AuctionBid(11L, ORG_A));
    }

    @Test
    @DisplayName("resolve: the owner carries the organization of its own row, whichever it is")
    void resolve_shouldCarryTheOrganizationOfTheRow() {
        when(goalContributionRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());
        when(orderRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.of(
                OrderEntity.builder().organizationId(TestOrganizations.ORG_B).id(7L).holdId(HOLD_ID).build()));

        assertThat(resolver.resolve(HOLD_ID)).contains(new HoldOwnerResolver.HoldOwner.Order(7L, TestOrganizations.ORG_B));
    }

    @Test
    @DisplayName("resolve: a hold_id held by two different rows is ambiguous and rejected, not attributed to one")
    void resolve_shouldReject_whenTwoRowsHoldTheHold() {
        when(orderRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.of(
                OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).holdId(HOLD_ID).build()));
        when(goalContributionRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.of(
                GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_B).id(42L).holdId(HOLD_ID).build()));
        when(auctionBidRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolve(HOLD_ID))
                .isInstanceOf(MalformedEventException.class).hasMessageContaining("Ambiguous");
    }

    @Test
    @DisplayName("resolve: a hold_id nobody holds resolves to no owner")
    void resolve_shouldReturnEmpty_whenNobodyHoldsTheHold() {
        when(orderRepository.findByHoldId("hld-unknown")).thenReturn(Optional.empty());
        when(goalContributionRepository.findByHoldId("hld-unknown")).thenReturn(Optional.empty());
        when(auctionBidRepository.findByHoldId("hld-unknown")).thenReturn(Optional.empty());

        assertThat(resolver.resolve("hld-unknown")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("resolve: a missing hold_id resolves to no owner without querying")
    void resolve_shouldReturnEmpty_withoutQuerying_whenHoldIdIsMissing(String holdId) {
        assertThat(resolver.resolve(holdId)).isEmpty();
        verifyNoInteractions(orderRepository, goalContributionRepository, auctionBidRepository);
    }

    @Test
    @DisplayName("HoldOwner: an owner cannot be built without its identifier")
    void holdOwner_shouldRequireItsIdentifier() {
        assertThatNullPointerException().isThrownBy(() -> new HoldOwnerResolver.HoldOwner.Order(null, ORG_A));
        assertThatNullPointerException().isThrownBy(() -> new HoldOwnerResolver.HoldOwner.GoalContribution(null, ORG_A));
        assertThatNullPointerException().isThrownBy(() -> new HoldOwnerResolver.HoldOwner.AuctionBid(null, ORG_A));
    }
}
