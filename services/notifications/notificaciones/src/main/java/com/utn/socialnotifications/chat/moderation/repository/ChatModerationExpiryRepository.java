package com.utn.socialnotifications.chat.moderation.repository;

import com.utn.socialnotifications.chat.moderation.model.ChatModerationExpiry;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores expired moderation holds.
 */
public interface ChatModerationExpiryRepository extends JpaRepository<ChatModerationExpiry, UUID> {
}
