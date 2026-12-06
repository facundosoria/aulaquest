package ar.edu.utn.frc.tup.p4.community.integration.users;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One row of {@code POST /api/users/profile/mini/by-ids}. Only ACTIVE accounts
 * are found; a {@code found=false} row only carries {@code id}.
 * @param id the requested id, echoed (not {@code user_id} as in /by-ids)
 * @param found whether an ACTIVE, non-deleted account has that id
 * @param firstNames given names
 * @param lastNames family names
 * @param githubUsername GitHub username, may be null
 * @param avatarUrl presigned avatar URL valid for one hour, may be null
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record MiniProfileByIdRow(
        @JsonProperty("id") UUID id,
        @JsonProperty("found") boolean found,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("github_username") String githubUsername,
        @JsonProperty("avatar_url") String avatarUrl
) {
}
