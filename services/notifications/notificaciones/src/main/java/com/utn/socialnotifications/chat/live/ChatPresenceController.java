package com.utn.socialnotifications.chat.live;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who is in a channel right now.
 *
 * <p>Somebody who does not belong to the channel is answered an empty room rather than a refusal,
 * the same way the history page answers a non-member with an empty page: there is nothing to tell
 * them, including whether the channel exists.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatPresenceController {

    /** Presence layer. */
    private final ChatPresence chatPresence;

    /** Active memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Presence of people, with the visibility rule applied. */
    private final ChatUserPresenceService userPresenceService;

    /**
     * Creates the controller.
     *
     * @param livePresence presence layer.
     * @param members active membership repository.
     * @param userPresence presence of people.
     */
    public ChatPresenceController(final ChatPresence livePresence,
                                  final ChatChannelMemberRepository members,
                                  final ChatUserPresenceService userPresence) {
        this.chatPresence = livePresence;
        this.memberRepository = members;
        this.userPresenceService = userPresence;
    }

    /**
     * Reads how many people of a group chat's course have the application open.
     *
     * <p>Counts the course, not the room. A caller who does not belong to the chat, a channel with
     * no course and a presence that could not be read all answer not available, so the interface
     * shows no indicator rather than a wrong zero (HU3/18, T03).</p>
     *
     * @param userId caller, from the gateway's identity header.
     * @param channelId channel asked about.
     * @return the count, or no data.
     */
    @GetMapping("/channels/{channelId}/presence/count")
    public ChannelOnlineCount onlineCount(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                          @PathVariable final UUID channelId) {
        return userPresenceService.onlineCountOf(channelId, userId);
    }

    /**
     * Reads the presence of several people at once.
     *
     * <p>Answers one entry per distinct person asked about, in the order asked. Every student and
     * professor of the global directory reads online or offline, whatever course they are in.
     * Somebody the directory does not list reads {@code UNKNOWN}, the same as somebody whose presence
     * could not be read: neither is reported as offline (HU3/18, T02).</p>
     *
     * @param userId caller, from the gateway's identity header; required so only identified people ask.
     * @param userIds people to ask about, up to the service's cap.
     * @return what may be said about each of them.
     */
    @GetMapping("/presence")
    public List<UserPresenceView> presenceOf(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestParam(name = "userIds", required = false) final List<UUID> userIds) {
        return userPresenceService.statusOf(userIds == null ? List.of() : userIds);
    }

    /**
     * Reads who is present in a channel.
     *
     * @param userId caller, from the gateway's identity header.
     * @param channelId channel identifier.
     * @return the people present, empty when the caller does not belong to the channel.
     */
    @GetMapping("/channels/{channelId}/presence")
    public Set<UUID> presence(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                              @PathVariable final UUID channelId) {
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            return Set.of();
        }
        return chatPresence.present(channelId);
    }
}
