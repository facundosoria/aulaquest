package com.utn.socialnotifications.notifications.channels.mail.dto;

import com.utn.socialnotifications.notifications.channels.mail.entities.BounceKind;
import java.util.UUID;

public record BounceReport(UUID eventId, String correlationId, String recipient, BounceKind kind, String reason) {
}
