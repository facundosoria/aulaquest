package com.utn.socialnotifications.chat.directory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.UUID;

/**
 * One entry of a Users directory batch lookup by id (HU3/4, T06).
 *
 * @param userId account identifier.
 * @param found whether the account exists (not deleted).
 * @param firstNames given names, when found.
 * @param lastNames family names, when found.
 * @param role account role, when found.
 * @param accountStatus lifecycle state, when found.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record DirectoryBatchEntry(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("found") boolean found,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("role") String role,
        @JsonProperty("account_status") String accountStatus) implements Serializable {
}
