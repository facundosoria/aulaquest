package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.directory.AuthorNames;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.service.PresencePort;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Tells each member a group message mentions that they were mentioned (HU3/16), once the message enters
 * the room: right after the send, or when moderation allows a message it held.
 *
 * <p>The channel is read again here, because a held message may be allowed after the course closed: a
 * room that no longer accepts messages, or a member who left it, is not told. Neither is someone who
 * silenced the room (HU3/17), nor someone looking at it right now, who sees the message arrive. The
 * agent never mentions anybody. The bell row says who mentioned them, "Ana Pérez te mencionó en el chat
 * grupal", and links to the room opened on the message, {@code /chat/courses/{course}?message=};
 * {@link ChatBellNotifier#notifyMention} stores it in a transaction of its own, since this runs after
 * the send committed.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public final class MentionFanout implements MessageFanout {

    /** People each message mentions. */
    private final ChatMessageMentionRepository mentions;

    /** Channels, read to check the room still accepts messages. */
    private final ChatChannelRepository channels;

    /** Members, read to check the person is still in the room. */
    private final ChatChannelMemberRepository members;

    /** Who silenced each room. */
    private final ChatChannelMuteRepository mutes;

    /** Who is looking at each room right now. */
    private final PresencePort presence;

    /** Display names of the authors. */
    private final AuthorNames names;

    /** Bell rows. */
    private final ChatBellNotifier bell;

    /** Peer blocks; null when not available (HU-13 decision A). */
    private final ChatUserBlockRepository blockRepository;

    /**
     * Creates the fan-out.
     *
     * @param mentionRepository people each message mentions.
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param muteRepository who silenced each room.
     * @param presencePort who is looking at each room right now.
     * @param authorNames display names of the authors.
     * @param bellNotifier bell rows.
     * @param blocks peer block table; null when not available.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public MentionFanout(final ChatMessageMentionRepository mentionRepository,
                         final ChatChannelRepository channelRepository,
                         final ChatChannelMemberRepository memberRepository,
                         final ChatChannelMuteRepository muteRepository,
                         final PresencePort presencePort,
                         final AuthorNames authorNames,
                         final ChatBellNotifier bellNotifier,
                         @Autowired(required = false) final ChatUserBlockRepository blocks) {
        this.mentions = mentionRepository;
        this.channels = channelRepository;
        this.members = memberRepository;
        this.mutes = muteRepository;
        this.presence = presencePort;
        this.names = authorNames;
        this.bell = bellNotifier;
        this.blockRepository = blocks;
    }

    @Override
    public void delivered(final ChatMessage message) {
        if (message.getAuthorRole() == AuthorRole.AGENT || message.getAuthorType() == AuthorType.AGENT) {
            return;
        }
        final List<UUID> mentioned = mentions.mentionedUserIds(message.getId());
        if (mentioned.isEmpty()) {
            return;
        }
        final Optional<ChatChannel> room = channels.findById(message.getChannelId())
                .filter(ChatChannel::ringsMentions);
        if (room.isEmpty()) {
            return;
        }
        final Set<UUID> silenced = Set.copyOf(mutes.findMutedUserIds(message.getChannelId()));
        // Admins and gestores have no chat, so a mention does not reach their bell.
        final Set<UUID> withoutChat = members.findByChannelIdAndLeftAtIsNull(message.getChannelId()).stream()
                .filter(member -> ParticipantRole.outOfChat(member.getMemberRole()))
                .map(ChatChannelMember::getUserId)
                .collect(Collectors.toSet());
        final UUID authorId = message.getAuthorId();
        final List<UUID> told = mentioned.stream()
                .filter(userId -> !silenced.contains(userId))
                .filter(userId -> !withoutChat.contains(userId))
                .filter(userId -> !presence.isViewing(userId, message.getChannelId()))
                .filter(userId -> members.existsByChannelIdAndUserIdAndLeftAtIsNull(message.getChannelId(), userId))
                .filter(userId -> blockRepository == null
                        || (!blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(userId, authorId)
                            && !blockRepository.existsByBlockerIdAndBlockedIdAndActiveTrue(authorId, userId)))
                .toList();
        if (told.isEmpty()) {
            return;
        }
        // Users is asked once per message, and only when somebody is going to be told.
        final String author = names.nameOf(message.getAuthorId()).orElse(null);
        final String link = "/chat/courses/" + room.get().getCourseId() + "?message=" + message.getId();
        for (final UUID userId : told) {
            bell.notifyMention(room.get().getOrganizationId(), userId, message.getAuthorId(), author,
                    link);
        }
    }
}
