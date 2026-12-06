package com.utn.socialnotifications.chat.directory.global;

import com.utn.socialnotifications.chat.web.ChatException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.springframework.http.HttpStatus;

/**
 * The caller asked for the people of a course they are not an active member of. Answered 403
 * {@code NOTIFICATIONS_CHAT_NOT_A_MEMBER}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NotCourseMemberException extends ChatException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     */
    public NotCourseMemberException() {
        super(HttpStatus.FORBIDDEN, NotificationsErrorCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER,
                "The caller is not a member of the course.", null);
    }
}
