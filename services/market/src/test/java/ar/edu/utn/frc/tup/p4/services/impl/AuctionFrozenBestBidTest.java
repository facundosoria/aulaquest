package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Cutoff derivation and short circuit of the shared frozen best bid (US-8396 T01 / Task-8415). */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionFrozenBestBid")
class AuctionFrozenBestBidTest {

    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final LocalDateTime ENDS_AT = LocalDateTime.of(2026, 10, 19, 13, 0);

    @Mock private AuctionBidRevisionRepository revisions;
    @InjectMocks private AuctionFrozenBestBid frozen;

    @Test
    @DisplayName("a visible auction with a final phase asks for the revisions before endsAt minus the final minutes")
    void of_should_queryTheRevisionsBeforeTheStartOfTheFinalPhase() {
        LocalDateTime cutoff = ENDS_AT.minusMinutes(5);
        when(revisions.findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(AUCTION_ID, cutoff))
                .thenReturn(Optional.of(new BigDecimal("200.50")));

        Optional<BigDecimal> best = frozen.of(auction(AuctionMode.VISIBLE, ENDS_AT, 5));

        assertThat(best).contains(new BigDecimal("200.50"));
        verify(revisions).findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(AUCTION_ID, cutoff);
    }

    @Test
    @DisplayName("no revision before the cutoff is no frozen best")
    void of_should_beEmpty_when_noRevisionPrecedesTheCutoff() {
        when(revisions.findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(AUCTION_ID, ENDS_AT.minusMinutes(5)))
                .thenReturn(Optional.empty());

        assertThat(frozen.of(auction(AuctionMode.VISIBLE, ENDS_AT, 5))).isEmpty();
    }

    @Test
    @DisplayName("a blind-mode auction has no cutoff and reads no revision")
    void of_should_beEmptyWithoutReading_when_theAuctionIsBlind() {
        assertThat(frozen.of(auction(AuctionMode.BLIND, ENDS_AT, null))).isEmpty();

        verifyNoInteractions(revisions);
    }

    @Test
    @DisplayName("a visible auction without final phase minutes has no cutoff and reads no revision")
    void of_should_beEmptyWithoutReading_when_theFinalPhaseMinutesAreNull() {
        assertThat(frozen.of(auction(AuctionMode.VISIBLE, ENDS_AT, null))).isEmpty();

        verifyNoInteractions(revisions);
    }

    @Test
    @DisplayName("a visible auction without an end has no cutoff and reads no revision")
    void of_should_beEmptyWithoutReading_when_endsAtIsNull() {
        assertThat(frozen.of(auction(AuctionMode.VISIBLE, null, 5))).isEmpty();

        verifyNoInteractions(revisions);
    }

    private static AuctionEntity auction(AuctionMode mode, LocalDateTime endsAt, Integer finalPhaseMinutes) {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId("course-1");
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.OPEN);
        auction.setMode(mode);
        auction.setEndsAt(endsAt);
        auction.setFinalPhaseMinutes(finalPhaseMinutes);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        return auction;
    }
}
