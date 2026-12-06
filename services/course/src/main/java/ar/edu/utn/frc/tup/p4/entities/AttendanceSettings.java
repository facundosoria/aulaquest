package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.MapKeyEnumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** Attendance configuration of a Course Cohort, shared by all its staff. */
@SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
@Entity
@Table(name = "attendance_settings")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceSettings extends AttendanceAudited {

    /** Default key that moves to the next student. */
    public static final String DEFAULT_NEXT_STUDENT_KEY = "ArrowDown";

    /** Default number of absences that raises the alert. */
    public static final int DEFAULT_THRESHOLD_COUNT = 10;

    /** Default percentage of absences that raises the alert. */
    public static final int DEFAULT_THRESHOLD_PERCENT = 50;

    /** Maximum length of the next student key. */
    public static final int MAX_KEY_LENGTH = 20;

    /** Default seconds each QR code lives. */
    public static final int DEFAULT_QR_STEP_SECONDS = 4;

    /** Lowest seconds a QR code may live. */
    public static final int MIN_QR_STEP_SECONDS = 3;

    /** Highest seconds a QR code may live. */
    public static final int MAX_QR_STEP_SECONDS = 5;

    /** Length of the column that holds an alert type. */
    private static final int ALERT_TYPE_LENGTH = 30;

    /** Cohort the settings belong to; one row per cohort. */
    @Column(name = "course_cohort_id", nullable = false, unique = true)
    private UUID courseCohortId;

    /** How the manual list is marked. */
    @Enumerated(EnumType.STRING)
    @Column(name = "entry_mode", nullable = false, length = ENUM_LENGTH)
    private AttendanceEntryMode entryMode = AttendanceEntryMode.CHECKS;

    /** A {@code KeyboardEvent.key} value that moves to the next student. */
    @Column(name = "next_student_key", nullable = false, length = MAX_KEY_LENGTH)
    private String nextStudentKey = DEFAULT_NEXT_STUDENT_KEY;

    /** Whether HIGH suspicion alerts are shown. */
    @Column(name = "alert_high_visible", nullable = false)
    private boolean alertHighVisible = true;

    /** Whether MEDIUM suspicion alerts are shown. */
    @Column(name = "alert_medium_visible", nullable = false)
    private boolean alertMediumVisible = true;

    /** Whether LOW suspicion alerts are shown. */
    @Column(name = "alert_low_visible", nullable = false)
    private boolean alertLowVisible = true;

    /** How the absence threshold is read. */
    @Enumerated(EnumType.STRING)
    @Column(name = "absence_threshold_type", nullable = false, length = ENUM_LENGTH)
    private AbsenceThresholdType absenceThresholdType = AbsenceThresholdType.COUNT;

    /** Absences that flag a student when the type is COUNT. */
    @Column(name = "absence_threshold_count", nullable = false)
    private int absenceThresholdCount = DEFAULT_THRESHOLD_COUNT;

    /** Percentage of absences that flags a student when the type is PERCENT. */
    @Column(name = "absence_threshold_percent", nullable = false)
    private int absenceThresholdPercent = DEFAULT_THRESHOLD_PERCENT;

    /** Seconds each QR code lives before it rotates. */
    @Column(name = "qr_step_seconds", nullable = false)
    private int qrStepSeconds = DEFAULT_QR_STEP_SECONDS;

    /** Level and visibility of each type of suspicion alert. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "attendance_alert_rule", joinColumns = @JoinColumn(name = "settings_id"))
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyColumn(name = "type", length = ALERT_TYPE_LENGTH)
    private Map<AttendanceAlertType, AttendanceAlertRule> alertRules = new EnumMap<>(AttendanceAlertType.class);

    /**
     * Level each alert type has until the professor changes it.
     *
     * @param type alert type
     * @return the default level
     */
    public static AttendanceAlertLevel defaultLevel(AttendanceAlertType type) {
        return switch (type) {
            case SHARED_DEVICE, OTHER_STUDENT_DEVICE -> AttendanceAlertLevel.HIGH;
            case POSSIBLE_INCOGNITO, NEW_DEVICE, NETWORK_CHANGED -> AttendanceAlertLevel.MEDIUM;
            case EXTERNAL_NETWORK -> AttendanceAlertLevel.LOW;
        };
    }

    /** Adds the default rule of every alert type the cohort does not have one for yet. */
    public void fillMissingAlertRules() {
        for (AttendanceAlertType type : AttendanceAlertType.values()) {
            alertRules.computeIfAbsent(type, key -> new AttendanceAlertRule(defaultLevel(key), true));
        }
    }
}
