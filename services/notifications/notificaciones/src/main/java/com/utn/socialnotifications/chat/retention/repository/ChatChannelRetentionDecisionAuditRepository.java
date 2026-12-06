package com.utn.socialnotifications.chat.retention.repository;

import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for immutable retention decision audit records (HU 5/2 - T07, HU 5/5 - T04).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChatChannelRetentionDecisionAuditRepository
        extends JpaRepository<ChatChannelRetentionDecisionAudit, UUID>,
                JpaSpecificationExecutor<ChatChannelRetentionDecisionAudit> {

    /**
     * Finds all decision audit entries for a given channel, ordered newest first.
     *
     * @param channelId target channel identifier.
     * @return list of audit records.
     */
    List<ChatChannelRetentionDecisionAudit> findByChannelIdOrderByDecidedAtDesc(UUID channelId);

    /**
     * Finds a decision audit entry by its correlation decision ID.
     *
     * @param decisionId target decision identifier.
     * @return optional audit record.
     */
    Optional<ChatChannelRetentionDecisionAudit> findByDecisionId(UUID decisionId);
}
