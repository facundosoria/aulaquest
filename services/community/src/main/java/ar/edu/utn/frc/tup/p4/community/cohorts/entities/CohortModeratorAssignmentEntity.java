package ar.edu.utn.frc.tup.p4.community.cohorts.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity representing a student moderator assignment in a cohort.
 */
@Entity
@Table(name = "cohort_moderator_assignments")
@Getter
@Setter
@NoArgsConstructor
public class CohortModeratorAssignmentEntity {

    /** Unique identifier of the assignment. */
    @Id
    private UUID id;

    /** Cohort community identifier. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Student user identifier in users service. */
    @Column(name = "student_user_id", nullable = false)
    private UUID studentUserId;

    /** Teacher or admin user identifier who designated the moderator. */
    @Column(name = "assigned_by_user_id", nullable = false)
    private UUID assignedByUserId;

    /** Designation timestamp. */
    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt = Instant.now();

    /** Optional expiration timestamp; null indicates indefinite validity. */
    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Revocation timestamp; null while assignment remains active. */
    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** User identifier of the teacher or admin who revoked the assignment. */
    @Column(name = "revoked_by_user_id")
    private UUID revokedByUserId;

    /** Reason for the designation. */
    @Column(name = "reason")
    private String reason;

    /** Reason for revocation if applicable. */
    @Column(name = "revocation_reason")
    private String revocationReason;

    /**
     * Applies the validity rule of the schema (V1): not revoked and not expired.
     * Keep in sync with the JPQL of {@code existsActiveModeratorAssignment}.
     *
     * @param now instant to evaluate the rule at
     * @return true while the assignment is valid at {@code now}
     */
    public boolean isActiveAt(final Instant now) {
        return revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
    }
}
