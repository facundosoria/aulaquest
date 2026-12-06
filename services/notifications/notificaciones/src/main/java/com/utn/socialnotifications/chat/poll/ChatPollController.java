package com.utn.socialnotifications.chat.poll;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for polls in course group channels.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatPollController {

    /** Poll use cases. */
    private final ChatPollService service;

    /**
     * Creates the controller.
     *
     * @param pollService polls.
     */
    public ChatPollController(final ChatPollService pollService) {
        this.service = pollService;
    }

    /**
     * Creates a poll.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param request poll payload.
     * @return created poll.
     */
    @PostMapping("/channels/{channelId}/polls")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatPollResponse create(@PathVariable("channelId") final UUID channelId,
                                   @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                   @RequestBody final CreatePollRequest request) {
        return service.create(channelId, userId, request);
    }

    /**
     * Votes or changes the caller's vote.
     *
     * @param pollId poll.
     * @param userId caller.
     * @param request selected options.
     * @return poll after the vote.
     */
    @PostMapping("/polls/{pollId}/votes")
    public ChatPollResponse vote(@PathVariable("pollId") final UUID pollId,
                                 @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                 @RequestBody final VotePollRequest request) {
        return service.vote(pollId, userId, request);
    }

    /**
     * Closes a poll.
     *
     * @param pollId poll.
     * @param userId caller.
     * @param authentication caller's authentication.
     * @return closed poll.
     */
    @PostMapping("/polls/{pollId}/close")
    public ChatPollResponse close(@PathVariable("pollId") final UUID pollId,
                                  @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                  final Authentication authentication) {
        return service.close(pollId, userId, isStaff(authentication));
    }

    /**
     * Reads one poll.
     *
     * @param pollId poll.
     * @param userId caller.
     * @param authentication caller's authentication.
     * @return poll.
     */
    @GetMapping("/polls/{pollId}")
    public ChatPollResponse get(@PathVariable("pollId") final UUID pollId,
                                @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                final Authentication authentication) {
        return service.get(pollId, userId, isStaff(authentication));
    }

    private static boolean isStaff(final Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String role = authority.getAuthority();
            if ("ROLE_PROFESSOR".equals(role) || "ROLE_TEACHER".equals(role)
                    || "ROLE_ADMIN".equals(role)) {
                return true;
            }
        }
        return false;
    }
}
