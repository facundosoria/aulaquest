package ar.edu.utn.frc.tup.p4.community.challenges.entities;

import java.io.Serializable;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Composite primary key of the challenge_releases table.
 */
@Getter
@Setter
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
public class ChallengeReleaseId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Course cohort id. */
    private UUID cohortId;

    /** Challenge id. */
    private UUID challengeId;
}
