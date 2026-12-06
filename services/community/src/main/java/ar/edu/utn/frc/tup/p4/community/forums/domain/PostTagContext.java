package ar.edu.utn.frc.tup.p4.community.forums.domain;

import java.util.UUID;

/**
 * Persisted ownership and write state of a locked post.
 * @param cohortId owning cohort
 * @param authorId post author
 * @param readOnly whether the community rejects writes
 */
public record PostTagContext(UUID cohortId, UUID authorId, boolean readOnly) {
}
