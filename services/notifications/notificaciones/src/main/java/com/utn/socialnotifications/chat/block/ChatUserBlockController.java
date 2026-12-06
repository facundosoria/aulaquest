package com.utn.socialnotifications.chat.block;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for directed peer blocks (HU-13).
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/blocks")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatUserBlockController {

    /** Block use cases. */
    private final ChatUserBlockService service;

    /**
     * Creates the controller.
     *
     * @param blockService block use cases.
     */
    public ChatUserBlockController(final ChatUserBlockService blockService) {
        this.service = blockService;
    }

    /**
     * Lists the people the caller currently blocks.
     *
     * @param userId caller.
     * @return active blocks.
     */
    @GetMapping
    public List<ChatUserBlockResponse> list(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return service.listBlocked(userId).stream().map(ChatUserBlockResponse::from).toList();
    }

    /**
     * Blocks a person. Blocking again reactivates the same row.
     *
     * @param userId caller.
     * @param blockedUserId person being blocked.
     * @return the active block.
     */
    @PostMapping("/{userId}")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatUserBlockResponse block(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                       @PathVariable("userId") final UUID blockedUserId) {
        return ChatUserBlockResponse.from(service.block(userId, blockedUserId));
    }

    /**
     * Removes a block. Unblocking somebody who was not blocked changes nothing.
     *
     * @param userId caller.
     * @param blockedUserId person being unblocked.
     */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                        @PathVariable("userId") final UUID blockedUserId) {
        service.unblock(userId, blockedUserId);
    }
}
