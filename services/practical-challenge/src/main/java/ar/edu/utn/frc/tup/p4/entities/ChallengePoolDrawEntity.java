package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A variant of a challenge pool drawn to a student, counted once per
 * student (V129). The draw distribution of the pool is computed from these
 * rows, so they are never edited.
 */
@Entity
@Table(name = "challenge_pool_draws")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChallengePoolDrawEntity {

    /** Length of the Motor challenge identifier, as V129 declares it. */
    private static final int MOTOR_CHALLENGE_ID_LENGTH = 255;

    /** The variant and the student. */
    @EmbeddedId
    private ChallengePoolDrawKey key;

    /** The Motor id of the pool the variant belongs to. */
    @Column(name = "motor_challenge_id", nullable = false, updatable = false, length = MOTOR_CHALLENGE_ID_LENGTH)
    private String motorChallengeId;

    /** When the variant was drawn to the student. */
    @Column(name = "drawn_at", nullable = false, updatable = false)
    private Instant drawnAt;

    /**
     * Records one draw.
     * @param identity the variant and the student
     * @param motorId the Motor challenge id of the pool
     * @param when the instant of the draw
     */
    public ChallengePoolDrawEntity(ChallengePoolDrawKey identity, String motorId, Instant when) {
        key = identity;
        motorChallengeId = motorId;
        drawnAt = when;
    }
}
