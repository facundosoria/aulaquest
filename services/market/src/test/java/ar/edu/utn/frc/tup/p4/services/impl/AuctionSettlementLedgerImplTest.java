package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Auction settlement ledger primitives")
class AuctionSettlementLedgerImplTest {

    private static final UUID AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000004");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0, 0, 123_456_789);
    private static final LocalDateTime NOW_MICROS = LocalDateTime.of(2026, 10, 21, 12, 0, 0, 123_456_000);
    private static final AuctionSettlementStepStatus CONFIRMED = AuctionSettlementStepStatus.CONFIRMED;
    private static final Long WINNER = 7L;

    @Mock
    private AuctionSettlementStepRepository repository;

    @Mock
    private AuctionWinnerResolutionRepository resolutions;

    @Mock
    private AuctionBidRepository bids;

    @Mock
    private EntityManager entityManager;

    @Mock
    private AuctionRepository auctions;

    /** The settled auction; it releases its losers unless a test says otherwise. */
    private final AuctionEntity auction = new AuctionEntity();

    /** Stored bids by id: auction and hold. */
    private final Map<Long, Object[]> stored = new HashMap<>();

    private AuctionSettlementLedgerImpl ledger;

    @BeforeEach
    void setUp() {
        ledger = new AuctionSettlementLedgerImpl(repository, resolutions, bids, auctions, entityManager,
                Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        lenient().when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION)).thenReturn(Optional.of(auction));
        stored.put(WINNER, new Object[] {AUCTION, "hold-7"});
        stored.put(3L, new Object[] {AUCTION, "hold-3"});
        stored.put(4L, new Object[] {AUCTION, "hold-4"});
        lenient().when(bids.findByOrganizationIdAndIdIn(org.mockito.ArgumentMatchers.eq(ORG_A), any())).thenAnswer(invocation -> {
            List<AuctionBidEntity> found = new ArrayList<>();
            for (Long id : invocation.<Iterable<Long>>getArgument(1)) {
                Object[] row = stored.get(id);
                if (row != null) {
                    AuctionBidEntity bid = mock(AuctionBidEntity.class);
                    lenient().when(bid.getId()).thenReturn(id);
                    lenient().when(bid.getOrganizationId()).thenReturn(ORG_A);
                    lenient().when(bid.getAuctionId()).thenReturn((UUID) row[0]);
                    lenient().when(bid.getHoldId()).thenReturn((String) row[1]);
                    found.add(bid);
                }
            }
            return found;
        });
        lenient().when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void registerSettlement_should_registerTheWinnerStepsAndOneReleasePerLoser_and_markTheResolution() {
        AuctionWinnerResolutionEntity resolution = resolution();
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(resolution));

        List<AuctionSettlementStepEntity> registered = ledger.registerSettlement(ORG_A, AUCTION, List.of(4L, 3L));

