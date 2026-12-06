package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.domain.ContentFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Newly persisted question and its canonical tags.
 * @param id post identifier
 * @param forumId containing forum
 * @param cohortId owning cohort
 * @param authorUserId gateway user identifier
 * @param postType QUESTION or CHALLENGE_RESOLUTION
 * @param challengeId target challenge if resolution
 * @param title stored title
 * @param contentMarkdown stored source, written in {@code contentFormat}
 * @param status initial OPEN state
 * @param tags canonical associated tags
 * @param score initial vote score
 * @param answersCount initial answer count
 * @param createdAt database creation time
 * @param contentFormat MARKDOWN or HTML
 */
// The response contract requires a documented component for each API field.
@SuppressWarnings("PMD.CommentSize")
public record QuestionResponse(UUID id,
        @JsonProperty("forum_id") UUID forumId,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("author_user_id") UUID authorUserId,
        @JsonProperty("post_type") String postType,
        @JsonProperty("challenge_id") UUID challengeId,
        String title,
        @JsonProperty("content_markdown") String contentMarkdown,
        String status, List<TagResponse> tags, int score,
        @JsonProperty("answers_count") int answersCount,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("content_format") String contentFormat) {

    /**
     * Backward-compatible constructor for a question without a content format; it reads as MARKDOWN.
     *
     * @param pId post identifier
     * @param pForumId containing forum
     * @param pCohortId owning cohort
     * @param pAuthorUserId gateway user identifier
     * @param pPostType QUESTION or CHALLENGE_RESOLUTION
     * @param pChallengeId target challenge if resolution
     * @param pTitle stored title
     * @param pContentMarkdown stored Markdown source
     * @param pStatus initial OPEN state
     * @param pTags canonical associated tags
     * @param pScore initial vote score
     * @param pAnswersCount initial answer count
     * @param pCreatedAt database creation time
     */
    public QuestionResponse(UUID pId, UUID pForumId, UUID pCohortId, UUID pAuthorUserId, String pPostType,
                            UUID pChallengeId, String pTitle, String pContentMarkdown, String pStatus,
                            List<TagResponse> pTags, int pScore, int pAnswersCount, Instant pCreatedAt) {
        this(pId, pForumId, pCohortId, pAuthorUserId, pPostType, pChallengeId, pTitle, pContentMarkdown, pStatus, pTags,
                pScore, pAnswersCount, pCreatedAt, ContentFormat.MARKDOWN.name());
    }
}
