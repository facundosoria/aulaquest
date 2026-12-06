package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportRowDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.practice.PracticeSnapshotFreshness;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Applies the authorized scope of a dynamic report (US-15) and executes its
 * plan in one read-only transaction, so every read runs under that scope.
 */
@Service
@RequiredArgsConstructor
public class ScopedReportRunner {

    /** Applies the authorized scope inside each database transaction. */
    private final TenantContext tenantContext;

    /** Executes the plan with the strategy of each metric family. */
    private final DynamicReportExecutor executor;

    /** Dates the practice counts by their last refresh. */
    private final PracticeSnapshotFreshness practiceFreshness;

    /**
     * Applies a scope authorized before this transaction and executes the plan.
     *
     * @param plan validated plan with the executable metrics
     * @param scope already authorized scope of the report
     * @param minimumSample PAR-18, read before this transaction (surveys only)
     * @return the rows of the report, ordered by its dimensions
     */
    @Transactional(readOnly = true)
    public List<ReportRowDto> run(ReportPlan plan, ReportScope scope, int minimumSample) {
        tenantContext.apply(scope);
        return executor.execute(plan, scope, minimumSample);
    }

    // A transaction of its own, because the freshness is asked after the read
    // (a missing PAR must not roll it back). Reapply the same authorized scope:
    // SET LOCAL from the report transaction has already expired.
    /**
     * Gives the oldest refresh among the practice counts a report of that
     * course reads.
     *
     * @param scope already authorized scope of the report
     * @return the instant, empty when none of those courses was refreshed
     */
    @Transactional(readOnly = true)
    public Optional<OffsetDateTime> practiceSnapshotSyncOf(ReportScope scope) {
        tenantContext.apply(scope);
        return practiceFreshness.oldestSyncOf(scope);
    }
}
