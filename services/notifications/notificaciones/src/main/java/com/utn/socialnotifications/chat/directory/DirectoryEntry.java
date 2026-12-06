package com.utn.socialnotifications.chat.directory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.UUID;

/**
 * One account of the Users directory, as returned by the search endpoint (HU3/5, T04).
 *
 * @param userId account identifier.
 * @param firstNames given names.
 * @param lastNames family names.
 * @param fullName display name.
 * @param legajo university record id.
 * @param email e-mail address.
 * @param role account role, as reported by Users.
 * @param accountStatus lifecycle state, as reported by Users.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record DirectoryEntry(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("legajo") String legajo,
        @JsonProperty("email") String email,
        @JsonProperty("role") String role,
        @JsonProperty("account_status") String accountStatus) implements Serializable {
}
