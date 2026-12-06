package com.utn.socialnotifications.chat.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.live.ChatBadge;
import com.utn.socialnotifications.chat.live.ChatBadgeService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.web.ChatProblems;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat badge of the caller: unread messages plus the message requests waiting in
 * their inbox.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
public class ChatUnreadController {

    /** Badge. */
    private final ChatBadgeService badges;

    /**
     * Creates the controller.
     *
     * @param badgeService badge.
     */
    public ChatUnreadController(final ChatBadgeService badgeService) {
        this.badges = badgeService;
    }

    /**
     * Returns the caller's badge: unread messages in total and per channel, and the
     * pending requests per folder. {@code total} is what the badge shows: messages
     * plus inbox requests.
     *
     * @param userId caller, taken from the gateway header.
     * @return the badge.
     */
    @GetMapping("/unread")
    public ChatBadge unread(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return badges.badgeOf(userId);
    }

    /**
     * Marks one channel read for the caller and returns the badge that remains.
     *
     * @param userId caller, taken from the gateway header.
     * @param channelId channel just read.
     * @param request current request.
     * @return the badge, or 403 when the caller is not a member.
     */
    @PostMapping("/channels/{channelId}/read")
    public ResponseEntity<Object> markRead(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                      @PathVariable("channelId") final UUID channelId,
                                      final HttpServletRequest request) {
        final Optional<ChatBadge> remaining = badges.markRead(userId, channelId);
        if (remaining.isEmpty()) {
            ResponseEntity<ProblemDetail> denied = ChatProblems.respond(HttpStatus.FORBIDDEN,
                    NotificationsErrorCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER, "NOT_A_MEMBER",
                    "The caller is not a member of the channel.", null, request);
            return ResponseEntity.status(denied.getStatusCode()).body(denied.getBody());
        }
        return ResponseEntity.ok(remaining.get());
    }
}
