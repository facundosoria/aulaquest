package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * The single post visibility predicate, as SQL over the posts alias {@code p}.
 * Queries AND {@link #PREDICATE} into their WHERE clause and bind it with
 * {@link #bind}; never copy its parts. Contract in docs-community/FEED.md.
 */
public final class PostVisibilitySql {

    /** HIDDEN posts leave every listing, for every viewer (HU-C6.2-T15). */
    private static final String HIDDEN_RULE = "p.status <> 'HIDDEN'";

    /**
     * Resolutions (D18; ARQUITECTURA §8): teacher, author, read-only cohort, or the
     * challenge is released in the cohort. Mirrors {@code PostVisibilityService} so
     * feed and thread agree. A release is only read here; it is recorded beforehand
     * by {@code ChallengeReleaseService}, because SQL cannot call Roadmap or Engine.
     */
    private static final String RESOLUTION_RULE = "(p.post_type <> 'CHALLENGE_RESOLUTION'"
            + " OR :viewer_is_teacher OR p.author_user_id = :viewer_id"
            + " OR EXISTS (SELECT 1 FROM cohort_communities cc"
            + " WHERE cc.cohort_id = p.cohort_id AND cc.status = 'READ_ONLY')"
            + " OR EXISTS (SELECT 1 FROM challenge_releases cr"
            + " WHERE cr.cohort_id = p.cohort_id AND cr.challenge_id = p.challenge_id))";

    /** Visibility of one post for the bound viewer; soft deletion is not part of it. */
    public static final String PREDICATE = HIDDEN_RULE + " AND " + RESOLUTION_RULE;

    /**
     * Resolutions the viewer could see were it not for D18: visible by moderation
     * status, but their challenge is not released yet.
     */
    public static final String LOCKED_RESOLUTION = HIDDEN_RULE
            + " AND p.post_type = 'CHALLENGE_RESOLUTION' AND NOT " + RESOLUTION_RULE;

    private PostVisibilitySql() {
        // Holds SQL constants only.
    }

    /**
     * Adds the {@code viewer_*} parameters that {@link #PREDICATE} references.
     * @param params parameters of the enclosing query
     * @param viewer resolved caller
     * @return the same parameters, for chaining
     */
    public static MapSqlParameterSource bind(final MapSqlParameterSource params, final PostViewer viewer) {
        return params.addValue("viewer_id", viewer.userId())
                .addValue("viewer_is_teacher", viewer.teacher());
    }
}
