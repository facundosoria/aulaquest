package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Schema mapping of {@code attempt_regrade_profiles} (V132).
 *
 * <p>Same role as {@link RetestBatchEntity}: the application writes the table with JDBC through
 * {@code RetestRepository}; this entity only lets Hibernate create it on H2 and validate it on PostgreSQL.
 */
@Entity
@Table(name = "attempt_regrade_profiles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class RetestProfileEntity {

    /** The re-correction the rubric belongs to. */
    @Id
    @Column(name = "regrade_id", nullable = false, updatable = false)
    private UUID regradeId;

    /** The rubric the run is graded with. */
    @Column(name = "evaluation_profile_id", nullable = false, updatable = false)
    private UUID evaluationProfileId;
}
