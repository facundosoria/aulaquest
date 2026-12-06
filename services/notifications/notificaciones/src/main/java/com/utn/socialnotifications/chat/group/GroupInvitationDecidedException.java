package com.utn.socialnotifications.chat.group;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The invited person answered an invitation they had already accepted or declined. Answered 409
 * {@code NOTIFICATIONS_CHAT_INVITATION_ALREADY_DECIDED}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GroupInvitationDecidedException extends ChatException {

    private static final long serialVersionUID = 1L;

    /** Human sentence of the refusal. */
    private static final String MESSAGE = "The group invitation was already answered.";

    /**
     * Creates the refusal.
     */
    public GroupInvitationDecidedException() {
        super(HttpStatus.CONFLICT, NotificationsErrorCode.NOTIFICATIONS_CHAT_INVITATION_ALREADY_DECIDED, MESSAGE,
                null);
    }
}
