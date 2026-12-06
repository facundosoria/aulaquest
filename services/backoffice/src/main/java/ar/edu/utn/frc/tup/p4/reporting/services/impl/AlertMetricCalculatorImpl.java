package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertMetricCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiCalculator;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.CsatKpiResult;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.KpiStatus;
import ar.edu.utn.frc.tup.p4.reporting.services.MinimumSampleProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Component calculating metric values for academic and CSAT indicators (HU14).
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AlertMetricCalculatorImpl implements AlertMetricCalculator {

    /** Scale used for ratio and rate computations. */
    private static final int CALCULATION_SCALE = 2;

    /** Multiplier constant for percentage computations. */
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    /** Query service for cohort read models. */
    private final CohortSummaryQuery cohortSummaryQuery;

    /** Repository managing survey summaries for CSAT KPIs. */
    private final SurveySummaryRepository surveySummaryRepository;

    /** Repository for student activity summaries. */
    private final StudentActivitySummaryRepository studentActivitySummaryRepository;

    /** Repository for cohort roster records. */
    private final CohortRosterRepository cohortRosterRepository;

    /** Provider for PAR-18 minimum CSAT sample size. */
    private final MinimumSampleProvider minimumSampleProvider;

    /**
     * {@inheritDoc}
     */
    @Override
    public BigDecimal computeMetric(final AlertIndicator indicator, final String courseId) {
        return computeMetric(indicator, courseId, minimumSampleProvider.getMinimumSample());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public BigDecimal computeMetric(final AlertIndicator indicator, final String courseId, final int minimumSample) {
        if (indicator == null || courseId == null || courseId.isBlank()) {
            return null;
        }

        switch (indicator) {
            case HIGH_RISK_STUDENTS_RATE:
                return computeHighRiskRate(courseId);
            case FAILURE_RATE:
                return computeFailureRate(courseId);
            case INACTIVITY_DAYS:
                return computeInactivityDays(courseId);
            case DROPOUT_RATE:
                return computeDropoutRate(courseId);
            case CSAT_SATISFACTION:
                return computeCsatMetric(courseId, true, minimumSample);
            case CSAT_DETRACTORS:
                return computeCsatMetric(courseId, false, minimumSample);
            default:
                return null;
        }
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public List<String> getAvailableCourses() {
        final Set<String> courses = new TreeSet<>();
        final List<String> fromActivity = studentActivitySummaryRepository.findDistinctCourseIds();
        if (fromActivity != null) {
            courses.addAll(fromActivity);
        }
        final List<String> fromRoster = cohortRosterRepository.findDistinctCourseIds();
        if (fromRoster != null) {
            courses.addAll(fromRoster);
        }
        return new ArrayList<>(courses);
    }

    private BigDecimal computeHighRiskRate(final String courseId) {
        final List<StudentActivitySummaryDto> summaries = cohortSummaryQuery.getCohortSummary(courseId);
        if (summaries == null || summaries.isEmpty()) {
            return null;
        }
        final long highRiskCount = summaries.stream()
                .filter(s -> s.getRiskLevel() == RiskLevel.RED)
                .count();
        return BigDecimal.valueOf(highRiskCount)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(summaries.size()), CALCULATION_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal computeFailureRate(final String courseId) {
        final List<StudentActivitySummaryDto> summaries = cohortSummaryQuery.getCohortSummary(courseId);
        if (summaries == null || summaries.isEmpty()) {
            return null;
        }
        // Over the settled challenges (US-11), the same base as the risk rule.
        long totalSettled = 0;
        long totalFailed = 0;
        for (StudentActivitySummaryDto summary : summaries) {
            if (summary.getChallengesPassed() != null) {
                totalSettled += summary.getChallengesPassed();
            }
            if (summary.getChallengesFailed() != null) {
                totalSettled += summary.getChallengesFailed();
                totalFailed += summary.getChallengesFailed();
            }
        }
        if (totalSettled == 0) {
            return BigDecimal.ZERO.setScale(CALCULATION_SCALE, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(totalFailed)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(totalSettled), CALCULATION_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal computeInactivityDays(final String courseId) {
        final List<StudentActivitySummaryDto> summaries = cohortSummaryQuery.getCohortSummary(courseId);
        if (summaries == null || summaries.isEmpty()) {
            return null;
        }
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        long maxInactivity = 0;
        boolean hasActivityRecord = false;
        for (StudentActivitySummaryDto summary : summaries) {
            if (summary.getLastActivityAt() != null) {
                hasActivityRecord = true;
                final long days = Math.max(0L, Duration.between(summary.getLastActivityAt(), now).toDays());
                if (days > maxInactivity) {
                    maxInactivity = days;
                }
            }
        }
        if (!hasActivityRecord) {
            return BigDecimal.ZERO.setScale(CALCULATION_SCALE, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(maxInactivity).setScale(CALCULATION_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal computeDropoutRate(final String courseId) {
        final List<StudentActivitySummaryDto> summaries = cohortSummaryQuery.getCohortSummary(courseId);
        if (summaries == null || summaries.isEmpty()) {
            return null;
        }
        final long droppedCount = summaries.stream()
                .filter(s -> s.getAttempts() == null || s.getAttempts() == 0)
                .count();
        return BigDecimal.valueOf(droppedCount)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(summaries.size()), CALCULATION_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal computeCsatMetric(final String courseId, final boolean satisfaction,
                                         final int minimumSample) {
        final Optional<SurveySummary> summaryOpt = surveySummaryRepository
                .findByCourseIdAndDimension(courseId, SurveyDimension.COURSE);
        if (summaryOpt.isEmpty()) {
            return null;
        }

        final CsatKpiResult result = CsatKpiCalculator.calculate(
                summaryOpt.get().toCounts(), minimumSample);
        if (result.status() == KpiStatus.AVAILABLE) {
            final BigDecimal metric = satisfaction ? result.satisfactionPercent() : result.detractorsPercent();
            return metric != null ? metric.setScale(CALCULATION_SCALE, RoundingMode.HALF_UP) : null;
        }
        return null;
    }
}
