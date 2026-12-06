package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Manual completion mark of one student's section or subsection. */
@Entity
@Table(name = "student_section_completion")
@Getter
@NoArgsConstructor
public class StudentSectionCompletion {

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Section or subsection marked by the student. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_section_id", nullable = false)
    private CourseSection courseSection;

    /** Validated enrollment that owns this mark. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enrollment_id", nullable = false)
    private Enrollment enrollment;

    /** Instant of the most recent completion action. */
    @Column(name = "completion_datetime", nullable = false)
    private LocalDateTime completionDatetime;

    /** Audit timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Audit actor. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Audit timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** Audit actor. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /** Current completion state; false preserves the historical row. */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Creates an active completion mark.
     * @param section completed section or subsection
     * @param studentEnrollment enrollment that owns the mark
     * @param actor student who completed the section
     */
    public StudentSectionCompletion(CourseSection section, Enrollment studentEnrollment, UUID actor) {
        this.courseSection = section;
        this.enrollment = studentEnrollment;
        this.active = true;
        this.createdUser = actor;
        this.lastUpdatedUser = actor;
        this.completionDatetime = LocalDateTime.now();
        this.createdDatetime = completionDatetime;
        this.lastUpdatedDatetime = completionDatetime;
    }

    /**
     * Reactivates a previous mark.
     * @param actor student who completes the section again
     */
    public void complete(UUID actor) {
        this.active = true;
        this.completionDatetime = LocalDateTime.now();
        this.lastUpdatedDatetime = completionDatetime;
        this.lastUpdatedUser = actor;
    }

    /**
     * Clears the mark without removing its audit history.
     * @param actor student who clears the completion mark
     */
    public void clear(UUID actor) {
        this.active = false;
        this.lastUpdatedDatetime = LocalDateTime.now();
        this.lastUpdatedUser = actor;
    }
}
