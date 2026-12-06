package com.utn.socialnotifications.chat.incident.exception;

import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Thrown when an illegal state transition is attempted on a chat incident (HU 5/3 - T01, T05, BR-01, BR-02).
 */
@SuppressWarnings("PMD.CommentSize")
public class InvalidIncidentStateTransitionException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the transition exception.
     *
     * @param incidentId incident identifier.
     * @param from current status.
     * @param to attempted destination status.
     */
    public InvalidIncidentStateTransitionException(final UUID incidentId,
                                                    final ChatIncidentStatus from,
                                                    final ChatIncidentStatus to) {
        super(HttpStatus.CONFLICT, NotificationsErrorCode.CONFLICT,
                String.format("Invalid incident state transition for incident %s: cannot transition from %s to %s",
                        incidentId, from, to), null);
        param("incidentId", incidentId);
        param("from", from);
        param("to", to);
    }
}
