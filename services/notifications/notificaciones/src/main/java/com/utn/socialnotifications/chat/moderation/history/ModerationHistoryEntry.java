package com.utn.socialnotifications.chat.moderation.history;

import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of the unified moderation history (HU 3/20 - T01).
 *
 * <p>A row gathers what three tables each hold half of: {@code chat_incident} knows the course and
 * the lifecycle, {@code chat_message} knows who wrote the message, {@code chat_moderation_incident}
 * knows what the filter called it and {@code chat_message_appeals} knows how the complaint ended.
 * Nothing is copied into a table of its own: the row is assembled on every read, so the history can
 * never drift from the incidents it reports.</p>
 *
 * <p>The blocked text is deliberately absent. The story says it is sensitive and is shown only to
 * the roles that may see it; a list that carried it would put it in every page, every log and every
 * cache that touches the page, so a reader who needs it asks for that one message instead.</p>
 *
 * @param incidentId incident identifier.
 * @param courseId course the incident belongs to.
 * @param channelId chat the moderated message was written in.
 * @param messageId message that originated the incident.
 * @param authorId author of the moderated message.
 * @param incidentType what opened the incident: a user report or a moderation block.
 * @param incidentStatus lifecycle status of the incident.
 * @param severity severity the filter evaluated, null when it recorded none.
 * @param category category the moderation filter reported, null when there is no filter verdict.
 * @param occurredAt moment the incident was opened, which is also what the date range filters on.
 */
@SuppressWarnings("PMD.CommentSize")
public record ModerationHistoryEntry(
        UUID incidentId,
        UUID courseId,
        UUID channelId,
        UUID messageId,
        UUID authorId,
        ChatIncidentReason incidentType,
        ChatIncidentStatus incidentStatus,
        ModerationSeverity severity,
        String category,
        Instant occurredAt) {
}