        assertThat(registered).extracting(AuctionSettlementStepEntity::getStepType, AuctionSettlementStepEntity::getBidId,
                        AuctionSettlementStepEntity::getHoldId)
                .containsExactly(
                        tuple(AuctionSettlementStepType.ITEM_CREDIT, WINNER, "hold-7"),
                        tuple(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER, "hold-7"),
                        tuple(AuctionSettlementStepType.LOSER_RELEASE, 3L, "hold-3"),
                        tuple(AuctionSettlementStepType.LOSER_RELEASE, 4L, "hold-4"));
        assertThat(registered).allSatisfy(step -> assertThat(step.getCreatedAt()).isEqualTo(NOW_MICROS));
        assertThat(resolution.getSettlementRegisteredAt()).isEqualTo(NOW_MICROS);
        verify(entityManager).refresh(resolution, LockModeType.PESSIMISTIC_WRITE);
        verify(resolutions).saveAndFlush(resolution);
    }

    @Test
    void registerSettlement_should_registerOneChargePerLoser_when_theLosingBidsPay() {
        auction.setLosingBidsPay(true);
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(resolution()));

        List<AuctionSettlementStepEntity> registered = ledger.registerSettlement(ORG_A, AUCTION, List.of(4L, 3L));

        assertThat(registered).extracting(AuctionSettlementStepEntity::getStepType, AuctionSettlementStepEntity::getBidId,
                        AuctionSettlementStepEntity::getHoldId)
                .containsExactly(
                        tuple(AuctionSettlementStepType.ITEM_CREDIT, WINNER, "hold-7"),
                        tuple(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER, "hold-7"),
                        tuple(AuctionSettlementStepType.LOSER_CHARGE, 3L, "hold-3"),
                        tuple(AuctionSettlementStepType.LOSER_CHARGE, 4L, "hold-4"));
    }

    @Test
    void registerSettlement_should_returnTheRegisteredCharges_when_calledAgainWithTheSameLosers() {
        auction.setLosingBidsPay(true);
        AuctionWinnerResolutionEntity resolution = resolution();
        resolution.markSettlementRegistered(NOW);
        List<AuctionSettlementStepEntity> existing = List.of(step(AuctionSettlementStepType.ITEM_CREDIT, WINNER),
                step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER), step(AuctionSettlementStepType.LOSER_CHARGE, 3L),
                step(AuctionSettlementStepType.LOSER_CHARGE, 4L));
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(resolution));
        when(repository.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, AUCTION)).thenReturn(existing);

        assertThat(ledger.registerSettlement(ORG_A, AUCTION, List.of(4L, 3L))).isEqualTo(existing);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(3L)))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void registerSettlement_should_reject_when_theAuctionHasNoWinnerResolution() {
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of()))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void registerSettlement_should_rejectALoser_that_isTheWinnerOrForeignOrUnknownOrRepeated() {
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(resolution()));
        stored.put(5L, new Object[] {UUID.randomUUID(), "hold-5"});

        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(WINNER)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(3L, 5L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(99L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(3L, 3L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void registerSettlement_should_returnTheRegisteredSteps_when_calledAgainWithTheSameLosers() {
        AuctionWinnerResolutionEntity resolution = resolution();
        resolution.markSettlementRegistered(NOW);
        List<AuctionSettlementStepEntity> existing = List.of(step(AuctionSettlementStepType.ITEM_CREDIT, WINNER),
                step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER), step(AuctionSettlementStepType.LOSER_RELEASE, 3L));
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(resolution));
        when(repository.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, AUCTION)).thenReturn(existing);

        assertThat(ledger.registerSettlement(ORG_A, AUCTION, List.of(3L))).isEqualTo(existing);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, AUCTION, List.of(3L, 4L)))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void transitions_should_applyToTheStep_and_reportWhetherTheyApplied() {
        AuctionSettlementStepEntity step = step(AuctionSettlementStepType.LEDGER_CONFIRM, WINNER);
        when(repository.findByOrganizationIdAndId(ORG_A, 11L)).thenReturn(Optional.of(step));
        UUID command = UUID.randomUUID();
        UUID answer = UUID.randomUUID();

        assertThat(ledger.recordAttempt(ORG_A, 11L, command, NOW.plusMinutes(5))).isTrue();
        assertThat(ledger.markFailed(ORG_A, 11L, "HOLD_REJECTED", answer, NOW.plusMinutes(10))).isTrue();
        assertThat(ledger.markConfirmed(ORG_A, 11L, answer)).isTrue();
        assertThat(ledger.markFailed(ORG_A, 11L, "late", answer, null)).isFalse();

        assertThat(step.getStatus()).isEqualTo(CONFIRMED);
        assertThat(step.getAttempts()).isEqualTo(1);
        assertThat(step.getConfirmedAt()).isEqualTo(NOW_MICROS);
        assertThat(step.getUpdatedAt()).isEqualTo(NOW_MICROS);
    }

    @Test
    void transitions_should_fail_when_theStepDoesNotExist() {
        when(repository.findByOrganizationIdAndId(ORG_A, 99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> ledger.markConfirmed(ORG_A, 99L, UUID.randomUUID()))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void allResolved_should_requireTheResolution_theRegistrationMarker_and_noUnresolvedStep() {
        UUID unresolvedAuction = UUID.randomUUID();
        UUID unregistered = UUID.randomUUID();
        UUID open = UUID.randomUUID();
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, unresolvedAuction)).thenReturn(Optional.empty());
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, unregistered)).thenReturn(Optional.of(resolution()));
        AuctionWinnerResolutionEntity registered = resolution();
        registered.markSettlementRegistered(NOW);
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(registered));
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, open)).thenReturn(Optional.of(registered));
        EnumSet<AuctionSettlementStepType> every = EnumSet.allOf(AuctionSettlementStepType.class);
        when(repository.existsUnsettled(ORG_A, AUCTION, every, CONFIRMED)).thenReturn(false);
        when(repository.existsUnsettled(ORG_A, open, every, CONFIRMED)).thenReturn(true);

        assertThat(ledger.allResolved(ORG_A, unresolvedAuction)).isFalse();
        assertThat(ledger.allResolved(ORG_A, unregistered)).isFalse();
        assertThat(ledger.allResolved(ORG_A, AUCTION)).isTrue();
        assertThat(ledger.allResolved(ORG_A, open)).isFalse();
    }

    @Test
    void allReleasesResolved_should_askOnlyForTheUnsettledStepsOfTheLosingBids() {
        AuctionWinnerResolutionEntity registered = resolution();
        registered.markSettlementRegistered(NOW);
        UUID open = UUID.randomUUID();
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(registered));
        when(resolutions.findByOrganizationIdAndAuctionId(ORG_A, open)).thenReturn(Optional.of(registered));
        EnumSet<AuctionSettlementStepType> losers = EnumSet.of(AuctionSettlementStepType.LOSER_RELEASE,
                AuctionSettlementStepType.LOSER_CHARGE);
        when(repository.existsUnsettled(ORG_A, AUCTION, losers, CONFIRMED)).thenReturn(false);
        when(repository.existsUnsettled(ORG_A, open, losers, CONFIRMED)).thenReturn(true);

        assertThat(ledger.allReleasesResolved(ORG_A, AUCTION)).isTrue();
        assertThat(ledger.allReleasesResolved(ORG_A, open)).isFalse();
    }

    @Test
    void queries_should_excludeConfirmedSteps_and_useTheClock() {
        List<AuctionSettlementStepEntity> due = List.of(step(AuctionSettlementStepType.ITEM_CREDIT, 1L));
        when(repository.findDue(CONFIRMED, NOW_MICROS, Limit.of(5))).thenReturn(due);
        when(repository.findPendingOlderThan(CONFIRMED, NOW.minusHours(1), Limit.of(5))).thenReturn(due);
        when(repository.findByOrganizationIdAndAuctionIdAndStatusNotOrderByIdAsc(ORG_A, AUCTION, CONFIRMED)).thenReturn(due);

        assertThat(ledger.findDue(5)).isSameAs(due);
        assertThat(ledger.findPendingOlderThan(NOW.minusHours(1), 5)).isSameAs(due);
        assertThat(ledger.findUnresolved(ORG_A, AUCTION)).isSameAs(due);
    }

    private static AuctionWinnerResolutionEntity resolution() {
        return AuctionWinnerResolutionEntity.direct(ORG_A, AUCTION, WINNER, BigDecimal.TEN, NOW.minusHours(1));
    }

    private static AuctionSettlementStepEntity step(AuctionSettlementStepType type, Long bidId) {
        return AuctionSettlementStepEntity.pending(ORG_A, AUCTION, type, bidId, null, NOW.minusHours(1));
    }
}
