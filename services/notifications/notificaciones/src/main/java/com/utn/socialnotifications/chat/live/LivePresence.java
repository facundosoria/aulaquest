package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.service.PresencePort;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who is looking at a chat right now, for the notifications to leave them out.
 *
 * <p>The webapp subscribes to a room's topic only while that chat is open, and unsubscribes when it
 * closes, so being in the room of {@link ChatPresence} is having the chat on screen. It replaced a
 * fail-open default that reported everybody as away, so the presence checks never left anyone out.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class LivePresence implements PresencePort {

    /** Per-channel presence. */
    private final ChatPresence presence;

    /**
     * Creates the port.
     *
     * @param chatPresence per-channel presence.
     */
    public LivePresence(final ChatPresence chatPresence) {
        this.presence = chatPresence;
    }

    @Override
    public boolean isViewing(final UUID userId, final UUID channelId) {
        return presence.isPresent(channelId, userId);
    }
}
