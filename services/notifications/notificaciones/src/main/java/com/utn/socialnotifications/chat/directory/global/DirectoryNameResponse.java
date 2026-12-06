package com.utn.socialnotifications.chat.directory.global;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Name and role of one person, for the chat and the bell to say who wrote.
 *
 * @param userId person.
 * @param firstNames given names.
 * @param lastNames family names.
 * @param fullName given and family names together.
 * @param role {@code STUDENT} or {@code PROFESSOR}.
 */
@SuppressWarnings("PMD.CommentSize")
public record DirectoryNameResponse(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("role") String role) {

    static DirectoryNameResponse of(final DirectoryPerson person) {
        return new DirectoryNameResponse(person.getUserId(), person.getFirstNames(), person.getLastNames(),
                person.fullName(), person.getRole());
    }
}
