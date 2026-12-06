package ar.edu.utn.frc.tup.p4.services;

import java.math.BigDecimal;

/**
 * Computes a deterministic fingerprint of a purchase's or a goal
 * contribution's canonical content, used to distinguish a legitimate
 * idempotency-key retry from a key conflict.
 */
public interface RequestFingerprintService {

    /**
     * Computes a deterministic SHA-256 fingerprint over the canonical
     * purchase content.
     *
     * @param studentId identifier of the purchasing student
     * @param courseId identifier of the course cohort
     * @param offerId identifier of the purchased catalog offer
     * @return lowercase hex SHA-256 digest (64 chars)
     * @throws NullPointerException if any argument is null
     */
    String fingerprint(String studentId, String courseId, Long offerId);

    /**
     * Computes a deterministic SHA-256 fingerprint over the canonical
     * content of a chest purchase (US-12004 T04). A {@code CHEST} marker
     * keeps it different from the fingerprint of a direct purchase with
     * the same identifier.
     *
     * @param studentId identifier of the purchasing student
     * @param courseId identifier of the course cohort
     * @param chestId identifier of the purchased chest
     * @return lowercase hex SHA-256 digest (64 chars)
     * @throws NullPointerException if any argument is null
     */
    String fingerprintChest(String studentId, String courseId, Long chestId);

    /**
     * Computes a deterministic SHA-256 fingerprint over the canonical content
     * of a goal contribution (US-9473 T03). The amount is compared by value,
     * so {@code 200} and {@code 200.00} give the same fingerprint.
     *
     * @param studentId identifier of the contributing student
     * @param courseId identifier of the course cohort
     * @param goalId identifier of the collective goal
     * @param amount amount the student asked to contribute
     * @return lowercase hex SHA-256 digest (64 chars)
     * @throws NullPointerException if any argument is null
     */
    String fingerprintContribution(String studentId, String courseId, Long goalId, BigDecimal amount);
}
