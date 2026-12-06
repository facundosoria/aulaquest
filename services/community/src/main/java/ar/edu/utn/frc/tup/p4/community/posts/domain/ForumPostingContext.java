package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.util.UUID;

/**
 * Existing forum ownership and current write restrictions.
 * @param cohortId owning cohort
 * @param archived whether the forum is archived and rejects new posts
 * @param readOnly whether the community rejects writes
 */
public record ForumPostingContext(UUID cohortId, boolean archived, boolean readOnly) {
}
