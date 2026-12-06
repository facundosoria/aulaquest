package ar.edu.utn.frc.tup.p4.community.integration.users;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Body of {@code GET /api/users/profile/{id}/mini}: what any signed-in person
 * may see of another account. Absent optional fields come as {@code null}.
 * @param id the account id
 * @param firstNames given names
 * @param lastNames family names
 * @param githubUsername linked GitHub username
 * @param avatarUrl presigned avatar URL, valid for one hour
 * @param bannerUrl presigned banner URL, valid for one hour
 * @param description short free-text bio
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserMiniProfile(
        @JsonProperty("id") UUID id,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("github_username") String githubUsername,
        @JsonProperty("avatar_url") String avatarUrl,
        @JsonProperty("banner_url") String bannerUrl,
        @JsonProperty("description") String description
) {
}
