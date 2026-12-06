package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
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
@DisplayName("Pending auction settlement step gauges")
class AuctionSettlementMetricsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final AuctionSettlementStepStatus CONFIRMED = AuctionSettlementStepStatus.CONFIRMED;

    @Mock
    private AuctionSettlementStepRepository repository;

    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        new AuctionSettlementMetrics(repository, registry,
                Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC)).registerMetrics();
    }

    @Test
    void pendingGauge_should_countUnresolvedStepsPerType() {
        when(repository.countPendingForOperations(AuctionSettlementStepType.LOSER_RELEASE, CONFIRMED))
                .thenReturn(4L);

        assertThat(gauge(AuctionSettlementMetrics.PENDING, AuctionSettlementStepType.LOSER_RELEASE).value())
                .isEqualTo(4.0);
    }

    @Test
    void oldestAgeGauge_should_reportSecondsSinceTheOldestUnresolvedStep_orZero() {
        when(repository.findOldestPendingForOperations(AuctionSettlementStepType.ITEM_CREDIT, CONFIRMED))
                .thenReturn(NOW.minusMinutes(3));
        when(repository.findOldestPendingForOperations(AuctionSettlementStepType.LEDGER_CONFIRM, CONFIRMED))
                .thenReturn(null);

        assertThat(gauge(AuctionSettlementMetrics.OLDEST_AGE, AuctionSettlementStepType.ITEM_CREDIT).value())
                .isEqualTo(180.0);
        assertThat(gauge(AuctionSettlementMetrics.OLDEST_AGE, AuctionSettlementStepType.LEDGER_CONFIRM).value())
                .isZero();
    }

    @Test
    void gauges_should_reportNaN_when_theQueryFails_and_recoverAfterwards() {
        when(repository.countPendingForOperations(AuctionSettlementStepType.ITEM_CREDIT, CONFIRMED))
                .thenThrow(new IllegalStateException("db down")).thenReturn(1L);
        when(repository.findOldestPendingForOperations(AuctionSettlementStepType.ITEM_CREDIT, CONFIRMED))
                .thenThrow(new IllegalStateException("db down"));
        Gauge pending = gauge(AuctionSettlementMetrics.PENDING, AuctionSettlementStepType.ITEM_CREDIT);

        assertThat(pending.value()).isNaN();
        assertThat(gauge(AuctionSettlementMetrics.OLDEST_AGE, AuctionSettlementStepType.ITEM_CREDIT).value())
                .isNaN();
        assertThat(pending.value()).isEqualTo(1.0);
    }

    @Test
    void gauges_should_beTaggedByStepTypeOnly() {
        assertThat(registry.getMeters()).hasSize(2 * AuctionSettlementStepType.values().length);
        for (Meter meter : registry.getMeters()) {
            assertThat(meter.getId().getTags()).extracting(Tag::getKey).containsExactly("step_type");
        }
    }

    private Gauge gauge(String name, AuctionSettlementStepType type) {
        return registry.get(name).tag("step_type", type.name()).gauge();
    }
}
