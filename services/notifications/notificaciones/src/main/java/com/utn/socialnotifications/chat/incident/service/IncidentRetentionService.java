package com.utn.socialnotifications.chat.incident.service;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.util.Optional;
import java.util.UUID;

/**
 * Service managing exceptional incident retention for chat messages (HU 5/3, RF-CHT-14, RSK-12).
 */
@SuppressWarnings("PMD.CommentSize")
public interface IncidentRetentionService {

    /**
     * Retains a message and its immediate thread context upon a moderation block (HU 5/3 - T02).
     *
     * <p>Enforces:</p>
     * <ul>
     *   <li>BR-01: Applied synchronously with the block.</li>
     *   <li>BR-02: Only severity MEDIUM or HIGH triggers retention. LOW does not create an incident.</li>
     *   <li>BR-03: If minusOne or plusOne context is missing, whatever exists is retained without error.</li>
     *   <li>BR-04: Only social chat is affected; academic channels are already under general academic retention.</li>
     * </ul>
     *
     * <p><b>Idempotency reasoning:</b> In the message send pipeline (HU 3/13), idempotency is enforced
     * at database level by the unique constraint on {@code client_message_id} in {@code chat_message}.
     * Therefore, the pipeline never processes or blocks the same message twice. In addition, this service
     * verifies that an open moderation incident for the origin message does not already exist.</p>
     *
     * @param origin blocked chat message that was persisted.
     * @param courseId identifier of the course cohort.
     * @param severity evaluated moderation severity (LOW, MEDIUM, HIGH).
     * @param threadContext surrounding thread context (previous and next messages).
     * @return the created open ChatIncident, or empty if not eligible for retention.
     */
    Optional<ChatIncident> retainOnModerationBlock(
            ChatMessage origin,
            UUID courseId,
            ModerationSeverity severity,
            ThreadContext threadContext);

    /**
     * Retains a message and its immediate thread context upon a manual user report (HU 5/3 - T03).
     *
     * @param origin reported chat message.
     * @param courseId identifier of the course cohort.
     * @param reporterId identifier of the reporting user.
     * @param reportReason reason from closed catalog.
     * @param comment optional reporter comment.
     * @param threadContext surrounding thread context.
     * @return the created open ChatIncident.
     */
    ChatIncident retainOnUserReport(
            ChatMessage origin,
            UUID courseId,
            UUID reporterId,
            com.utn.socialnotifications.chat.incident.model.ReportReason reportReason,
            String comment,
            ThreadContext threadContext);
}
