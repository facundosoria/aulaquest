package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.util.List;
import java.util.UUID;

/**
 * Normalized feed criteria; null optional fields mean "no filter".
 * @param cohortId cohort whose posts are listed
 * @param forumId optional forum
 * @param tab tab filter and order
 * @param tags canonical tag names, a post must have all of them; empty means no tag filter
 * @param query optional full-text query, never blank
 * @param page zero-based page index
 * @param size page size
 * @param authorScope authors whose posts are listed; {@link FeedAuthorScope#ALL} when not narrowed
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record FeedFilter(UUID cohortId, UUID forumId, FeedTab tab, List<String> tags, String query,
        int page, int size, FeedAuthorScope authorScope) {

    /**
     * Rows skipped before the page; long, so a huge page index cannot overflow.
     * @return page times size
     */
    public long offset() {
        return (long) page * size;
    }
}
