package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One post of the feed, without its body.
 * @param id post identifier
 * @param forumId forum of the post
 * @param postType QUESTION or CHALLENGE_RESOLUTION
 * @param title post title
 * @param status post status; HIDDEN marks moderated posts for those who see them
 * @param author author id and display name (HU-C5.1)
 * @param tags canonical tags, ordered by normalized name
 * @param score upvotes minus downvotes
 * @param answersCount number of answers
 * @param isFeatured whether a teacher featured the post
 * @param hasAcceptedAnswer whether an accepted, non-deleted answer exists
 * @param isTeacherValidated whether a teacher sealed the post (POST /posts/{postId}/validation)
 * @param createdAt publication time
 * @param myVote current user vote: 1, -1, or 0
 * @param excerpt plain-text excerpt of the post content
 * @param attachments attachments, oldest first; empty when the post has none
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record FeedItemResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("forum_id") UUID forumId,
        @JsonProperty("post_type") String postType,
        @JsonProperty("title") String title,
        @JsonProperty("status") String status,
        @JsonProperty("author") PostAuthorResponse author,
        @JsonProperty("tags") List<TagResponse> tags,
        @JsonProperty("score") int score,
        @JsonProperty("answers_count") int answersCount,
        @JsonProperty("is_featured") boolean isFeatured,
        @JsonProperty("has_accepted_answer") boolean hasAcceptedAnswer,
        @JsonProperty("is_teacher_validated") boolean isTeacherValidated,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("my_vote") int myVote,
        @JsonProperty("excerpt") String excerpt,
        @JsonProperty("attachments") List<FeedAttachmentResponse> attachments
) {

    /**
     * Copies the item with the tags read by the page's single tag query.
     * @param pageTags tags of this post
     * @return the complete item
     */
    public FeedItemResponse withTags(final List<TagResponse> pageTags) {
        return new FeedItemResponse(id, forumId, postType, title, status, author, List.copyOf(pageTags),
                score, answersCount, isFeatured, hasAcceptedAnswer, isTeacherValidated,
                createdAt, myVote, excerpt, attachments);
    }

    /**
     * Copies the item with the attachments read by the page's single attachment query.
     * @param pageAttachments attachments of this post
     * @return the complete item
     */
    public FeedItemResponse withAttachments(final List<FeedAttachmentResponse> pageAttachments) {
        return new FeedItemResponse(id, forumId, postType, title, status, author, tags,
                score, answersCount, isFeatured, hasAcceptedAnswer, isTeacherValidated,
                createdAt, myVote, excerpt,
                List.copyOf(pageAttachments));
    }

    /**
     * Copies the item with its author's resolved name.
     * @param namedAuthor the same author, with {@code display_name}
     * @return the complete item
     */
    public FeedItemResponse withAuthor(final PostAuthorResponse namedAuthor) {
        return new FeedItemResponse(id, forumId, postType, title, status, namedAuthor, tags,
                score, answersCount, isFeatured, hasAcceptedAnswer, isTeacherValidated,
                createdAt, myVote, excerpt, attachments);
    }

    /**
     * Copies the item with an excerpt.
     * @param plainExcerpt excerpt in plain text
     * @return the complete item
     */
    public FeedItemResponse withExcerpt(final String plainExcerpt) {
        return new FeedItemResponse(id, forumId, postType, title, status, author, tags,
                score, answersCount, isFeatured, hasAcceptedAnswer, isTeacherValidated,
                createdAt, myVote, plainExcerpt, attachments);
    }
}
