package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertIndicatorCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ChallengeOutcomeTotals;
import ar.edu.utn.frc.tup.p4.reporting.repositories.RiskLevelCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.PlatformOverviewQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.overview.PlatformOverviewCounts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.Map;

/**
 * Implementation of {@link PlatformOverviewQuery}: one read-only transaction,
 * scoped first, then one aggregate query per block.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlatformOverviewQueryImpl implements PlatformOverviewQuery {

    /** Short activity window of the overview. */
    static final Duration SHORT_WINDOW = Duration.ofDays(7);

    /** Long activity window of the overview. */
    static final Duration LONG_WINDOW = Duration.ofDays(30);

    /** Decides and applies the scope of the caller. */
    private final ReportScopeResolver reportScopeResolver;

    /** Read model of the students per course. */
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;

    /** Alerts raised by the thresholds. */
    private final AlertRepository alertRepository;

    /** Clock of the activity windows. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public PlatformOverviewCounts findCounts() {
        reportScopeResolver.resolve(null);
        OffsetDateTime now = OffsetDateTime.now(clock);
        Map<RiskLevel, Long> byRiskLevel = new EnumMap<>(RiskLevel.class);
        for (RiskLevelCount row : studentActivitySummaryRepository.countEnrollmentsByRiskLevel()) {
            byRiskLevel.put(row.getRiskLevel(), row.getEnrollments());
        }
        Map<AlertIndicator, Long> byIndicator = new EnumMap<>(AlertIndicator.class);
        for (AlertIndicatorCount row : alertRepository.countByIndicatorWithStatus(AlertStatus.ACTIVE)) {
            byIndicator.put(row.getIndicator(), row.getAlerts());
        }
        ChallengeOutcomeTotals outcomes = studentActivitySummaryRepository.sumChallengeOutcomes();
        return new PlatformOverviewCounts(
                byRiskLevel,
                studentActivitySummaryRepository.countDistinctStudents(),
                studentActivitySummaryRepository.countDistinctStudentsActiveSince(now.minus(SHORT_WINDOW)),
                studentActivitySummaryRepository.countDistinctStudentsActiveSince(now.minus(LONG_WINDOW)),
                outcomes == null ? 0 : orZero(outcomes.getPassed()),
                outcomes == null ? 0 : orZero(outcomes.getFailed()),
                byIndicator);
    }

    /**
     * A sum over no rows is null in SQL; here it counts as zero.
     *
     * @param value the sum, possibly null
     * @return the sum, or zero
     */
    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }
}
