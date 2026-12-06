package ar.edu.utn.frc.tup.p4.community.challenges.entities;

import java.io.Serializable;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Clave primaria compuesta para la tabla challenge_closures.
 */
@Getter
@Setter
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeClosureId implements Serializable {

    /** Identificador de version para serializacion. */
    private static final long serialVersionUID = 1L;

    /** Identificador del usuario. */
    private UUID userId;

    /** Identificador del desafio. */
    private UUID challengeId;

    /** Identificador de la cohorte. */
    private UUID cohortId;

    /** Organization that owns the cohort. */
    private UUID organizationId;
}
