package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionTieBreakRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Auction winner resolver: one resolution per auction")
class AuctionWinnerResolverImplTest {

    private static final UUID AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final BigDecimal TOP = new BigDecimal("200.00");

    @Mock
    private AuctionWinnerResolutionRepository repository;

    @Mock
    private AuctionTieBreakRule rule;

    @Mock
    private AuctionBidRepository bids;

    /** Persisted bids by id: auction and amount. */
    private final Map<Long, Object[]> persisted = new HashMap<>();

    private AuctionWinnerResolverImpl resolver;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        resolver = new AuctionWinnerResolverImpl(repository, rule, bids, clock);
        lenient().when(bids.findByOrganizationIdAndIdIn(org.mockito.ArgumentMatchers.eq(ORG_A), any())).thenAnswer(invocation -> {
            List<AuctionBidEntity> found = new ArrayList<>();
            for (Long id : invocation.<Iterable<Long>>getArgument(1)) {
                Object[] row = persisted.get(id);
                if (row != null) {
                    AuctionBidEntity bid = mock(AuctionBidEntity.class);
                    lenient().when(bid.getId()).thenReturn(id);
                    lenient().when(bid.getOrganizationId()).thenReturn(ORG_A);
                    lenient().when(bid.getAuctionId()).thenReturn((UUID) row[0]);
                    lenient().when(bid.getAmount()).thenReturn((BigDecimal) row[1]);
                    found.add(bid);
                }
            }
            return found;
        });
    }

    @Test
    void resolve_should_rejectACandidate_fromAnotherAuction_beforeDrawing() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());
        AuctionBidCandidate own = candidate(1L, TOP);
        AuctionBidCandidate foreign = candidate(2L, TOP);
        persisted.put(2L, new Object[] {UUID.randomUUID(), TOP});

        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(own, foreign)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("auction");
        verify(rule, never()).draw(anyList());
        verify(repository, never()).insertIfAbsent(any());
    }

    @Test
    void resolve_should_rejectACandidate_thatIsNotAPersistedBid() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());
        AuctionBidCandidate own = candidate(1L, TOP);
        persisted.remove(1L);

        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(own)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).insertIfAbsent(any());
    }

    @Test
    void resolve_should_rejectACandidate_whoseAmountDiffersFromTheStoredBid() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());
        AuctionBidCandidate inflated = candidate(1L, TOP);
        persisted.put(1L, new Object[] {AUCTION, BigDecimal.TEN});

        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(inflated)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).insertIfAbsent(any());
    }

    @Test
    void resolve_should_returnTheStoredResolution_withoutDrawingAgain() {
        AuctionWinnerResolutionEntity stored = AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(1L, 2L), TOP,
                "SERVER_DIE_DEC_014", 0, NOW.minusHours(1));
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.of(stored));

        assertThat(resolver.resolve(ORG_A, AUCTION, List.of(candidate(1L, TOP), candidate(2L, TOP)))).isSameAs(stored);
        verify(rule, never()).draw(anyList());
        verify(repository, never()).insertIfAbsent(any());
    }

    @Test
    void resolve_should_recordTheDirectWinner_when_aSingleBidHoldsTheTop() {
        storeOnInsert();

        AuctionWinnerResolutionEntity resolution = resolver.resolve(ORG_A, AUCTION,
                List.of(candidate(5L, new BigDecimal("120")), candidate(9L, TOP), candidate(2L, BigDecimal.TEN)));

        assertThat(resolution.getWinningBidId()).isEqualTo(9L);
        assertThat(resolution.getRule()).isEqualTo(AuctionWinnerResolutionEntity.SINGLE_TOP_BID_RULE);
        assertThat(resolution.getDrawnValue()).isNull();
        assertThat(resolution.getCandidateBidIds()).containsExactly(9L);
        assertThat(resolution.getTopAmount()).isEqualByComparingTo(TOP);
        assertThat(resolution.getResolvedAt()).isEqualTo(NOW);
        verify(rule, never()).draw(anyList());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolve_should_drawAmongTheTiedBidsOnly_inAscendingIdOrder() {
        storeOnInsert();
        when(rule.name()).thenReturn("SERVER_DIE_DEC_014");
        when(rule.draw(anyList())).thenReturn(2);

        AuctionWinnerResolutionEntity resolution = resolver.resolve(ORG_A, AUCTION, List.of(candidate(8L, TOP),
                candidate(3L, new BigDecimal("200")), candidate(4L, BigDecimal.ONE), candidate(5L, TOP)));

        ArgumentCaptor<List<AuctionBidCandidate>> tied = ArgumentCaptor.forClass(List.class);
        verify(rule).draw(tied.capture());
        assertThat(tied.getValue()).extracting(AuctionBidCandidate::bidId).containsExactly(3L, 5L, 8L);
        assertThat(resolution.getWinningBidId()).isEqualTo(8L);
        assertThat(resolution.getCandidateBidIds()).containsExactly(3L, 5L, 8L);
        assertThat(resolution.getDrawnValue()).isEqualTo(2);
        assertThat(resolution.getRule()).isEqualTo("SERVER_DIE_DEC_014");
    }

    @Test
    void resolve_should_discardItsDraw_and_returnTheStoredResolution_when_anotherEvaluationInsertedFirst() {
        AuctionWinnerResolutionEntity concurrent = AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(1L, 2L), TOP,
                "SERVER_DIE_DEC_014", 0, NOW);
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty(), Optional.of(concurrent));
        when(repository.insertIfAbsent(any())).thenReturn(false);
        when(rule.name()).thenReturn("SERVER_DIE_DEC_014");
        when(rule.draw(anyList())).thenReturn(1);

        AuctionWinnerResolutionEntity returned = resolver.resolve(ORG_A, AUCTION, List.of(candidate(1L, TOP),
                candidate(2L, TOP)));

        assertThat(returned).isSameAs(concurrent);
        assertThat(returned.getWinningBidId()).isEqualTo(1L);
    }

    @Test
    void resolve_should_propagateTheViolation_when_theInsertFails() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());
        when(repository.insertIfAbsent(any())).thenThrow(new DataIntegrityViolationException("foreign key"));

        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(candidate(1L, TOP))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void resolve_should_reject_when_thereAreNoCandidatesOrTheyRepeatABid() {
        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(candidate(1L, TOP), candidate(1L, TOP))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resolver.resolve(ORG_A, null, List.of(candidate(1L, TOP))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void find_should_readTheStoredResolution() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());

        assertThat(resolver.find(ORG_A, AUCTION)).isEmpty();
    }

    @Test
    void resolve_should_fail_when_theResolutionCannotBeReadBack() {
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenReturn(Optional.empty());
        when(repository.insertIfAbsent(any())).thenReturn(true);

        assertThatThrownBy(() -> resolver.resolve(ORG_A, AUCTION, List.of(candidate(1L, TOP))))
                .isInstanceOf(IllegalStateException.class);
    }

    /** Stores the inserted resolution so the read back returns it. */
    private void storeOnInsert() {
        AuctionWinnerResolutionEntity[] inserted = new AuctionWinnerResolutionEntity[1];
        when(repository.insertIfAbsent(any())).thenAnswer(invocation -> {
            inserted[0] = invocation.getArgument(0);
            return true;
        });
        when(repository.findByOrganizationIdAndAuctionId(ORG_A, AUCTION)).thenAnswer(invocation -> Optional.ofNullable(inserted[0]));
    }

    private AuctionBidCandidate candidate(Long bidId, BigDecimal amount) {
        persisted.put(bidId, new Object[] {AUCTION, amount});
        return new AuctionBidCandidate(bidId, amount);
    }
}
