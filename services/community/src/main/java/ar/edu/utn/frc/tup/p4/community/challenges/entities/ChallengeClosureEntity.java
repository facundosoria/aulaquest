package ar.edu.utn.frc.tup.p4.community.challenges.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Entidad JPA correspondiente a la tabla challenge_closures.
 */
@Entity
@Table(name = "challenge_closures")
@IdClass(ChallengeClosureId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeClosureEntity {

    /** Identificador del usuario que cerro el desafio. */
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Identificador del desafio. */
    @Id
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;

    /** Identificador de la cohorte en la que cerro el desafio. */
    @Id
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Organization that owns the cohort. */
    @Id
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Tipo de evento que origino el cierre. */
    @Column(name = "source_event_type", nullable = false)
    private String sourceEventType;

    /** Momento en que se produjo el cierre. */
    @Column(name = "closed_at", nullable = false)
    private Instant closedAt;

}
