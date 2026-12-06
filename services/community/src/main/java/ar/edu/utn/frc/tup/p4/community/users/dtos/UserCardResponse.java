package ar.edu.utn.frc.tup.p4.community.users.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Author card (HU-C5.2): the mini profile of tpi-users plus {@code status}.
 * The eight keys are always present; a {@code DEACTIVATED} card carries only
 * {@code status} and {@code id}, the rest is {@code null}.
 * @param status whether tpi-users shows the account
 * @param id the requested user id
 * @param firstNames given names
 * @param lastNames family names
 * @param githubUsername linked GitHub username
 * @param avatarUrl presigned avatar URL, valid for less than one hour
 * @param bannerUrl presigned banner URL, valid for less than one hour
 * @param description short free-text bio
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record UserCardResponse(
        @JsonProperty("status") Status status,
        @JsonProperty("id") UUID id,
        @JsonProperty("first_names") String firstNames,
        @JsonProperty("last_names") String lastNames,
        @JsonProperty("github_username") String githubUsername,
        @JsonProperty("avatar_url") String avatarUrl,
        @JsonProperty("banner_url") String bannerUrl,
        @JsonProperty("description") String description
) {

    /** Whether tpi-users shows the account. */
    public enum Status {
        /** tpi-users answered the profile. */
        ACTIVE,
        /** tpi-users answered 404: missing, deactivated or not yet active. */
        DEACTIVATED
    }

    /**
     * The card of an account tpi-users does not show.
     * @param userId the requested user id
     * @return a card with only {@code status} and {@code id}
     */
    public static UserCardResponse deactivated(final UUID userId) {
        return new UserCardResponse(Status.DEACTIVATED, userId, null, null, null, null, null, null);
    }
}
