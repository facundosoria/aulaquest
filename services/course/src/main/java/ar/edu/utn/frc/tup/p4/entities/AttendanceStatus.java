package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** Configurable attendance state of a Course Cohort, such as present or absent. */
@Entity
@Table(name = "attendance_status")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceStatus extends AttendanceAudited {

    /** Maximum length of the stable code. */
    public static final int MAX_CODE_LENGTH = 40;

    /** Maximum length of the display name. */
    public static final int MAX_NAME_LENGTH = 24;

    /** Digits of a status value. */
    public static final int VALUE_PRECISION = 3;

    /** Decimals of a status value. */
    public static final int VALUE_SCALE = 2;

    /** Cohort that owns the status. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Stable key per cohort, never reused. */
    @Column(name = "code", nullable = false, length = MAX_CODE_LENGTH)
    private String code;

    /** Name shown in the UI. */
    @Column(name = "name", nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    /** Single uppercase letter used as keyboard shortcut. */
    @Column(name = "letter", nullable = false, length = 1)
    private String letter;

    /** Display color. */
    @Enumerated(EnumType.STRING)
    @Column(name = "color", nullable = false, length = ENUM_LENGTH)
    private AttendanceStatusColor color;

    /** How much the status counts as attendance, from 0 to 1. */
    @Column(name = "status_value", nullable = false, precision = VALUE_PRECISION, scale = VALUE_SCALE)
    private BigDecimal value;

    /** True for PRESENT and ABSENT, which cannot be removed nor deactivated. */
    @Column(name = "system_defined", nullable = false)
    private boolean systemDefined;

    /** Position in the legend and in the settings table. */
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
