package com.utn.socialnotifications.chat.incident.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a chat incident cannot be located (HU 5/3 - T05). 404.
 */
@SuppressWarnings("PMD.CommentSize")
public final class IncidentNotFoundException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the incident not found exception.
     *
     * @param incidentId unique incident identifier.
     */
    public IncidentNotFoundException(final UUID incidentId) {
        super(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOT_FOUND, "Incident not found", null);
        param("incidentId", incidentId);
    }
}
