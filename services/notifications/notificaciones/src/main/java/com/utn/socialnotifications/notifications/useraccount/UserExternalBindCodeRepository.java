package com.utn.socialnotifications.notifications.useraccount;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for 1:1 Telegram bind codes.
 */
@Repository
public interface UserExternalBindCodeRepository extends JpaRepository<UserExternalBindCode, UUID> {

    /**
     * Finds a bind code by its SHA-256 hash.
     *
     * @param codeHash SHA-256 hex.
     * @return matching bind code if found.
     */
    Optional<UserExternalBindCode> findByCodeHash(String codeHash);

    /**
     * Finds all active, unused bind codes for a user.
     *
     * @param userId user identifier.
     * @return list of unused codes.
     */
    List<UserExternalBindCode> findByUserIdAndUsedAtIsNull(UUID userId);
}
