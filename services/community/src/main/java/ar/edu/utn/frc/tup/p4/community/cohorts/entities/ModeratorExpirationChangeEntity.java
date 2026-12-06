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
 * One move of the expiration of a moderator assignment: who did it, when, and
 * the expiration before and after. The assignment itself keeps a single row.
 */
@Entity
@Table(name = "moderator_expiration_changes")
@Getter
@Setter
@NoArgsConstructor
public class ModeratorExpirationChangeEntity {

    /** Unique identifier of the change. */
    @Id
    private UUID id;

    /** Assignment whose expiration moved. */
    @Column(name = "assignment_id", nullable = false)
    private UUID assignmentId;

    /** Cohort of the assignment. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Teacher or admin who moved the expiration. */
    @Column(name = "changed_by_user_id", nullable = false)
    private UUID changedByUserId;

    /** Instant of the change. */
    @Column(name = "changed_at", nullable = false)
    private Instant changedAt = Instant.now();

    /** Expiration before the change; null when the assignment was indefinite. */
    @Column(name = "previous_expires_at")
    private Instant previousExpiresAt;

    /** Expiration after the change. */
    @Column(name = "new_expires_at", nullable = false)
    private Instant newExpiresAt;
}
