package com.utn.socialnotifications.chat.retention.repository;

import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionAccessAudit;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link ChatChannelRetentionAccessAudit} (HU 5/2 - T06, BR-03).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChatChannelRetentionAccessAuditRepository
        extends JpaRepository<ChatChannelRetentionAccessAudit, UUID> {

    /**
     * Finds audit records for a given channel, ordered by access timestamp descending.
     *
     * @param channelId channel identifier.
     * @return audit records.
     */
    List<ChatChannelRetentionAccessAudit> findByChannelIdOrderByAccessedAtDesc(UUID channelId);

    /**
     * Finds audit records for a given user.
     *
     * @param userId user identifier.
     * @return audit records.
     */
    List<ChatChannelRetentionAccessAudit> findByUserId(UUID userId);
}
