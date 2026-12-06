package com.utn.socialnotifications.notifications.channels.mail.dto;

import java.time.Instant;
import java.util.UUID;

public record MailDeliveryResultPayload(UUID mailEventId,
                                        String correlationId,
                                        String recipient,
                                        Instant occurredAt,
                                        String status,
                                        String reason) {
}
