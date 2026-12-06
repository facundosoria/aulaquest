package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Turns resolved authors into the {@code author} the posts API answers. */
// The DTOs may not depend on integration, so the services translate here.
final class PostAuthors {

    private PostAuthors() {
    }

    /**
     * Maps every resolved author to its response.
     * @param authors names and avatars by user id
     * @return the {@code author} of each user id
     */
    static Map<UUID, PostAuthorResponse> byUserId(final Map<UUID, AuthorSummary> authors) {
        return authors.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                entry -> new PostAuthorResponse(entry.getKey(), entry.getValue().displayName(),
                        entry.getValue().avatarUrl())));
    }
}

