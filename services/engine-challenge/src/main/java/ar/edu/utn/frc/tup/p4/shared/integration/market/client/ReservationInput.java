package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import java.util.UUID;

/** Immutable identity and rules needed to reserve Accounting resources for an attempt.
 * @param attemptId persisted Motor attempt identifier used as Accounting's challenge identity
 * @param studentId student requesting the reservation
 * @param courseId course where the attempt takes place
 * @param category attempt category used to select the Accounting attempt type
 * @param contentType owning content service
 * @param lifeAtStake whether Accounting must reserve a life
 * @param itemReservationPolicy item selection rules from the pinned challenge version
 * @param isExam the decided exam flag: true only for an exam attempt, or null when unknown
 * @param organizationId organization owning the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record ReservationInput(
        UUID attemptId,
        UUID studentId,
        UUID courseId,
        ChallengeCategory category,
        ChallengeType contentType,
        boolean lifeAtStake,
        ItemReservationPolicy itemReservationPolicy,
        Boolean isExam,
        UUID organizationId) {

    /** Backward-compatible constructor without exam metadata.
     * @param attemptId persisted Motor attempt identifier
     * @param studentId student requesting the reservation
     * @param courseId course where the attempt takes place
     * @param category attempt category
     * @param contentType owning content service
     * @param lifeAtStake whether Accounting must reserve a life
     * @param itemReservationPolicy item selection rules
     */
    public ReservationInput(UUID initialAttemptId, UUID initialStudentId, UUID initialCourseId,
            ChallengeCategory initialCategory, ChallengeType initialContentType, boolean initialLifeAtStake,
            ItemReservationPolicy initialItemReservationPolicy) {
        this(initialAttemptId, initialStudentId, initialCourseId, initialCategory, initialContentType,
                initialLifeAtStake, initialItemReservationPolicy, null, null);
    }

    /** Creates an input with the default item policy for existing callers.
     * @param initialAttemptId persisted Motor attempt identifier
     * @param initialStudentId student requesting the reservation
     * @param initialCourseId course where the attempt takes place
     * @param initialCategory attempt category
     * @param initialContentType owning content service
     * @param initialLifeAtStake whether Accounting must reserve a life
     */
    public ReservationInput(UUID initialAttemptId, UUID initialStudentId, UUID initialCourseId,
            ChallengeCategory initialCategory, ChallengeType initialContentType, boolean initialLifeAtStake) {
        this(initialAttemptId, initialStudentId, initialCourseId, initialCategory, initialContentType,
                initialLifeAtStake, ItemReservationPolicy.unrestricted(), null, null);
    }
}
