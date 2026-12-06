package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The single place where attendance metrics are computed, shared by the history
 * and by any future export. An unmarked student counts as value 0.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class AttendanceMetrics {

    /** One hundred, to turn ratios into percentages. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimals kept in a reported percentage. */
    private static final int PERCENT_SCALE = 2;

    /**
     * The rule that flags a student for too many absences.
     *
     * @param type how the threshold is read
     * @param count absences that flag a student when the type is COUNT
     * @param percent percentage of absences that flags a student when the type is PERCENT
     */
    public record Threshold(AbsenceThresholdType type, int count, int percent) {
    }

    /**
     * Metrics of one student.
     *
     * @param absences sum over the counted classes of (1 - value)
     * @param attendancePercent sum(value) / counted classes * 100, null with no counted classes
     * @param flagged whether the student reached the threshold
     */
    public record StudentMetrics(BigDecimal absences, BigDecimal attendancePercent, boolean flagged) {
    }

    /**
     * Computes the metrics of one student.
     *
     * @param countedClasses classes counted in the metrics
     * @param sumOfValues sum of the status values the student got in the counted classes;
     *                    unmarked classes add nothing
     * @param threshold the cohort absence rule
     * @return absences, attendance percent and flag
     */
    public StudentMetrics evaluate(int countedClasses, BigDecimal sumOfValues, Threshold threshold) {
        if (countedClasses == 0) {
            return new StudentMetrics(BigDecimal.ZERO, null, false);
        }
        BigDecimal classes = BigDecimal.valueOf(countedClasses);
        BigDecimal absences = classes.subtract(sumOfValues);
        BigDecimal percent = sumOfValues.multiply(HUNDRED).divide(classes, PERCENT_SCALE, RoundingMode.HALF_UP);
        boolean flagged = switch (threshold.type()) {
            case COUNT -> absences.compareTo(BigDecimal.valueOf(threshold.count())) >= 0;
            // (100 - attendancePercent) >= percent, compared without rounding.
            case PERCENT -> absences.multiply(HUNDRED)
                    .compareTo(BigDecimal.valueOf(threshold.percent()).multiply(classes)) >= 0;
        };
        return new StudentMetrics(absences, percent, flagged);
    }
}
