package ar.edu.utn.frc.tup.p4.community.users.services;

import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfile;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfiles;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.users.dtos.UserCardResponse;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

/**
 * Author cards (HU-C5.2). Unlike the names of a listing, a card is asked for
 * on purpose, so a users-service failure is an error the client can retry,
 * not a placeholder.
 */
@Service
public class UserCardService {

    /** Seconds the client should wait before asking for the card again. */
    static final int RETRY_AFTER_SECONDS = 30;

    /** Logger of the author cards. */
    private static final Logger LOG = LoggerFactory.getLogger(UserCardService.class);

    /** Cached mini profiles from users-service. */
    private final UserMiniProfiles profiles;

    /**
     * Creates the service.
     * @param userMiniProfiles cached mini profiles from users-service
     */
    @Autowired
    public UserCardService(final UserMiniProfiles userMiniProfiles) {
        this.profiles = userMiniProfiles;
    }

    /**
     * Builds the card of a user.
     * @param userId id of the user
     * @return the card; {@code DEACTIVATED} when users-service does not
     *         show the account
     */
    // The cause is logged here; the problem document only carries a
    // client-safe detail.
    @SuppressWarnings("PMD.PreserveStackTrace")
    public UserCardResponse card(final UUID userId) {
        final Optional<UserMiniProfile> profile;
        try {
            profile = profiles.find(userId);
        } catch (RestClientException | IllegalStateException failure) {
            LOG.warn("users-service did not answer the card of user {}: {}", userId, failure.toString());
            throw CommunityException.serviceUnavailable("The author card is not available right now",
                    RETRY_AFTER_SECONDS, "users");
        }
        return profile.map(found -> new UserCardResponse(UserCardResponse.Status.ACTIVE, userId,
                        found.firstNames(), found.lastNames(), found.githubUsername(), found.avatarUrl(),
                        found.bannerUrl(), found.description()))
                .orElseGet(() -> UserCardResponse.deactivated(userId));
    }
}
