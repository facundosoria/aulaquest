package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ExternalGroupBroadcastPublisher;
import com.utn.socialnotifications.chat.service.ExternalMentionParser;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * One post to the course group when a professor names @telegram or @discord.
 * A student mention, and a blocked message, stay inside the room.
 */
@Component
public final class ExternalGroupFanout implements MessageFanout {

    /** Course-group publisher. */
    private final ExternalGroupBroadcastPublisher publisher;

    /** Channels, used to read the course of the room. */
    private final ChatChannelRepository channels;

    /**
     * Creates the fan-out.
     *
     * @param groupPublisher course-group publisher.
     * @param channelRepository channels.
     */
    public ExternalGroupFanout(final ExternalGroupBroadcastPublisher groupPublisher,
                               final ChatChannelRepository channelRepository) {
        this.publisher = groupPublisher;
        this.channels = channelRepository;
    }

    @Override
    public void delivered(final ChatMessage message) {
        if (message.getAuthorRole() != AuthorRole.PROFESSOR) {
            return;
        }
        List<String> named = ExternalMentionParser.channels(message.getContent());
        if (named.isEmpty()) {
            return;
        }
        ChatChannel channel = channels.findById(message.getChannelId()).orElse(null);
        UUID courseId = channel == null ? null : channel.getCourseId();
        UUID organizationId = channel == null ? null : channel.getOrganizationId();
        publisher.publish(organizationId, courseId, message.getChannelId(), message.getContent(), named);
    }
}
