package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests of the lifetime policy of auction bid holds (D2.1, D2.2). */
class AuctionHoldTtlPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-21T12:00:00");
    private static final Duration DEFAULT_MAX = Duration.ofDays(16);

    @Test
    void ttlSeconds_shouldBeTheTimeToTheEndPlusTheMargin() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), DEFAULT_MAX);

        long ttl = policy.ttlSeconds(null, NOW.plusMinutes(30), NOW);

        assertThat(ttl).isEqualTo(Duration.ofMinutes(30).plusHours(24).toSeconds());
    }

    @Test
    void ttlSeconds_shouldRoundASubSecondRemainderUp() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(1), DEFAULT_MAX);

        long ttl = policy.ttlSeconds(null, NOW.plusNanos(500_000_000L), NOW);

        assertThat(ttl).isEqualTo(3601L);
    }

    @Test
    void ttlSeconds_shouldBePositiveEvenWhenTheAuctionAlreadyEnded() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), DEFAULT_MAX);

        assertThat(policy.ttlSeconds(null, NOW.minusHours(1), NOW)).isEqualTo(Duration.ofHours(23).toSeconds());
    }

    @Test
    void ttlSeconds_shouldRefuseALifetimeThatIsNotPositive() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(1), DEFAULT_MAX);

        assertThatThrownBy(() -> policy.ttlSeconds(null, NOW.minusHours(2), NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> policy.ttlSeconds(null, null, NOW)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void expiryFrom_shouldBeTheMomentPlusTheMarkInUtc() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), DEFAULT_MAX);

        assertThat(policy.expiryFrom(NOW, java.time.ZoneOffset.UTC)).isEqualTo(Instant.parse("2026-10-22T12:00:00Z"));
    }

    @Test
    void settlementExtension_shouldBeEmpty_when_theAuctionWasClosedBeforeItsScheduledEnd() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), DEFAULT_MAX);

        assertThat(policy.settlementExtension(NOW.plusMinutes(1), NOW, java.time.ZoneOffset.UTC)).isEmpty();
    }

    @Test
    void settlementExtension_shouldBeTheMomentPlusTheMargin_when_theEndIsReachedOrPassed() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), DEFAULT_MAX);
        Instant expected = Instant.parse("2026-10-22T12:00:00Z");

        assertThat(policy.settlementExtension(NOW, NOW, java.time.ZoneOffset.UTC)).contains(expected);
        assertThat(policy.settlementExtension(NOW.minusHours(1), NOW, java.time.ZoneOffset.UTC)).contains(expected);
        assertThat(policy.settlementExtension(null, NOW, java.time.ZoneOffset.UTC)).contains(expected);
    }

    @Test
    void constructor_shouldRefuseAMarginThatIsNotPositive() {
        assertThatThrownBy(() -> new AuctionHoldTtlPolicy(Duration.ZERO, DEFAULT_MAX))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ttl-margin");
        assertThatThrownBy(() -> new AuctionHoldTtlPolicy(null, DEFAULT_MAX))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void constructor_shouldRefuseAMaxTtlThatIsNotPositive() {
        assertThatThrownBy(() -> new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ZERO))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("hold-max-ttl");
        assertThatThrownBy(() -> new AuctionHoldTtlPolicy(Duration.ofHours(24), null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ttlSeconds_shouldRejectWhenComputedLifetimeExceedsMaxTtl() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16));
        UUID auctionId = UUID.randomUUID();
        // 20 days until end + 1 day margin = 21 days > 16 days
        LocalDateTime endsAt = NOW.plusDays(20);

        assertThatThrownBy(() -> policy.ttlSeconds(auctionId, endsAt, NOW))
                .isInstanceOf(AuctionBidAdmissionException.class)
                .hasMessage(OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE);
    }

    @Test
    void requireDurationWithinMax_shouldRejectAuctionNeeding17DaysWithMaxP16D() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16));
        // 16 days + 24h margin = 17 days > 16 days
        int durationMinutes = (int) Duration.ofDays(16).toMinutes();

        assertThatThrownBy(() -> policy.requireDurationWithinMax(durationMinutes, "duration_minutes"))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(ex -> {
                    InvalidRequestException ire = (InvalidRequestException) ex;
                    assertThat(ire.getField()).isEqualTo("duration_minutes");
                    assertThat(ire.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                    assertThat(ire.getFieldParams()).containsEntry("max", "PT384H").containsEntry("margin", "PT24H");
                    assertThat(ire.getMessage()).isEqualTo(String.format(
                            AuctionHoldTtlPolicy.DURATION_EXCEEDS_HOLD_MAX_MESSAGE, 24L, 384L));
                });
    }

    @Test
    void requireDurationWithinMax_shouldAcceptAuctionNeeding14DaysWithMaxP16D() {
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16));
        // 13 days + 24h margin = 14 days <= 16 days, whenever the auction starts
        int durationMinutes = (int) Duration.ofDays(13).toMinutes();

        assertThatCode(() -> policy.requireDurationWithinMax(durationMinutes, "duration_minutes"))
                .doesNotThrowAnyException();
        assertThat(policy.exceedsMax(durationMinutes)).isFalse();
    }
}
