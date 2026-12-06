package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Auction operation gauges")
class AuctionOperationMetricsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 23, 12, 0);

    @Mock
    private AuctionRepository repository;

    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        new AuctionOperationMetrics(repository, registry,
                Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC)).registerMetrics();
    }

    @Test
    void failedAuctionsGauge_should_countAuctionsInFailedSettlement() {
        when(repository.countByStatus(AuctionStatus.FAILED_SETTLEMENT)).thenReturn(2L);

        assertThat(registry.get(AuctionOperationMetrics.FAILED_AUCTIONS).gauge().value()).isEqualTo(2.0);
    }

    @Test
    void overdueGauge_should_reportSecondsSinceTheOldestExpiredOpenAuction_orZero() {
        when(repository.findOldestOverdueEndsAt(NOW)).thenReturn(NOW.minusMinutes(3), (LocalDateTime) null);

        Gauge overdue = registry.get(AuctionOperationMetrics.CLOSURE_OVERDUE).gauge();

        assertThat(overdue.value()).isEqualTo(180.0);
        assertThat(overdue.value()).isZero();
    }

    @Test
    void gauges_should_reportNaN_when_theQueryFails_and_recoverAfterwards() {
        when(repository.countByStatus(AuctionStatus.FAILED_SETTLEMENT))
                .thenThrow(new IllegalStateException("db down")).thenReturn(1L);
        Gauge failed = registry.get(AuctionOperationMetrics.FAILED_AUCTIONS).gauge();

        assertThat(failed.value()).isNaN();
        assertThat(failed.value()).isEqualTo(1.0);
    }

    @Test
    void completionAge_should_beExportedWhenNoAuctionIsSettling() {
        assertThat(registry.get("market.auctions.settlement.completion_age_seconds").gauge().value()).isZero();
    }

    @Test
    void completionAge_should_includeWinnerAndLoserSettlementUntilTerminalState() {
        when(repository.findOldestIncompleteEndsAt()).thenReturn(NOW.minusSeconds(121), NOW.plusSeconds(5), null);
        Gauge completion = registry.get(AuctionOperationMetrics.COMPLETION_AGE).gauge();

        assertThat(completion.value()).isEqualTo(121);
        assertThat(completion.value()).isZero();
        assertThat(completion.value()).isZero();
    }

    @Test
    void gauges_should_carryNoTags() {
        assertThat(registry.getMeters()).hasSize(3);
        for (Meter meter : registry.getMeters()) {
            assertThat(meter.getId().getTags()).extracting(Tag::getKey).isEmpty();
        }
    }
}
