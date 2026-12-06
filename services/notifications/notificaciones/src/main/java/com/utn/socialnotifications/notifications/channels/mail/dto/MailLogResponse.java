package com.utn.socialnotifications.notifications.channels.mail.dto;

import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import java.time.Instant;
import java.util.UUID;

public record MailLogResponse(UUID eventId, String recipient, String templateId, String producer,
                              MailStatus status, int attempts, FailureReason failureReason,
                              Instant createdAt, Instant sentAt) {

    public static MailLogResponse from(final MailLog log) {
        return new MailLogResponse(log.getEventId(), log.getRecipient(), log.getTemplateId(), log.getProducer(),
                log.getStatus(), log.getAttempts(), log.getFailureReason(), log.getCreatedAt(), log.getSentAt());
    }
}
