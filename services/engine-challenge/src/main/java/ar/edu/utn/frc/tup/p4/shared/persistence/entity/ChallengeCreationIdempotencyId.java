package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import lombok.NoArgsConstructor;

/** Composite identity for a challenge creation idempotency row. */
@NoArgsConstructor
public class ChallengeCreationIdempotencyId implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Organization of the author. */
    private UUID organizationId;
    /** Author the key belongs to. */
    private UUID authorId;
    /** Key the client sent. */
    private String idempotencyKey;

    /** Compares the three parts of the identity.
     * @param other object to compare with
     * @return whether both identities hold the same organization, author and key
     */
    @Override
    public boolean equals(Object other) {
        if (!(other instanceof ChallengeCreationIdempotencyId that)) {
            return false;
        }
        return Objects.equals(organizationId, that.organizationId)
                && Objects.equals(authorId, that.authorId)
                && Objects.equals(idempotencyKey, that.idempotencyKey);
    }

    /** Hashes the three parts of the identity.
     * @return hash of the organization, author and key
     */
    @Override
    public int hashCode() {
        return Objects.hash(organizationId, authorId, idempotencyKey);
    }
}
