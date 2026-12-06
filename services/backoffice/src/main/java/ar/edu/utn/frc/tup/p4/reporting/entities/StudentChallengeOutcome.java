package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Settled challenge of a student in a course (V30): what the challenge
 * counters of {@link StudentActivitySummary} are made of.
 */
@Entity
@Table(name = "student_challenge_outcome", schema = "reporting")
@IdClass(StudentChallengeId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StudentChallengeOutcome {

    /** Maximum character length of identifiers. */
    private static final int ID_LENGTH = 64;

    /** Maximum character length of the status. */
    private static final int STATUS_LENGTH = 16;

    /** Course/cohort identifier. */
    @Id
    @Column(name = "course_id", nullable = false, length = ID_LENGTH)
    private String courseId;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, length = ID_LENGTH)
    private String studentId;

    /** Organization that owns the course challenge outcome. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Challenge identifier. */
    @Id
    @Column(name = "challenge_id", nullable = false, length = ID_LENGTH)
    private String challengeId;

    /** How the challenge was settled. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ChallengeOutcomeStatus status;

    /** When the attempt that settled it closed, or null when unknown. */
    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

}
