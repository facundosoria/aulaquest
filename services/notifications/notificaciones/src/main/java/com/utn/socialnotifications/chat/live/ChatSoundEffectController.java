package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import java.security.Principal;
import java.util.UUID;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

/**
 * STOMP entry for ephemeral chat soundboard effects.
 */
@Controller
@SuppressWarnings("PMD.CommentSize")
public class ChatSoundEffectController {

    /** Active memberships. */
    private final ChatChannelMemberRepository members;

    /** Channel event publisher. */
    private final ChatChannelEventPublisher events;

    /**
     * Creates the controller.
     *
     * @param memberRepository memberships.
     * @param eventPublisher channel event publisher.
     */
    public ChatSoundEffectController(final ChatChannelMemberRepository memberRepository,
                                     final ChatChannelEventPublisher eventPublisher) {
        this.members = memberRepository;
        this.events = eventPublisher;
    }

    /**
     * Broadcasts an ephemeral sound effect to the channel.
     *
     * @param channelId channel.
     * @param principal session user.
     * @param request sound identifier.
     */
    @MessageMapping("/channels/{channelId}/sound-effect")
    public void soundEffect(@DestinationVariable("channelId") final UUID channelId,
                            final Principal principal,
                            @Payload final SoundEffectRequest request) {
        final UUID userId = senderOf(principal);
        if (userId == null || !members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new MessagingException("403");
        }
        if (request == null || request.soundId() == null || request.soundId().isBlank()) {
            return;
        }
        events.publishNow(channelId, SoundEffectEvent.of(channelId, userId, request.soundId().trim()));
    }

    private static UUID senderOf(final Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /**
     * Body of a sound-effect frame.
     *
     * @param soundId client sound identifier.
     */
    public record SoundEffectRequest(String soundId) {
    }
}
