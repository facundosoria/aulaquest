package ar.edu.utn.frc.tup.p4.reporting.services.overview;

import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ActiveStudentsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.ApprovalRateDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OpenAlertsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.OverviewStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.overview.RiskDistributionDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * Turns the raw counts into the blocks of the platform overview (B3). The
 * blocks about students hide their values below PAR-18 students, like the
 * CSAT KPIs do below PAR-18 answers; the open alerts name nobody and are
 * always shown.
 */
public final class PlatformOverviewCalculator {

    /** One hundred, to turn a ratio into a percentage. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimals of the approval rate. */
    private static final int PCT_SCALE = 1;

    private PlatformOverviewCalculator() {
    }

    /**
     * Status shared by the blocks about students.
     *
     * @param counts raw counts
     * @param minimumSample PAR-18, the fewest students whose aggregates may be shown
     * @return NO_DATA without students, INSUFFICIENT_SAMPLE below the sample,
     * AVAILABLE otherwise
     */
    public static OverviewStatus studentStatus(PlatformOverviewCounts counts, int minimumSample) {
        if (counts.students() == 0) {
            return OverviewStatus.NO_DATA;
        }
        return counts.students() < minimumSample ? OverviewStatus.INSUFFICIENT_SAMPLE : OverviewStatus.AVAILABLE;
    }

    /**
     * Enrollments per risk level, with every level present once shown.
     *
     * @param counts raw counts
     * @param minimumSample PAR-18
     * @return the block, with null values unless AVAILABLE
     */
    public static RiskDistributionDto riskDistribution(PlatformOverviewCounts counts, int minimumSample) {
        OverviewStatus status = studentStatus(counts, minimumSample);
        if (status != OverviewStatus.AVAILABLE) {
            return RiskDistributionDto.builder().status(status).build();
        }
        Map<RiskLevel, Long> levels = new EnumMap<>(RiskLevel.class);
        long enrollments = 0;
        for (RiskLevel level : RiskLevel.values()) {
            long count = counts.enrollmentsByRiskLevel().getOrDefault(level, 0L);
            levels.put(level, count);
            enrollments += count;
        }
        return RiskDistributionDto.builder().status(status).enrollments(enrollments).levels(levels).build();
    }

    /**
     * Distinct students and how many were active in the last 7 and 30 days.
     *
     * @param counts raw counts
     * @param minimumSample PAR-18
     * @return the block, with null values unless AVAILABLE
     */
    public static ActiveStudentsDto activeStudents(PlatformOverviewCounts counts, int minimumSample) {
        OverviewStatus status = studentStatus(counts, minimumSample);
        if (status != OverviewStatus.AVAILABLE) {
            return ActiveStudentsDto.builder().status(status).build();
        }
        return ActiveStudentsDto.builder()
                .status(status)
                .students(counts.students())
                .lastSevenDays(counts.activeLast7Days())
                .lastThirtyDays(counts.activeLast30Days())
                .build();
    }

    /**
     * Share of the resolved challenges that were passed, rounded half up to one
     * decimal.
     *
     * @param counts raw counts
     * @param minimumSample PAR-18
     * @return the block; NO_DATA when no challenge was resolved yet
     */
    public static ApprovalRateDto approvalRate(PlatformOverviewCounts counts, int minimumSample) {
        OverviewStatus status = studentStatus(counts, minimumSample);
        long resolved = counts.challengesPassed() + counts.challengesFailed();
        if (status == OverviewStatus.AVAILABLE && resolved == 0) {
            status = OverviewStatus.NO_DATA;
        }
        if (status != OverviewStatus.AVAILABLE) {
            return ApprovalRateDto.builder().status(status).build();
        }
        BigDecimal pct = BigDecimal.valueOf(counts.challengesPassed())
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(resolved), PCT_SCALE, RoundingMode.HALF_UP);
        return ApprovalRateDto.builder().status(status).pct(pct).resolvedChallenges(resolved).build();
    }

    /**
     * Active alerts per indicator; zero alerts is a real value.
     *
     * @param counts raw counts
     * @return the block, always AVAILABLE
     */
    public static OpenAlertsDto openAlerts(PlatformOverviewCounts counts) {
        Map<AlertIndicator, Long> byIndicator = new EnumMap<>(AlertIndicator.class);
        byIndicator.putAll(counts.openAlertsByIndicator());
        long total = byIndicator.values().stream().mapToLong(Long::longValue).sum();
        return OpenAlertsDto.builder()
                .status(OverviewStatus.AVAILABLE)
                .total(total)
                .byIndicator(byIndicator)
                .build();
    }
}
