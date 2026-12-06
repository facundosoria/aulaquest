package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/** One class of a Course Cohort, where attendance is taken. */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "class_session")
@Getter
@Setter
@NoArgsConstructor
public class ClassSession extends AttendanceAudited {

    /** Maximum length of the optional label. */
    public static final int MAX_LABEL_LENGTH = 20;

    /** Maximum length of a stored IP address. */
    public static final int TEACHER_IP_LENGTH = 64;

    /** Cohort the class belongs to. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Date of the class; several classes may share it. */
    @Column(name = "class_date", nullable = false)
    private LocalDate classDate;

    /** Optional label that tells classes of the same day apart. */
    @Column(name = "label", length = MAX_LABEL_LENGTH)
    private String label;

    /** How the class takes attendance. */
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = ENUM_LENGTH)
    private AttendanceMethod method;

    /** Whether the class is open. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private AttendanceClassStatus status = AttendanceClassStatus.OPEN;

    /** Secret that signs the rotating QR; QR classes only and never returned by the API. */
    @Column(name = "qr_secret")
    private byte[] qrSecret;

    /** Address the professor opened the QR class from, the network baseline; never exposed. */
    @Column(name = "teacher_ip", length = TEACHER_IP_LENGTH)
    private String teacherIp;

    /** Professor who opened the class. */
    @Column(name = "opened_by", nullable = false)
    private UUID openedBy;
}
