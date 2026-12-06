package com.utn.socialnotifications.chat.incident.exception;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * Access denied refusal when resolving a chat incident (HU 5/3 - T05, BR-01). 403.
 */
@SuppressWarnings("PMD.CommentSize")
public final class IncidentAccessDeniedException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the denial refusal.
     *
     * @param message human readable refusal message.
     */
    public IncidentAccessDeniedException(final String message) {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.FORBIDDEN, message, null);
    }

    /**
     * Refusal when a professor is not assigned to the course.
     *
     * @param courseId course identifier.
     * @return refusal.
     */
    public static IncidentAccessDeniedException notCourseTeacher(final UUID courseId) {
        final IncidentAccessDeniedException exception = new IncidentAccessDeniedException(
                "Professor is not enrolled as teacher in the course.");
        exception.param("courseId", courseId);
        return exception;
    }

    /**
     * Refusal when caller lacks reviewer roles.
     *
     * @return refusal.
     */
    public static IncidentAccessDeniedException reviewerRoleRequired() {
        return new IncidentAccessDeniedException("Caller is not authorized: requires PROFESSOR or ADMIN role.");
    }
}
