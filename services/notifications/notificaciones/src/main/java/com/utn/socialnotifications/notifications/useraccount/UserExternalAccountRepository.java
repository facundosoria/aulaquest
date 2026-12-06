package com.utn.socialnotifications.notifications.useraccount;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for 1:1 user external accounts.
 */
@Repository
public interface UserExternalAccountRepository extends JpaRepository<UserExternalAccount, UUID> {

    /**
     * Finds a user account bound to the given Telegram chat id.
     *
     * @param telegramChatId Telegram private chat id.
     * @return matching account, if any.
     */
    Optional<UserExternalAccount> findByTelegramChatId(String telegramChatId);

    /**
     * Finds a user account bound to the given Discord user id.
     *
     * @param discordUserId Discord snowflake.
     * @return matching account, if any.
     */
    Optional<UserExternalAccount> findByDiscordUserId(String discordUserId);
}
