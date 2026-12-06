package com.utn.socialnotifications.notifications.useraccount;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * One-time Discord user OAuth states.
 */
@Repository
public interface UserDiscordOauthRepository extends JpaRepository<UserDiscordOauth, UUID> {

    /**
     * Finds a state that has not been consumed.
     *
     * @param stateHash SHA-256 hex of the raw state.
     * @return the unused row, if any.
     */
    Optional<UserDiscordOauth> findByStateHashAndUsedAtIsNull(String stateHash);

    /**
     * Lists states a user can still use.
     *
     * @param userId user identifier.
     * @return unused states.
     */
    List<UserDiscordOauth> findByUserIdAndUsedAtIsNull(UUID userId);
}
