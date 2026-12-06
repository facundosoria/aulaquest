package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Counts rectifications only an operator can resolve:
 * HELD rows without a closure and AWAITING_SETTLEMENT
 * rows whose closure is never settled. Read on scrape;
 * nothing is republished from here.
 */
@RequiredArgsConstructor
public class RectificationBacklogMetrics implements MeterBinder {
    /** Rows waiting for an operator, tagged by {@code status}. */
    public static final String UNRESOLVED_METRIC = "engine.rectification.publication.unresolved";

    /** Publication snapshots. */
    private final AttemptResultPropagationRepository propagations;

    /** Registers one gauge per unresolved state.
     * @param registry application meter registry
     */
    @Override
    public void bindTo(MeterRegistry registry) {
        for (String status : List.of(AttemptResultPropagationEntity.HELD,
                AttemptResultPropagationEntity.AWAITING_SETTLEMENT)) {
            Gauge.builder(UNRESOLVED_METRIC, propagations, rows -> rows.countByStatus(status))
                    .tag("status", status)
                    .description("Rectifications Accounting has not received that need an operator")
                    .register(registry);
        }
    }
}
