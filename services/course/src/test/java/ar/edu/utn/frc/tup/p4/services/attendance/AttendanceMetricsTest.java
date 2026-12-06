package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.StudentMetrics;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.Threshold;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AttendanceMetricsTest {

    private final AttendanceMetrics metrics = new AttendanceMetrics();

    private static final Threshold THREE_ABSENCES = new Threshold(AbsenceThresholdType.COUNT, 3, 25);

    private static final Threshold QUARTER_ABSENT = new Threshold(AbsenceThresholdType.PERCENT, 3, 25);

    private static BigDecimal sum(String value) {
        return new BigDecimal(value);
    }

    @Test
    void no_counted_classes_gives_null_percent_and_nobody_is_flagged() {
        StudentMetrics result = metrics.evaluate(0, BigDecimal.ZERO, THREE_ABSENCES);

        assertThat(result.attendancePercent()).isNull();
        assertThat(result.absences()).isEqualByComparingTo("0");
        assertThat(result.flagged()).isFalse();
    }

    @Test
    void full_attendance_has_no_absences() {
        StudentMetrics result = metrics.evaluate(4, sum("4"), THREE_ABSENCES);

        assertThat(result.absences()).isEqualByComparingTo("0");
        assertThat(result.attendancePercent()).isEqualByComparingTo("100");
        assertThat(result.flagged()).isFalse();
    }

    @Test
    void unmarked_classes_count_as_absences() {
        // 5 classes, only one marked as present: 4 unmarked classes are 4 absences.
        StudentMetrics result = metrics.evaluate(5, sum("1"), THREE_ABSENCES);

        assertThat(result.absences()).isEqualByComparingTo("4");
        assertThat(result.attendancePercent()).isEqualByComparingTo("20");
        assertThat(result.flagged()).isTrue();
    }

    @Test
    void partial_values_add_partial_absences() {
        // late (0.5) x 4 classes = 2 absences, below the threshold of 3.
        StudentMetrics below = metrics.evaluate(4, sum("2.00"), THREE_ABSENCES);
        assertThat(below.absences()).isEqualByComparingTo("2");
        assertThat(below.flagged()).isFalse();

        // 6 classes with 3.0 of attendance = exactly 3 absences: flagged (>=).
        StudentMetrics exact = metrics.evaluate(6, sum("3.00"), THREE_ABSENCES);
        assertThat(exact.absences()).isEqualByComparingTo("3");
        assertThat(exact.flagged()).isTrue();
    }

    @Test
    void count_threshold_uses_fractional_absences() {
        // 2.75 absences < 3
        StudentMetrics result = metrics.evaluate(10, sum("7.25"), THREE_ABSENCES);

        assertThat(result.absences()).isEqualByComparingTo("2.75");
        assertThat(result.flagged()).isFalse();
    }

    @Test
    void percent_threshold_flags_when_missing_percent_reaches_it() {
        // 100 - 75 = 25 >= 25 -> flagged
        StudentMetrics exact = metrics.evaluate(4, sum("3"), QUARTER_ABSENT);
        assertThat(exact.attendancePercent()).isEqualByComparingTo("75");
        assertThat(exact.flagged()).isTrue();

        // 100 - 80 = 20 < 25 -> not flagged
        StudentMetrics below = metrics.evaluate(5, sum("4"), QUARTER_ABSENT);
        assertThat(below.flagged()).isFalse();
    }

    @Test
    void percent_threshold_is_compared_without_rounding() {
        // 3 classes with 2.25 attendance: 25% missing exactly (0.75 / 3 = 25%) -> flagged,
        StudentMetrics exact = metrics.evaluate(3, sum("2.25"), QUARTER_ABSENT);
        assertThat(exact.flagged()).isTrue();

        // 7 classes, 5.25 attendance: missing 25%, reported percent 75.00 -> flagged.
        StudentMetrics sevenths = metrics.evaluate(7, sum("5.25"), QUARTER_ABSENT);
        assertThat(sevenths.attendancePercent()).isEqualByComparingTo("75");
        assertThat(sevenths.flagged()).isTrue();

        // 3 classes, 2.26 attendance: missing 24.67% -> not flagged although it rounds to 24.67.
        StudentMetrics almost = metrics.evaluate(3, sum("2.26"), QUARTER_ABSENT);
        assertThat(almost.flagged()).isFalse();
    }

    @Test
    void percent_is_rounded_to_two_decimals() {
        StudentMetrics result = metrics.evaluate(3, sum("2"), QUARTER_ABSENT);

        assertThat(result.attendancePercent()).isEqualByComparingTo("66.67");
        assertThat(result.flagged()).isTrue();
    }
}
