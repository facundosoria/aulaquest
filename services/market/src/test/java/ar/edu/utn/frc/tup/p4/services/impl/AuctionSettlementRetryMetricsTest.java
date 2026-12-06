package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.AdminOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.ClosureOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.RetryOutcome;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auction settlement retry metrics")
class AuctionSettlementRetryMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AuctionSettlementRetryMetrics metrics = new AuctionSettlementRetryMetrics(registry);

    @Test
    void new_should_registerEverySeriesAtZero() {
        assertThat(registry.find(AuctionSettlementRetryMetrics.RETRIES_METRIC).counters())
                .hasSize(2 * RetryOutcome.values().length)
                .allSatisfy(counter -> assertThat(counter.count()).isZero());
        assertThat(registry.find(AuctionSettlementRetryMetrics.CLOSURES_METRIC).counters())
                .hasSize(ClosureOutcome.values().length);
        assertThat(registry.find(AuctionSettlementRetryMetrics.ADMIN_ACTIONS_METRIC).counters())
                .hasSize(AuctionSettlementAdminActionType.values().length * AdminOutcome.values().length);
    }

    @Test
    void record_should_countEachOutcomeOnItsOwnSeries() {
        metrics.recordRetry(AuctionSettlementStepType.LEDGER_CONFIRM, RetryOutcome.RETRIED);
        metrics.recordRetry(AuctionSettlementStepType.ITEM_CREDIT, RetryOutcome.EXHAUSTED);
        metrics.recordClosure(ClosureOutcome.CLOSED);
        metrics.recordAdminAction(AuctionSettlementAdminActionType.CANCEL, AdminOutcome.REJECTED);

        assertThat(registry.get(AuctionSettlementRetryMetrics.RETRIES_METRIC)
                .tag("step", "LEDGER_CONFIRM").tag("outcome", "RETRIED").counter().count()).isEqualTo(1);
        assertThat(registry.get(AuctionSettlementRetryMetrics.RETRIES_METRIC)
                .tag("step", "ITEM_CREDIT").tag("outcome", "EXHAUSTED").counter().count()).isEqualTo(1);
        assertThat(registry.get(AuctionSettlementRetryMetrics.CLOSURES_METRIC)
                .tag("outcome", "CLOSED").counter().count()).isEqualTo(1);
        assertThat(registry.get(AuctionSettlementRetryMetrics.ADMIN_ACTIONS_METRIC)
                .tag("action", "CANCEL").tag("outcome", "REJECTED").counter().count()).isEqualTo(1);
    }

    @Test
    void recordRetry_should_reject_aStepThatIsNotAWinnerStep() {
        assertThatThrownBy(() -> metrics.recordRetry(AuctionSettlementStepType.LOSER_RELEASE, RetryOutcome.RETRIED))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tags_should_neverCarryAnIdentity() {
        assertThat(registry.getMeters()).extracting(meter -> meter.getId().getTags().stream()
                        .map(tag -> tag.getKey()).toList())
                .allSatisfy(keys -> assertThat(keys).isSubsetOf("step", "outcome", "action"));
        assertThat(registry.getMeters()).extracting(Meter::getId).isNotEmpty();
    }
}
