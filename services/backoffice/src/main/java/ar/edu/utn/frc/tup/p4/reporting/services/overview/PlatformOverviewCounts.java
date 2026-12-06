package ar.edu.utn.frc.tup.p4.reporting.services.overview;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.util.Map;

/**
 * Raw counts behind the platform overview, read inside the caller's scope.
 *
 * @param enrollmentsByRiskLevel enrollments per risk level; levels without
 * enrollments are absent
 * @param students distinct students with at least one enrollment
 * @param activeLast7Days distinct students active in the last 7 days
 * @param activeLast30Days distinct students active in the last 30 days
 * @param challengesPassed challenges passed over every enrollment
 * @param challengesFailed challenges failed over every enrollment
 * @param openAlertsByIndicator active alerts per indicator; indicators without
 * alerts are absent
 */
@SuppressWarnings("PMD.CommentSize")
public record PlatformOverviewCounts(
        Map<RiskLevel, Long> enrollmentsByRiskLevel,
        long students,
        long activeLast7Days,
        long activeLast30Days,
        long challengesPassed,
        long challengesFailed,
        Map<AlertIndicator, Long> openAlertsByIndicator) {

    /**
     * Copies the maps, so the counts cannot change after they were read.
     */
    public PlatformOverviewCounts {
        enrollmentsByRiskLevel = Map.copyOf(enrollmentsByRiskLevel);
        openAlertsByIndicator = Map.copyOf(openAlertsByIndicator);
    }
}
