package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Service managing administrative retention decisions, their immutable audit records,
 * and reliable publication to Kafka via Outbox (HU 5/2 - T07).
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionDecisionAuditService {

    /**
     * Executes an administrative extension decision on a retained channel.
     *
     * <p>Transitions the channel lifecycle, records an immutable audit entry, and enqueues
     * a {@code CHAT_RETENTION_EXTENDED} event via outbox in the same transaction (BR-01, BR-02).</p>
     *
     * @param channelId target channel identifier.
     * @param adminUserId responsible administrator identifier.
     * @param reason justification or motivation for the extension.
     * @param newPeriod extension period expression (e.g. "P1Y", "P5Y").
     * @param newExpiresAt updated retention expiration instant.
     * @return the persisted immutable audit record.
     */
    ChatChannelRetentionDecisionAudit recordExtensionDecision(
            UUID channelId,
            UUID adminUserId,
            String reason,
            String newPeriod,
            Instant newExpiresAt);

    /**
     * Executes an administrative anonymization request decision on an expired channel.
     *
     * <p>Transitions the channel to {@code ANONIMIZADO}, records an immutable audit entry, and
     * enqueues a {@code CHAT_RETENTION_ANONYMIZATION_REQUESTED} event via outbox in the same
     * transaction (BR-01, BR-02).</p>
     *
     * @param channelId target channel identifier.
     * @param adminUserId responsible administrator identifier.
     * @param reason justification or motivation for the anonymization request.
     * @return the persisted immutable audit record.
     */
    ChatChannelRetentionDecisionAudit recordAnonymizationDecision(
            UUID channelId,
            UUID adminUserId,
            String reason);

    /**
     * Retrieves the audit trail of decisions for a specific channel.
     *
     * @param channelId target channel identifier.
     * @return list of decision audit records, newest first.
     */
    List<ChatChannelRetentionDecisionAudit> getDecisionAuditTrail(UUID channelId);

    /**
     * Retrieves a decision audit entry by its unique decision ID.
     *
     * @param decisionId target decision identifier.
     * @return optional decision audit record.
     */
    Optional<ChatChannelRetentionDecisionAudit> getDecisionAudit(UUID decisionId);
}
