package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.Map;
import java.util.UUID;

/**
 * An answer inside a thread with its author (HU-C5.1). The answer is written
 * inline: the JSON is every field of the answer plus {@code author}.
 * @param answer the answer and its comments
 * @param author author id and display name
 */
// AnswerService also builds PostAnswerResponse, so the author wraps it here
// instead of becoming one more component that every caller must pass.
public record ThreadAnswerResponse(
        @JsonUnwrapped PostAnswerResponse answer,
        @JsonProperty("author") PostAuthorResponse author
) {

    /**
     * Wraps an answer whose author name is not resolved yet.
     * @param unnamed the answer
     * @return the answer with {@code author.user_id} only
     */
    public static ThreadAnswerResponse of(final PostAnswerResponse unnamed) {
        return new ThreadAnswerResponse(unnamed, new PostAuthorResponse(unnamed.authorUserId()));
    }

    /**
     * Copies the answer with its author's and its comments' authors' names.
     * @param authors resolved authors by user id
     * @return the same answer, named
     */
    public ThreadAnswerResponse withAuthorNames(final Map<UUID, PostAuthorResponse> authors) {
        return new ThreadAnswerResponse(
                answer.withComments(answer.comments().stream().map(comment -> comment.withAuthorNames(authors)).toList()),
                new PostAuthorResponse(answer.authorUserId()).named(authors));
    }
}
