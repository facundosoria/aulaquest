package com.utn.socialnotifications.chat.group;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * No invitation with that id addressed to the caller. Somebody else's invitation answers the same,
 * so nobody learns it exists. Answered 404 {@code NOTIFICATIONS_CHAT_INVITATION_NOT_FOUND}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GroupInvitationNotFoundException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "No such group invitation.";

    /**
     * Creates the refusal.
     */
    public GroupInvitationNotFoundException() {
        super(HttpStatus.NOT_FOUND, NotificationsErrorCode.NOTIFICATIONS_CHAT_INVITATION_NOT_FOUND, MESSAGE, null);
    }
}
