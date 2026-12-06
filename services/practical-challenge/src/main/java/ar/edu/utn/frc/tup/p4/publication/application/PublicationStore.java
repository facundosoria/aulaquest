package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable, append-only store of publications. A challenge has one per revision (1, 2, ...) and one per
 * {@code (challenge, operation)}; rows are never updated or deleted. A published challenge that is edited gets
 * the next revision; an attempt keeps the revision it started from.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PublicationStore {

    /** Revision number of the first publication of a challenge. */
    int FIRST_REVISION = 1;

    /**
     * Finds the publication an operation produced.
     * @param challengeId the challenge
     * @param operationId the idempotency key
     * @return the publication, empty when the operation froze nothing
     */
    Optional<StoredPublication> findByOperation(String challengeId, String operationId);

    /**
     * Finds the newest revision of a challenge, the one new attempts start from.
     * @param challengeId the challenge
     * @return the publication, empty when the challenge was never published
     */
    Optional<StoredPublication> findLatest(String challengeId);

    /**
     * Lists every revision of a challenge, the oldest first.
     * @param challengeId the challenge
     * @return the publications, empty when the challenge was never published
     */
    List<StoredPublication> findAll(String challengeId);

    /**
     * Finds the revision of a challenge that carries a publication identity. Two revisions with the same content
     * share the identity; the newest of them is answered, which is equivalent because the content is the same.
     * @param challengeId the challenge
     * @param publicationId the identity an attempt was opened with
     * @return the publication, empty when no revision of the challenge has that identity
     */
    default Optional<StoredPublication> findByPublicationId(String challengeId, UUID publicationId) {
        if (publicationId == null) {
            return Optional.empty();
        }
        List<StoredPublication> all = findAll(challengeId);
        for (int index = all.size() - 1; index >= 0; index--) {
            if (publicationId.equals(all.get(index).snapshot().publicationId())) {
                return Optional.of(all.get(index));
            }
        }
        return Optional.empty();
    }

    /**
     * Appends a publication.
     * @param publication what to store
     * @return the stored publication
     * @throws DuplicatePublicationException when the challenge or the operation already has one
     */
    StoredPublication save(StoredPublication publication);

    /**
     * A stored freeze.
     * @param operationId the operation that produced it
     * @param fingerprint fingerprint of the request that produced it
     * @param snapshot the immutable snapshot
     * @param createdAt when it was stored
     * @param revisionNumber position of the revision among the publications of the challenge, starting at 1
     */
    record StoredPublication(String operationId, String fingerprint, PublicationSnapshot snapshot,
            Instant createdAt, int revisionNumber) {

        /**
         * A first revision.
         * @param operation the operation that produced it
         * @param requestFingerprint fingerprint of the request that produced it
         * @param frozen the immutable snapshot
         * @param storedAt when it was stored
         */
        public StoredPublication(String operation, String requestFingerprint, PublicationSnapshot frozen,
                Instant storedAt) {
            this(operation, requestFingerprint, frozen, storedAt, FIRST_REVISION);
        }
    }

    /** The revision number or the operation of the challenge already has a publication. */
    final class DuplicatePublicationException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        /** Creates the exception. */
        public DuplicatePublicationException() {
            this(null);
        }

        /**
         * Creates the exception.
         * @param cause the storage failure, may be null
         */
        public DuplicatePublicationException(Throwable cause) {
            super("The revision or the operation of the challenge already has a publication", cause);
        }
    }
}
