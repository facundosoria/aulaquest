package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Identity of one draw of a challenge pool variant (V129): a variant is
 * drawn to a student once.
 *
 * @param variantId the variant row the student was drawn to
 * @param studentId the student
 */
@Embeddable
public record ChallengePoolDrawKey(
        @Column(name = "variant_id", nullable = false, updatable = false,
                length = ChallengePoolDrawKey.VARIANT_ID_LENGTH) String variantId,
        @Column(name = "student_id", nullable = false, updatable = false,
                length = ChallengePoolDrawKey.STUDENT_ID_LENGTH) String studentId) {

    /** Column length of the variant identifier. */
    static final int VARIANT_ID_LENGTH = 36;

    /** Column length of the student identifier. */
    static final int STUDENT_ID_LENGTH = 255;
}
