package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/** Suspicion signal raised when a student confirms a QR class. It never blocks attendance. */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "attendance_alert")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceAlert extends AttendanceAudited {

    /** Longest name an alert type can have. */
    public static final int TYPE_LENGTH = 30;

    /** Class the alert belongs to. */
    @Column(name = "class_session_id", nullable = false)
    private UUID classSessionId;

    /** Student the alert is about. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Second student involved, when there is one. */
    @Column(name = "related_student_id")
    private UUID relatedStudentId;

    /** Kind of alert. */
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = TYPE_LENGTH)
    private AttendanceAlertType type;

    /** Severity. */
    @Enumerated(EnumType.STRING)
    @Column(name = "level", nullable = false, length = ENUM_LENGTH)
    private AttendanceAlertLevel level;

    /** Zone of the network the student confirmed from. */
    @Enumerated(EnumType.STRING)
    @Column(name = "network_zone", nullable = false, length = ENUM_LENGTH)
    private NetworkZone networkZone;

    /** Whether the professor already reviewed it. */
    @Column(name = "resolved", nullable = false)
    private boolean resolved;

    /** Professor who reviewed it. */
    @Column(name = "resolved_by")
    private UUID resolvedBy;

    /** When it was reviewed. */
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
}
