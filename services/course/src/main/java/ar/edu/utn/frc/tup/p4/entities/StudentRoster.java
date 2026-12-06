package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing a student officially listed in the roster of a Course
 * Cohort. Being listed is the condition that validates an Enrollment
 * automatically.
 */
@Entity
@Table(name = "student_roster")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentRoster {

    /** Maximum allowed characters for the student number. */
    public static final int MAX_STUDENT_NUMBER_LENGTH = 30;

    /** Maximum allowed characters for the institutional email. */
    public static final int MAX_INSTITUTIONAL_EMAIL_LENGTH = 150;

    /** Maximum allowed characters for the student first name. */
    public static final int MAX_FIRST_NAME_LENGTH = 80;

    /** Maximum allowed characters for the student last name. */
    public static final int MAX_LAST_NAME_LENGTH = 80;

    /** Maximum allowed characters for the invitation status column. */
    public static final int MAX_INVITATION_STATUS_LENGTH = 20;

    /** Maximum allowed characters for the invitation kind column. */
    public static final int MAX_INVITATION_KIND_LENGTH = 10;

    /** Maximum allowed characters for the skip reason column. */
    public static final int MAX_SKIP_REASON_LENGTH = 30;

    /** Maximum allowed characters for the bounce reason column. */
    public static final int MAX_BOUNCE_REASON_LENGTH = 255;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Course Cohort this roster entry belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_cohort_id", nullable = false)
    private CourseCohort courseCohort;

    /** Institutional student number; null when the roster was loaded with emails only. */
    @Column(name = "student_number", length = MAX_STUDENT_NUMBER_LENGTH)
    private String studentNumber;

    /** Student that claimed this roster entry; null until somebody enrolls. */
    @Column(name = "student_id")
    private UUID studentId;

    /** Institutional email of the listed student. */
    @Column(name = "institutional_email", nullable = false, length = MAX_INSTITUTIONAL_EMAIL_LENGTH)
    private String institutionalEmail;

    /** First name of the listed student; null when the roster was loaded without names. */
    @Column(name = "first_name", length = MAX_FIRST_NAME_LENGTH)
    private String firstName;

    /** Last name of the listed student; null when the roster was loaded without names. */
    @Column(name = "last_name", length = MAX_LAST_NAME_LENGTH)
    private String lastName;

    /** Where the invitation of this entry stands; the panel of the professor reads it. */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "invitation_status", nullable = false, length = MAX_INVITATION_STATUS_LENGTH)
    private InvitationStatus invitationStatus = InvitationStatus.NOT_INVITED;

    /** How the users service classified the account; null until it answers. */
    @Enumerated(EnumType.STRING)
    @Column(name = "invitation_kind", length = MAX_INVITATION_KIND_LENGTH)
    private InvitationKind invitationKind;

    /** Why the users service will not invite this entry; null when it does. */
    @Column(name = "skip_reason", length = MAX_SKIP_REASON_LENGTH)
    private String skipReason;

    /** Moment the invitation was asked for. */
    @Column(name = "invited_at")
    private Instant invitedAt;

    /** Moment Notifications reported the last mail as sent. */
    @Column(name = "last_sent_at")
    private Instant lastSentAt;

    /** Real expiry of the link, as reported by the users service. */
    @Column(name = "link_expires_at")
    private Instant linkExpiresAt;

    /** Moment the student confirmed the email. */
    @Column(name = "registered_at")
    private Instant registeredAt;

    /** Moment the mail was reported as failed or bounced. */
    @Column(name = "bounced_at")
    private Instant bouncedAt;

    /** Moment the professor was alerted about this entry; null while not alerted. */
    @Column(name = "alerted_at")
    private Instant alertedAt;

    /** Reason the mail failed or bounced. */
    @Column(name = "bounce_reason", length = MAX_BOUNCE_REASON_LENGTH)
    private String bounceReason;

    /** Times the invitation was published without the users service answering. */
    @Column(name = "send_attempts", nullable = false)
    private int sendAttempts;

    /** Batch in which the entry was last published; a retry reuses it. */
    @Column(name = "last_batch_id")
    private UUID lastBatchId;

    /** Whether the last batch was a resend, which the retry keeps. */
    @Column(name = "last_batch_resend", nullable = false)
    private boolean lastBatchResend;

    /** Last time the invitation was published; the retry job waits after it. */
    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    /** Last mail whose delivery result is accepted for this entry. */
    @Column(name = "last_mail_event_id")
    private UUID lastMailEventId;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Identifier of the user who created this roster entry. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Identifier of the user who last updated this roster entry. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Whether the roster entry is active. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Binds this roster entry to the student that claimed the number.
     * @param claimingStudentId student claiming this roster entry
     */
    public void claimBy(UUID claimingStudentId) {
        this.studentId = claimingStudentId;
        this.lastUpdatedUser = claimingStudentId;
        this.lastUpdatedDatetime = LocalDateTime.now();
    }

    /**
     * JPA lifecycle callback executed before entity is persisted.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdDatetime == null) {
            this.createdDatetime = LocalDateTime.now();
        }
        if (this.lastUpdatedDatetime == null) {
            this.lastUpdatedDatetime = this.createdDatetime;
        }
    }
}
