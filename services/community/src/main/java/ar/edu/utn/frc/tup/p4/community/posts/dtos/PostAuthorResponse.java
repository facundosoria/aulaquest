package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;
import java.util.UUID;

/**
 * Author of a post, answer or comment (HU-C5.1, HU-C5.2). {@code user_id}
 * keeps its meaning, so clients that only read the id keep working.
 * @param userId author id in tpi-users
 * @param displayName full name, or a placeholder when it cannot be shown
 * @param avatarUrl presigned avatar URL valid for one hour, or null
 */
public record PostAuthorResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("display_name") String displayName,
        @JsonProperty("avatar_url") String avatarUrl
) {

    /**
     * An author whose name is not resolved yet.
     * @param authorId author id in tpi-users
     */
    public PostAuthorResponse(final UUID authorId) {
        this(authorId, null, null);
    }

    /**
     * Takes this author's name and avatar from a resolved batch.
     * @param authors resolved authors by user id
     * @return the resolved author, or this id alone when it is missing
     */
    public PostAuthorResponse named(final Map<UUID, PostAuthorResponse> authors) {
        return authors.getOrDefault(userId, new PostAuthorResponse(userId));
    }
}
