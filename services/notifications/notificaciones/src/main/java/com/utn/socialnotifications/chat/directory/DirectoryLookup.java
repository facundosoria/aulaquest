package com.utn.socialnotifications.chat.directory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.Serializable;
import java.util.UUID;

/**
 * One account looked up by id in the Users directory (HU3/5).
 *
 * <p>Only {@link #ACTIVE} accounts are usable: the caller must treat any other state as unusable,
 * which is what {@link #active()} answers.</p>
 *
 * @param userId account identifier.
 * @param role account role, as reported by Users.
 * @param accountStatus lifecycle state, as reported by Users.
 * @param firstNames given names.
 * @param lastNames family names.
 * @param fullName display name.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record DirectoryLookup(
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("role") String role,
        @JsonProperty("account_status") String accountStatus,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("full_name") String fullName) implements Serializable {

    /** The only account state the chat module accepts as usable. */
    public static final String ACTIVE = "ACTIVE";

    /**
     * Answers whether the account may be used.
     *
     * @return true only for an {@code ACTIVE} account.
     */
    public boolean active() {
        return ACTIVE.equals(accountStatus);
    }
}
