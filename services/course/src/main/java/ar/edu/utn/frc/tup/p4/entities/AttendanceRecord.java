package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.hibernate.annotations.BatchSize;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Attendance of one student in one class: present or absent, optional complementary tags and a note.
 * A student without a row is absent.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "attendance_record",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"class_session_id", "student_id"}),
                @UniqueConstraint(columnNames = {"class_session_id", "ticket_nonce"})})
@Getter
@Setter
@NoArgsConstructor
public class AttendanceRecord extends AttendanceAudited {

    /** Longest observation the professor can write. */
    public static final int MAX_OBSERVATION_LENGTH = 200;

    /** Rows read together when the tags of several records are loaded. */
    private static final int TAGS_BATCH_SIZE = 100;

    /** Length of the column that holds a ticket nonce. */
    private static final int TICKET_NONCE_LENGTH = 64;

    /** Class the record belongs to. */
    @Column(name = "class_session_id", nullable = false)
    private UUID classSessionId;

    /** User identifier of the student. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Present or absent status given to the student. */
    @Column(name = "status_id", nullable = false)
    private UUID statusId;

    /** How the record was taken. */
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = ENUM_LENGTH)
    private AttendanceMethod method;

    /** Who set the record. */
    @Enumerated(EnumType.STRING)
    @Column(name = "marked_by", nullable = false, length = ENUM_LENGTH)
    private AttendanceMarkedBy markedBy;

    /** Complementary statuses (late, left early...) that go with the mark. */
    @ElementCollection
    @CollectionTable(name = "attendance_record_tag", joinColumns = @JoinColumn(name = "record_id"))
    @Column(name = "status_id", nullable = false)
    @BatchSize(size = TAGS_BATCH_SIZE)
    private Set<UUID> tagIds = new HashSet<>();

    /** Free note of the professor about this attendance, if any. */
    @Column(name = "observation", length = MAX_OBSERVATION_LENGTH)
    private String observation;

    /** Nonce of the QR ticket that registered the student, if any. */
    @Column(name = "ticket_nonce", length = TICKET_NONCE_LENGTH)
    private String ticketNonce;
}
