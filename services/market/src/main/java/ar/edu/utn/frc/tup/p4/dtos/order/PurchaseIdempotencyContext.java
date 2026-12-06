package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;

import java.util.UUID;

/**
 * Immutable input of an idempotent purchase: who, where, what and with
 * which key.
 *
 * @param organizationId organization of the purchase; the key is scoped to it
 * @param idempotencyKey client-supplied idempotency key
 * @param studentId requesting student id, already normalized
 * @param courseId course cohort identifier
 * @param target the requested offer or chest (US-12004 T04)
 */
public record PurchaseIdempotencyContext(UUID organizationId, String idempotencyKey, String studentId,
                                         String courseId, PurchaseTarget target) {

    /**
     * Context of a direct purchase of a catalog offer.
     *
     * @param organization organization of the purchase
     * @param key client-supplied idempotency key
     * @param student requesting student id, already normalized
     * @param course course cohort identifier
     * @param offerId requested catalog offer identifier
     */
    public PurchaseIdempotencyContext(UUID organization, String key, String student, String course, Long offerId) {
        this(organization, key, student, course, PurchaseTarget.offer(offerId));
    }

    /**
     * Requested offer of a direct purchase.
     *
     * @return the offer identifier, or {@code null} for a chest purchase
     */
    public Long offerId() {
        return target.kind() == OrderKind.DIRECT ? target.id() : null;
    }
}
