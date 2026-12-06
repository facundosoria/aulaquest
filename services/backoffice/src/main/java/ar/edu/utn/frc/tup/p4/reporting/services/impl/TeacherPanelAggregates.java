package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregates of the teacher panel (HU12), shared by the panel of one course and
 * the panel of the whole platform so both count the same way.
 */
final class TeacherPanelAggregates {

    /** One hundred multiplier for percentage calculations. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Scale for rounding approval rate percentages. */
    private static final int SCALE = 2;

    private TeacherPanelAggregates() {
    }

    /**
     * Counts the students of each risk level; every level is present, with
     * zero when nobody is in it. A student without a computed risk is skipped.
     *
     * @param students summaries of the panel
     * @return students per risk level
     */
    static Map<RiskLevel, Long> riskDistribution(final List<StudentActivitySummaryDto> students) {
        final Map<RiskLevel, Long> riskDistribution = new EnumMap<>(RiskLevel.class);
        for (RiskLevel level : RiskLevel.values()) {
            riskDistribution.put(level, 0L);
        }
        for (StudentActivitySummaryDto student : students) {
            if (student.getRiskLevel() != null) {
                riskDistribution.put(student.getRiskLevel(), riskDistribution.get(student.getRiskLevel()) + 1L);
            }
        }
        return riskDistribution;
    }

    // Over the settled challenges (US-11): passed ones out of passed plus
    // failed with no attempts left; open challenges do not count.
    /**
     * Approval rate over the settled challenges of the students, as a
     * percentage with two decimals.
     *
     * @param students summaries of the panel
     * @return the rate, or null when no challenge is settled yet
     */
    static BigDecimal approvalRate(final List<StudentActivitySummaryDto> students) {
        long totalSettled = 0L;
        long totalPassed = 0L;
        for (StudentActivitySummaryDto student : students) {
            if (student.getChallengesPassed() != null) {
                totalPassed += student.getChallengesPassed();
                totalSettled += student.getChallengesPassed();
            }
            if (student.getChallengesFailed() != null) {
                totalSettled += student.getChallengesFailed();
            }
        }
        if (totalSettled > 0) {
            return BigDecimal.valueOf(totalPassed)
                    .multiply(HUNDRED)
                    .divide(BigDecimal.valueOf(totalSettled), SCALE, RoundingMode.HALF_UP);
        }
        return null;
    }
}
