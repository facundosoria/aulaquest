package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Author names of a post thread (HU-C5.1): the post, its comments, its answers
 * and their comments, resolved in one batch. Callers apply it after the
 * thread's transaction commits, so users-service never holds it open.
 */
@Service
public class PostThreadAuthorService {

    /** Author names, cached; users-service failures fall back to a placeholder. */
    private final UserDisplayNames displayNames;

    /**
     * Creates the service.
     * @param userDisplayNames author names through users-service
     */
    public PostThreadAuthorService(final UserDisplayNames userDisplayNames) {
        this.displayNames = userDisplayNames;
    }

    /**
     * Resolves every author of the thread in one batch: one users-service call
     * when every author is active (see {@link UserDisplayNames}).
     * @param thread the thread as read from the database
     * @return the same thread with {@code author.display_name} and
     *         {@code author.avatar_url} everywhere
     */
    public PostDetailResponse withAuthorNames(final PostDetailResponse thread) {
        return thread.withAuthorNames(PostAuthors.byUserId(displayNames.resolve(authorIds(thread))));
    }

    /**
     * Resolves the author of a single answer.
     * @param answer the answer as returned by domain service
     * @return the same answer wrapped with its resolved author
     */
    public ThreadAnswerResponse withAuthorName(final PostAnswerResponse answer) {
        final Map<UUID, PostAuthorResponse> map = PostAuthors.byUserId(
                displayNames.resolve(List.of(answer.authorUserId())));
        return ThreadAnswerResponse.of(answer).withAuthorNames(map);
    }

    /**
     * Resolves the author of a single comment.
     * @param comment the comment as returned by the domain service
     * @return the same comment with {@code author.display_name}
     */
    public PostCommentResponse commentWithAuthorName(final PostCommentResponse comment) {
        return comment.withAuthorNames(PostAuthors.byUserId(
                displayNames.resolve(List.of(comment.authorUserId()))));
    }

    // Repeats are fine: UserDisplayNames sends each id once.
    private static List<UUID> authorIds(final PostDetailResponse thread) {
        final List<UUID> ids = new ArrayList<>();
        ids.add(thread.authorUserId());
        thread.comments().forEach(comment -> ids.add(comment.authorUserId()));
        thread.answers().forEach(answer -> {
            ids.add(answer.answer().authorUserId());
            answer.answer().comments().forEach(comment -> ids.add(comment.authorUserId()));
        });
        return ids;
    }
}
