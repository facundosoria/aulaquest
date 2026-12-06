package ar.edu.utn.frc.tup.p4.community.support;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import java.time.Instant;
import java.util.UUID;

/**
 * Builds answer entities for tests that need a plain, visible, unsealed answer.
 */
public final class AnswerFixtures {

    private AnswerFixtures() {
    }

    /**
     * Builds an answer that is not accepted, sealed, hidden or deleted. The caller saves it.
     *
     * @param postId post the answer belongs to
     * @param authorId author of the answer
     * @param content markdown content of the answer
     * @return the unsaved answer
     */
    public static PostAnswerEntity plainAnswer(final UUID postId, final UUID authorId, final String content) {
        final PostAnswerEntity answer = new PostAnswerEntity();
        answer.setId(UUID.randomUUID());
        answer.setPostId(postId);
        answer.setAuthorUserId(authorId);
        answer.setContentMarkdown(content);
        answer.setScore(0);
        answer.setUpvotesCount(0);
        answer.setDownvotesCount(0);
        answer.setAccepted(false);
        answer.setTeacherValidated(false);
        answer.setHidden(false);
        answer.setDeleted(false);
        answer.setCreatedAt(Instant.now());
        answer.setUpdatedAt(Instant.now());
        return answer;
    }
}
